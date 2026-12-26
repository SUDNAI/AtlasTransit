#!/usr/bin/env python3
"""Stream NOAA 2024 AIS archives into the AtlasTransit monthly partitions."""

from __future__ import annotations

import argparse
import csv
import getpass
import io
import math
import os
import sys
import time
import zipfile
from contextlib import contextmanager
from dataclasses import dataclass
from datetime import date, datetime, time as midnight, timedelta, timezone
from pathlib import Path
from typing import Iterator, Mapping, Sequence, TextIO

import psycopg2
import zstandard


DEFAULT_DATA_ROOT = Path(os.environ.get("AEROMARINE_DOWNLOAD_ROOT") or Path(__file__).resolve().parents[3] / "atlas-transit-data") / "raw/noaa"
PORT_BBOXES = {
    "USLAX": (-118.35, 33.62, -118.08, 33.80),
    "USNYC": (-74.22, 40.46, -73.92, 40.72),
    "USHOU": (-95.32, 29.24, -94.68, 29.78),
}
SOURCE_COLUMNS = {
    "CSV_ZST": {
        "mmsi": "mmsi", "base_date_time": "base_date_time",
        "lon": "longitude", "lat": "latitude", "sog": "sog", "cog": "cog",
        "heading": "heading", "nav_status": "status", "vessel_name": "vessel_name",
        "imo": "imo", "call_sign": "call_sign", "vessel_type": "vessel_type",
        "length": "length", "width": "width", "draft": "draft", "cargo": "cargo",
        "transceiver": "transceiver",
    },
    "LEGACY_ZIP": {
        "mmsi": "MMSI", "base_date_time": "BaseDateTime",
        "lon": "LON", "lat": "LAT", "sog": "SOG", "cog": "COG",
        "heading": "Heading", "nav_status": "Status", "vessel_name": "VesselName",
        "imo": "IMO", "call_sign": "CallSign", "vessel_type": "VesselType",
        "length": "Length", "width": "Width", "draft": "Draft", "cargo": "Cargo",
        "transceiver": "TransceiverClass",
    },
}
REQUIRED_FIELDS = ("mmsi", "base_date_time", "lon", "lat")
STAGING_COLUMNS = (
    "source_line", "port_code", "mmsi", "base_date_time", "bucket_minute",
    "lon", "lat", "sog", "cog", "heading", "nav_status", "vessel_name",
    "imo", "call_sign", "vessel_type", "vessel_category", "length", "width",
    "draft", "cargo", "transceiver",
)
VESSEL_ATTRIBUTES = (
    "vessel_name", "imo", "call_sign", "vessel_type", "length", "width",
    "draft", "cargo", "transceiver",
)


@dataclass(frozen=True, slots=True)
class AisPoint:
    source_line: int
    port_code: str
    mmsi: int
    base_date_time: datetime
    bucket_minute: datetime
    lon: float
    lat: float
    sog: float | None
    cog: float | None
    heading: int | None
    nav_status: int
    vessel_name: str | None
    imo: str | None
    call_sign: str | None
    vessel_type: int | None
    vessel_category: str
    length: float | None
    width: float | None
    draft: float | None
    cargo: int | None
    transceiver: str | None

    def staging_values(self) -> tuple:
        return (
            self.source_line, self.port_code, self.mmsi,
            self.base_date_time.isoformat(), self.bucket_minute.isoformat(),
            self.lon, self.lat, self.sog, self.cog, self.heading, self.nav_status,
            self.vessel_name, self.imo, self.call_sign, self.vessel_type,
            self.vessel_category, self.length, self.width, self.draft,
            self.cargo, self.transceiver,
        )


def vessel_category(vessel_type: int | None) -> str:
    if vessel_type is None:
        return "OTHER"
    if 70 <= vessel_type <= 79:
        return "CARGO"
    if 80 <= vessel_type <= 89:
        return "TANKER"
    if 60 <= vessel_type <= 69:
        return "PASSENGER"
    if vessel_type in (31, 32) or 50 <= vessel_type <= 59:
        return "TUG_SERVICE"
    if vessel_type == 30:
        return "FISHING"
    if vessel_type in (36, 37):
        return "PLEASURE"
    return "OTHER"


