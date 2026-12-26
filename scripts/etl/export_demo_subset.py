#!/usr/bin/env python3
"""Stream a three-port, seven-day SQL/CSV bundle for the public demo.

Apply Flyway V1-V3 before importing the result with ``psql -v ON_ERROR_STOP=1``.
The output deliberately excludes users, bookmarks, jobs and raw NOAA files.
"""

from __future__ import annotations

import argparse
import getpass
import gzip
import hashlib
import json
import os
from datetime import date, datetime, time, timedelta, timezone
from pathlib import Path

import psycopg2


PORTS = ("USLAX", "USNYC", "USHOU")
TABLES = {
    "vessels": ("mmsi", "vessel_name", "imo", "call_sign", "vessel_type",
                "vessel_category", "length", "width", "draft", "cargo",
                "transceiver", "last_seen_at", "updated_at"),
    "ais_positions": ("port_code", "mmsi", "base_date_time", "bucket_minute",
                      "lon", "lat", "sog", "cog", "heading", "nav_status", "geom"),
    "port_calls": ("port_code", "mmsi", "vessel_category", "entered_at", "exited_at",
                   "anchorage_wait_min", "berth_stay_min", "total_stay_min", "stay_type",
                   "point_count", "max_draft"),
    "port_daily_metrics": ("port_code", "metric_date", "active_vessels",
                           "anchored_vessels", "berthed_vessels", "arrivals",
                           "departures", "avg_anchorage_wait_min", "congestion_index",
                           "type_breakdown"),
}


def parse_args():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--db-dsn", default=os.environ.get("DB_DSN") or
                        f"host=127.0.0.1 port=5432 dbname=atlas_transit user={getpass.getuser()}")
    parser.add_argument("--start-date", type=date.fromisoformat, default=date(2024, 7, 1))
    parser.add_argument("--days", type=int, default=7)
    parser.add_argument("--output", type=Path, default=Path("demo_subset.sql.gz"))
    parser.add_argument("--force", action="store_true")
    args = parser.parse_args()
    if not 1 <= args.days <= 31:
        parser.error("--days must be 1-31")
    if args.output.exists() and not args.force:
        parser.error("Output already exists; pass --force to replace it")
    return args


def source_query(table, start, end):
    if table == "vessels":
        return """
            SELECT v.* FROM vessels v WHERE v.mmsi IN (
              SELECT p.mmsi FROM ais_positions p
              WHERE p.port_code = ANY(%s) AND p.base_date_time >= %s
                AND p.base_date_time < %s
              UNION
              SELECT c.mmsi FROM port_calls c
              WHERE c.port_code = ANY(%s) AND c.entered_at < %s
                AND c.exited_at >= %s
            ) ORDER BY v.mmsi
        """, (list(PORTS), start, end, list(PORTS), end, start)
    if table == "ais_positions":
        return """
            SELECT port_code, mmsi, base_date_time, bucket_minute, lon, lat,
                   sog, cog, heading, nav_status, geom
            FROM ais_positions WHERE port_code = ANY(%s)
              AND base_date_time >= %s AND base_date_time < %s
            ORDER BY port_code, base_date_time, mmsi
        """, (list(PORTS), start, end)
    if table == "port_calls":
        return """
            SELECT port_code, mmsi, vessel_category, entered_at, exited_at,
                   anchorage_wait_min, berth_stay_min, total_stay_min, stay_type,
                   point_count, max_draft
            FROM port_calls WHERE port_code = ANY(%s)
              AND entered_at < %s AND exited_at >= %s
            ORDER BY port_code, entered_at, mmsi
        """, (list(PORTS), end, start)
    return """
        SELECT port_code, metric_date, active_vessels, anchored_vessels,
               berthed_vessels, arrivals, departures, avg_anchorage_wait_min,
               congestion_index, type_breakdown
        FROM port_daily_metrics WHERE port_code = ANY(%s)
          AND metric_date >= %s AND metric_date < %s
        ORDER BY port_code, metric_date
    """, (list(PORTS), start.date(), end.date())


def count_rows(cursor, query, params):
    unordered = query.rsplit("ORDER BY", 1)[0]
    cursor.execute("SELECT COUNT(*) FROM (" + unordered + ") demo_rows", params)
    return cursor.fetchone()[0]


def export(args):
    start = datetime.combine(args.start_date, time.min, tzinfo=timezone.utc)
    end = start + timedelta(days=args.days)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    temporary = args.output.with_name(args.output.name + ".tmp")
    counts = {}
    try:
        with psycopg2.connect(args.db_dsn) as connection:
            connection.set_session(readonly=True, isolation_level="REPEATABLE READ")
            with connection.cursor() as cursor, gzip.open(temporary, "wb", compresslevel=3) as output:
                cursor.execute("SET TIME ZONE 'UTC'")
                output.write(b"-- AtlasTransit demo subset. Apply Flyway V1-V3 first.\n")
                output.write(b"BEGIN;\nSET TIME ZONE 'UTC';\n")
                for table, columns in TABLES.items():
                    query, params = source_query(table, start, end)
                    # Use the same snapshot for the recorded count and streamed data.
                    counts[table] = count_rows(cursor, query, params)
                    column_list = ", ".join(columns)
                    output.write((f"\n-- {table}: {counts[table]} rows\n"
                                  f"COPY {table} ({column_list}) FROM STDIN WITH (FORMAT csv);\n").encode())
                    quoted_query = cursor.mogrify(query, params).decode("utf-8")
                    cursor.copy_expert(f"COPY ({quoted_query}) TO STDOUT WITH (FORMAT csv)", output)
                    output.write(b"\\.\n")
                    print(f"{table}: {counts[table]:,} rows", flush=True)
                output.write(b"COMMIT;\n")
        temporary.replace(args.output)
    except Exception:
        temporary.unlink(missing_ok=True)
        raise
    hasher = hashlib.sha256()
    with args.output.open("rb") as source:
        for block in iter(lambda: source.read(1024 * 1024), b""):
            hasher.update(block)
    digest = hasher.hexdigest()
    manifest = {"start_utc": start.isoformat(), "end_exclusive_utc": end.isoformat(),
                "ports": list(PORTS), "rows": counts, "bytes": args.output.stat().st_size,
                "sha256": digest, "import_after": "Flyway V1-V3"}
    manifest_path = args.output.with_suffix(args.output.suffix + ".manifest.json")
    manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    print(f"Wrote {args.output} ({manifest['bytes']:,} bytes) and {manifest_path}", flush=True)
    return manifest


if __name__ == "__main__":
    export(parse_args())