def port_for_point(lon: float, lat: float, selected_ports: Sequence[str]) -> str | None:
    if not math.isfinite(lon) or not math.isfinite(lat):
        return None
    if not (-180 <= lon <= 180 and -90 <= lat <= 90):
        return None
    for port_code in selected_ports:
        west, south, east, north = PORT_BBOXES[port_code]
        if west <= lon <= east and south <= lat <= north:
            return port_code
    return None


def build_column_index(header: Sequence[str], source_type: str) -> dict[str, int]:
    names = {name.strip().lstrip("\ufeff"): index for index, name in enumerate(header)}
    index = {
        canonical: names[source_name]
        for canonical, source_name in SOURCE_COLUMNS[source_type].items()
        if source_name in names
    }
    missing = [field for field in REQUIRED_FIELDS if field not in index]
    if missing:
        raise ValueError(f"{source_type} missing required columns: {', '.join(missing)}")
    return index


def _cell(row: Sequence[str], columns: Mapping[str, int], name: str) -> str:
    index = columns.get(name)
    return row[index].strip() if index is not None and index < len(row) else ""


def _finite_float(value: str) -> float | None:
    if not value:
        return None
    try:
        number = float(value)
    except ValueError:
        return None
    return number if math.isfinite(number) else None


def _integer(value: str) -> int | None:
    number = _finite_float(value)
    return int(number) if number is not None and number.is_integer() else None


def _positive_float(value: str) -> float | None:
    number = _finite_float(value)
    return number if number is not None and number > 0 else None


def parse_ais_row(
    row: Sequence[str], columns: Mapping[str, int], selected_ports: Sequence[str],
    source_line: int, expected_date: date | None = None,
) -> AisPoint | None:
    lon = _finite_float(_cell(row, columns, "lon"))
    lat = _finite_float(_cell(row, columns, "lat"))
    if lon is None or lat is None:
        return None
    port_code = port_for_point(lon, lat, selected_ports)
    if port_code is None:
        return None

    mmsi_text = _cell(row, columns, "mmsi")
    if len(mmsi_text) != 9 or not mmsi_text.isascii() or not mmsi_text.isdigit():
        return None
    mmsi = int(mmsi_text)
    if not 100_000_000 <= mmsi <= 999_999_999:
        return None

    timestamp_text = _cell(row, columns, "base_date_time")
    try:
        timestamp = datetime.fromisoformat(timestamp_text.replace("Z", "+00:00"))
    except ValueError:
        return None
    if timestamp.tzinfo is None:
        timestamp = timestamp.replace(tzinfo=timezone.utc)
    else:
        timestamp = timestamp.astimezone(timezone.utc)
    if expected_date is not None and timestamp.date() != expected_date:
        return None

    sog = _finite_float(_cell(row, columns, "sog"))
    if sog is not None and not 0 <= sog <= 50:
        sog = None
    cog = _finite_float(_cell(row, columns, "cog"))
    if cog is not None and not 0 <= cog < 360:
        cog = None
    heading = _integer(_cell(row, columns, "heading"))
    if heading is not None and not 0 <= heading <= 359:
        heading = None
    nav_status = _integer(_cell(row, columns, "nav_status"))
    if nav_status is None or not 0 <= nav_status <= 15:
        nav_status = 15
    vessel_type = _integer(_cell(row, columns, "vessel_type"))
    if vessel_type is not None and not -32768 <= vessel_type <= 32767:
        vessel_type = None
    cargo = _integer(_cell(row, columns, "cargo"))
    if cargo is not None and not -32768 <= cargo <= 32767:
        cargo = None
    vessel_name = _cell(row, columns, "vessel_name").upper() or None
    imo = _cell(row, columns, "imo") or None
    call_sign = _cell(row, columns, "call_sign").upper() or None
    transceiver = _cell(row, columns, "transceiver").upper()
    if transceiver not in ("A", "B"):
        transceiver = None

    return AisPoint(
        source_line, port_code, mmsi, timestamp,
        timestamp.replace(second=0, microsecond=0), lon, lat, sog, cog,
        heading, nav_status, vessel_name, imo, call_sign, vessel_type,
        vessel_category(vessel_type),
        _positive_float(_cell(row, columns, "length")),
        _positive_float(_cell(row, columns, "width")),
        _positive_float(_cell(row, columns, "draft")), cargo, transceiver,
    )


def source_for_date(data_root: Path, day: date) -> tuple[Path, str]:
    if day < date(2024, 7, 1):
        return data_root / "csv2024" / f"ais-{day:%Y-%m-%d}.csv.zst", "CSV_ZST"
    return data_root / "legacy-2024" / f"AIS_{day:%Y_%m_%d}.zip", "LEGACY_ZIP"


@contextmanager
def open_csv_source(path: Path, source_type: str) -> Iterator[TextIO]:
    if source_type == "CSV_ZST":
        with path.open("rb") as raw:
            with zstandard.ZstdDecompressor().stream_reader(raw) as decoded:
                with io.TextIOWrapper(decoded, encoding="utf-8-sig", newline="") as text_stream:
                    yield text_stream
    elif source_type == "LEGACY_ZIP":
        with zipfile.ZipFile(path) as archive:
            csv_entries = [
                name for name in archive.namelist()
                if name.lower().endswith(".csv") and not name.startswith("__MACOSX/")
            ]
            if len(csv_entries) != 1:
                raise ValueError(f"Expected one CSV in {path.name}, found {len(csv_entries)}")
            with archive.open(csv_entries[0]) as decoded:
                with io.TextIOWrapper(decoded, encoding="utf-8-sig", newline="") as text_stream:
                    yield text_stream
    else:
        raise ValueError(f"Unsupported source type: {source_type}")


CREATE_STAGING_SQL = """
CREATE TEMP TABLE IF NOT EXISTS etl_stage_ais (
    source_line BIGINT NOT NULL,
    port_code VARCHAR(16) NOT NULL,
    mmsi BIGINT NOT NULL,
    base_date_time TIMESTAMPTZ NOT NULL,
    bucket_minute TIMESTAMPTZ NOT NULL,
    lon DOUBLE PRECISION NOT NULL,
    lat DOUBLE PRECISION NOT NULL,
    sog REAL,
    cog REAL,
    heading SMALLINT,
    nav_status SMALLINT,
    vessel_name VARCHAR(128),
    imo VARCHAR(32),
    call_sign VARCHAR(32),
    vessel_type SMALLINT,
    vessel_category VARCHAR(32) NOT NULL,
    length REAL,
    width REAL,
    draft REAL,
    cargo SMALLINT,
    transceiver VARCHAR(8)
) ON COMMIT PRESERVE ROWS
"""


INSERT_POSITIONS_SQL = """
INSERT INTO ais_positions (
    port_code, mmsi, base_date_time, bucket_minute, lon, lat,
    sog, cog, heading, nav_status, geom
)
SELECT d.port_code, d.mmsi, d.base_date_time, d.bucket_minute,
       d.lon, d.lat, d.sog, d.cog, d.heading, d.nav_status,
       ST_SetSRID(ST_MakePoint(d.lon, d.lat), 4326)
FROM (
    SELECT DISTINCT ON (port_code, mmsi, bucket_minute)
           port_code, mmsi, base_date_time, bucket_minute,
           lon, lat, sog, cog, heading, nav_status
    FROM etl_stage_ais
    ORDER BY port_code, mmsi, bucket_minute, base_date_time ASC, source_line ASC
) AS d
WHERE NOT EXISTS (
    SELECT 1 FROM ais_positions AS existing
    WHERE existing.port_code = d.port_code
      AND existing.mmsi = d.mmsi
      AND existing.bucket_minute = d.bucket_minute
      AND existing.base_date_time >= %s
      AND existing.base_date_time < %s
)
ON CONFLICT DO NOTHING
"""


def _vessel_upsert_sql() -> str:
    aggregate_columns = ",\n       ".join(
        f"(ARRAY_AGG({column} ORDER BY base_date_time DESC, source_line DESC) "
        f"FILTER (WHERE {column} IS NOT NULL))[1] AS {column}"
        for column in VESSEL_ATTRIBUTES
    )
    category_aggregate = (
        "(ARRAY_AGG(vessel_category ORDER BY base_date_time DESC, source_line DESC) "
        "FILTER (WHERE vessel_type IS NOT NULL))[1] AS vessel_category"
    )
    insert_columns = ", ".join(("mmsi", *VESSEL_ATTRIBUTES, "vessel_category", "last_seen_at"))
    select_columns = ", ".join(("mmsi", *VESSEL_ATTRIBUTES, "COALESCE(vessel_category, 'OTHER')", "last_seen_at"))
    assignments = ",\n    ".join(
        f"{column} = CASE "
        f"WHEN EXCLUDED.last_seen_at >= COALESCE(vessels.last_seen_at, '-infinity'::timestamptz) "
        f"THEN COALESCE(EXCLUDED.{column}, vessels.{column}) "
        f"ELSE COALESCE(vessels.{column}, EXCLUDED.{column}) END"
        for column in VESSEL_ATTRIBUTES
    )
    return f"""
        INSERT INTO vessels ({insert_columns})
        SELECT {select_columns}
        FROM (
            SELECT mmsi, MAX(base_date_time) AS last_seen_at,
                   {aggregate_columns},
                   {category_aggregate}
            FROM etl_stage_ais
            GROUP BY mmsi
        ) AS latest
        WHERE TRUE
        ON CONFLICT (mmsi) DO UPDATE SET
            {assignments},
            vessel_category = CASE
                WHEN EXCLUDED.vessel_type IS NOT NULL
                 AND (vessels.vessel_type IS NULL OR
                      EXCLUDED.last_seen_at >= COALESCE(vessels.last_seen_at, '-infinity'::timestamptz))
                THEN EXCLUDED.vessel_category ELSE vessels.vessel_category END,
            last_seen_at = GREATEST(vessels.last_seen_at, EXCLUDED.last_seen_at),
            updated_at = NOW()
    """


UPSERT_VESSELS_SQL = _vessel_upsert_sql()


def copy_batch(cursor, points: Sequence[AisPoint]) -> None:
    if not points:
        return
    buffer = io.StringIO(newline="")
    writer = csv.writer(buffer)
    writer.writerows(point.staging_values() for point in points)
    buffer.seek(0)
    columns = ", ".join(STAGING_COLUMNS)
    cursor.copy_expert(
        f"COPY etl_stage_ais ({columns}) FROM STDIN WITH (FORMAT CSV, NULL '')",
        buffer,
    )
    buffer.close()


def ingest_day(connection, data_root: Path, day: date, ports: Sequence[str],
               batch_size: int, force: bool) -> dict[str, int | float | str]:
    path, source_type = source_for_date(data_root, day)
    if not path.is_file():
        raise FileNotFoundError(path)
    filename = path.name
    file_bytes = path.stat().st_size
    with connection.cursor() as cursor:
        cursor.execute("SELECT status FROM etl_file_checkpoint WHERE filename = %s", (filename,))
        checkpoint = cursor.fetchone()
    connection.commit()
    if checkpoint and checkpoint[0] == "COMPLETED" and not force:
        print(f"[{day}] SKIP {filename}: checkpoint already COMPLETED", flush=True)
        return {"status": "SKIPPED", "rows_read": 0, "rows_selected": 0,
                "rows_inserted": 0, "duration_ms": 0}

    with connection.cursor() as cursor:
        cursor.execute("""
            INSERT INTO etl_file_checkpoint
                (filename, source_type, data_date, file_bytes, rows_read,
                 rows_inserted, status, duration_ms, updated_at)
            VALUES (%s, %s, %s, %s, 0, 0, 'RUNNING', NULL, NOW())
            ON CONFLICT (filename) DO UPDATE SET
                source_type = EXCLUDED.source_type,
                data_date = EXCLUDED.data_date,
                file_bytes = EXCLUDED.file_bytes,
                rows_read = 0, rows_inserted = 0, status = 'RUNNING',
                duration_ms = NULL, updated_at = NOW()
        """, (filename, source_type, day, file_bytes))
    connection.commit()

    started = time.monotonic()
    rows_read = 0
    rows_selected = 0
    rows_inserted = 0
    try:
        with connection.cursor() as cursor:
            cursor.execute(CREATE_STAGING_SQL)
            cursor.execute("TRUNCATE etl_stage_ais")
            batch: list[AisPoint] = []
            with open_csv_source(path, source_type) as stream:
                reader = csv.reader(stream)
                columns = build_column_index(next(reader), source_type)
                for source_line, row in enumerate(reader, start=2):
                    rows_read += 1
                    point = parse_ais_row(row, columns, ports, source_line, day)
                    if point is not None:
                        batch.append(point)
                        rows_selected += 1
                    if len(batch) >= batch_size:
                        copy_batch(cursor, batch)
                        batch.clear()
                    if rows_read % 1_000_000 == 0:
                        elapsed = max(time.monotonic() - started, 0.001)
                        print(f"[{day}] read={rows_read:,} selected={rows_selected:,} "
                              f"speed={rows_read / elapsed:,.0f} rows/s", flush=True)
                copy_batch(cursor, batch)

            day_start = datetime.combine(day, midnight.min, tzinfo=timezone.utc)
            day_end = day_start + timedelta(days=1)
            cursor.execute(INSERT_POSITIONS_SQL, (day_start, day_end))
            rows_inserted = cursor.rowcount
            cursor.execute(UPSERT_VESSELS_SQL)
            vessel_rows = cursor.rowcount
            duration_ms = int((time.monotonic() - started) * 1000)
            cursor.execute("""
                UPDATE etl_file_checkpoint
                SET rows_read = %s, rows_inserted = %s, status = 'COMPLETED',
                    duration_ms = %s, updated_at = NOW()
                WHERE filename = %s
            """, (rows_read, rows_inserted, duration_ms, filename))
        connection.commit()
        elapsed = max(duration_ms / 1000, 0.001)
        print(f"[{day}] COMPLETED {filename}: read={rows_read:,}, "
              f"selected={rows_selected:,}, inserted={rows_inserted:,}, "
              f"vessels_upserted={vessel_rows:,}, elapsed={elapsed:.1f}s, "
              f"speed={rows_read / elapsed:,.0f} rows/s", flush=True)
        return {"status": "COMPLETED", "rows_read": rows_read,
                "rows_selected": rows_selected, "rows_inserted": rows_inserted,
                "duration_ms": duration_ms}
    except Exception:
        connection.rollback()
        duration_ms = int((time.monotonic() - started) * 1000)
        with connection.cursor() as cursor:
            cursor.execute("""
                UPDATE etl_file_checkpoint
                SET rows_read = %s, rows_inserted = 0, status = 'FAILED',
                    duration_ms = %s, updated_at = NOW()
                WHERE filename = %s
            """, (rows_read, duration_ms, filename))
        connection.commit()
        print(f"[{day}] FAILED {filename}: read={rows_read:,}, "
              f"elapsed={duration_ms / 1000:.1f}s", file=sys.stderr, flush=True)
        raise


def parse_args(argv: Sequence[str] | None = None) -> argparse.Namespace:
    username = os.environ.get("USER") or getpass.getuser()
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--data-root", type=Path, default=DEFAULT_DATA_ROOT)
    parser.add_argument("--start", type=date.fromisoformat, default=date(2024, 6, 1))
    parser.add_argument("--end", type=date.fromisoformat, default=date(2024, 8, 31))
    parser.add_argument("--db-dsn", default=os.environ.get("DB_DSN") or
                        f"host=localhost port=5432 dbname=atlas_transit user={username}")
    parser.add_argument("--ports", default="USLAX,USNYC,USHOU")
    parser.add_argument("--batch-size", type=int, default=50_000)
    parser.add_argument("--force", action="store_true")
    args = parser.parse_args(argv)
    if args.end < args.start:
        parser.error("--end must be on or after --start")
    if args.batch_size < 1:
        parser.error("--batch-size must be positive")
    ports = tuple(dict.fromkeys(part.strip().upper() for part in args.ports.split(",") if part.strip()))
    if not ports or any(port not in PORT_BBOXES for port in ports):
        parser.error("--ports must contain only USLAX, USNYC, USHOU")
    args.ports = ports
    return args


def main(argv: Sequence[str] | None = None) -> int:
    args = parse_args(argv)
    started = time.monotonic()
    totals = {"rows_read": 0, "rows_selected": 0, "rows_inserted": 0}
    skipped = 0
    with psycopg2.connect(args.db_dsn) as connection:
        day = args.start
        while day <= args.end:
            result = ingest_day(connection, args.data_root, day, args.ports,
                                args.batch_size, args.force)
            if result["status"] == "SKIPPED":
                skipped += 1
            for key in totals:
                totals[key] += int(result[key])
            day += timedelta(days=1)
    elapsed = time.monotonic() - started
    print(f"SUMMARY days={(args.end - args.start).days + 1}, skipped={skipped}, "
          f"read={totals['rows_read']:,}, selected={totals['rows_selected']:,}, "
          f"inserted={totals['rows_inserted']:,}, elapsed={elapsed:.1f}s", flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
