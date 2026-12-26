#!/usr/bin/env python3
"""Export a compact, reproducible AIS seed SQL bundle after Flyway V1-V6."""

from __future__ import annotations

import argparse
import getpass
import gzip
import os
import tempfile
from datetime import date, datetime, timedelta
from pathlib import Path
from typing import Sequence

import psycopg2


PORT_CODES = ("USLAX", "USNYC", "USHOU")
DEFAULT_OUTPUT = Path("exports/seed_candidate.sql.gz")

FIND_WINDOW_SQL = """
WITH hourly AS (
    SELECT date_trunc('hour', base_date_time) AS hour_start, COUNT(*) AS point_count
    FROM ais_positions
    WHERE port_code = %s
    GROUP BY 1
)
SELECT candidate.hour_start, SUM(included.point_count)::bigint AS total_points
FROM hourly AS candidate
JOIN hourly AS included
  ON included.hour_start >= candidate.hour_start
 AND included.hour_start < candidate.hour_start + make_interval(hours => %s)
GROUP BY candidate.hour_start
ORDER BY total_points DESC, candidate.hour_start ASC
LIMIT 1
"""

SAMPLE_POSITIONS_SQL = """
WITH candidates AS (
    SELECT port_code, mmsi, base_date_time, bucket_minute, lon, lat,
           sog, cog, heading, nav_status,
           ROW_NUMBER() OVER (ORDER BY base_date_time, mmsi) AS row_number,
           COUNT(*) OVER () AS total_count
    FROM ais_positions
    WHERE port_code = %s AND base_date_time >= %s AND base_date_time < %s
), ranked AS (
    SELECT *, ((row_number - 1) * %s / total_count)::bigint AS sample_bucket
    FROM candidates
)
SELECT DISTINCT ON (sample_bucket)
       port_code, mmsi, base_date_time, bucket_minute, lon, lat,
       sog, cog, heading, nav_status
FROM ranked
ORDER BY sample_bucket, row_number
"""

POSITION_INSERT = """
INSERT INTO ais_positions
    (port_code, mmsi, base_date_time, bucket_minute, lon, lat,
     sog, cog, heading, nav_status, geom)
VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s,
        ST_SetSRID(ST_MakePoint(%s, %s), 4326))
ON CONFLICT DO NOTHING;
"""

VESSEL_INSERT = """
INSERT INTO vessels
    (mmsi, vessel_name, imo, call_sign, vessel_type, vessel_category,
     length, width, draft, cargo, transceiver, last_seen_at)
VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s)
ON CONFLICT (mmsi) DO NOTHING;
"""

PORT_CALL_INSERT = """
INSERT INTO port_calls
    (port_code, mmsi, vessel_category, entered_at, exited_at,
     anchorage_wait_min, berth_stay_min, total_stay_min, stay_type,
     point_count, max_draft)
VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s)
ON CONFLICT (port_code, mmsi, entered_at) DO NOTHING;
"""

METRIC_INSERT = """
INSERT INTO port_daily_metrics
    (port_code, metric_date, active_vessels, anchored_vessels,
     berthed_vessels, arrivals, departures, avg_anchorage_wait_min,
     congestion_index, type_breakdown)
VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s::jsonb)
ON CONFLICT (port_code, metric_date) DO NOTHING;
"""

LAND_CORRIDOR_METRIC_INSERT = """
INSERT INTO land_corridor_metrics
    (port_code, corridor_code, bucket_time, avg_speed_kph, volume_veh_per_hr,
     truck_share_pct, congestion_index, status, source_type)
VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s)
ON CONFLICT (port_code, corridor_code, bucket_time) DO NOTHING;
"""

LAND_HUB_METRIC_INSERT = """
INSERT INTO land_hub_metrics
    (port_code, hub_code, bucket_time, queue_wait_min, throughput_teu_per_hr,
     utilization_pct, congestion_index, status, source_type)
VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s)
ON CONFLICT (port_code, hub_code, bucket_time) DO NOTHING;
"""

LAND_DAILY_METRIC_INSERT = """
INSERT INTO land_daily_metrics
    (port_code, metric_date, avg_corridor_congestion, highway_congestion_index,
     rail_utilization_pct, avg_gate_queue_min, peak_gate_queue_min,
     total_freight_volume, rail_mode_share_pct,
     bottleneck_corridor_code, bottleneck_hub_code, sea_land_lag_hours)
VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s)
ON CONFLICT (port_code, metric_date) DO NOTHING;
"""


def parse_args(argv: Sequence[str] | None = None) -> argparse.Namespace:
    username = os.environ.get("USER") or getpass.getuser()
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--db-dsn", default=os.environ.get("DB_DSN") or
                        f"host=localhost port=5432 dbname=atlas_transit user={username}")
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT)
    parser.add_argument("--per-port", type=int, default=17_500)
    parser.add_argument("--min-per-port", type=int, default=15_000)
    parser.add_argument("--window-hours", type=int, default=12)
    parser.add_argument("--window-start", type=datetime.fromisoformat,
                        help="Use one fixed UTC window for all ports (for example 2024-07-01T12:00:00+00:00)")
    parser.add_argument("--daily-start", type=date.fromisoformat, help="First UTC day of both daily series (inclusive)")
    parser.add_argument("--daily-end", type=date.fromisoformat, help="Last UTC day of both daily series (inclusive)")
    args = parser.parse_args(argv)
    if (args.daily_start is None) != (args.daily_end is None):
        parser.error("Supply both --daily-start and --daily-end")
    if args.daily_start and args.daily_start > args.daily_end:
        parser.error("Invalid daily range")
    if args.per_port < 1 or args.min_per_port < 1 or args.min_per_port > args.per_port:
        parser.error("Require 1 <= --min-per-port <= --per-port")
    if not 1 <= args.window_hours <= 48:
        parser.error("--window-hours must be between 1 and 48")
    if args.window_start is not None and args.window_start.utcoffset() != timedelta(0):
        parser.error("--window-start must be timezone-aware UTC")
    return args


def write_statement(output, cursor, template: str, values: tuple) -> None:
    output.write(cursor.mogrify(template, values).decode("utf-8"))


def collect_sample(cursor, port_code: str, per_port: int, minimum: int,
                   window_hours: int, window_start: datetime | None = None
                   ) -> tuple[list[tuple], object, object, int]:
    if window_start is None:
        cursor.execute(FIND_WINDOW_SQL, (port_code, window_hours))
        window = cursor.fetchone()
        start = None if window is None else window[0]
        available = 0 if window is None else window[1]
    else:
        start = window_start
        cursor.execute("""SELECT COUNT(*) FROM ais_positions WHERE port_code = %s
                          AND base_date_time >= %s AND base_date_time < %s""",
                       (port_code, start, start + timedelta(hours=window_hours)))
        available = cursor.fetchone()[0]
    if available < minimum:
        raise RuntimeError(
            f"{port_code}: selected {window_hours}-hour window contains only "
            f"{available:,} points; need at least {minimum:,}"
        )
    end = start + timedelta(hours=window_hours)
    cursor.execute(SAMPLE_POSITIONS_SQL, (port_code, start, end, per_port))
    positions = cursor.fetchall()
    if not minimum <= len(positions) <= per_port:
        raise RuntimeError(f"{port_code}: sampled {len(positions):,} points, expected {minimum:,}-{per_port:,}")
    return positions, start, end, available


def export_seed(dsn: str, output_path: Path, per_port: int,
                minimum: int, window_hours: int,
                window_start: datetime | None = None, *,
                daily_start: date | None = None, daily_end: date | None = None) -> dict[str, int]:
    if output_path.exists():
        raise FileExistsError(f"Refusing to overwrite {output_path}. Choose a new --output.")
    output_path.parent.mkdir(parents=True, exist_ok=True)
    selected: dict[str, tuple[list[tuple], object, object, int]] = {}
    all_mmsi: set[int] = set()
    counts = {
        "positions": 0, "vessels": 0, "port_calls": 0, "port_daily_metrics": 0,
        "land_corridor_metrics": 0, "land_hub_metrics": 0, "land_daily_metrics": 0,
    }

    with psycopg2.connect(dsn) as connection:
        connection.set_session(readonly=True, isolation_level="REPEATABLE READ")
        with connection.cursor() as cursor:
            cursor.execute("SET TIME ZONE 'UTC'")
            for port_code in PORT_CODES:
                sample = collect_sample(cursor, port_code, per_port, minimum,
                                        window_hours, window_start)
                selected[port_code] = sample
                all_mmsi.update(row[1] for row in sample[0])
                print(f"{port_code}: window={sample[1].isoformat()} to {sample[2].isoformat()}, "
                      f"available={sample[3]:,}, sampled={len(sample[0]):,}", flush=True)

            with tempfile.NamedTemporaryFile(dir=output_path.parent, suffix=".sql.gz.tmp", delete=False) as tmp:
                temp_path = Path(tmp.name)
            try:
                with gzip.open(temp_path, "wt", encoding="utf-8", compresslevel=6) as output:
                    output.write("-- AtlasTransit seed: apply Flyway V1-V6 before loading.\n")
                    output.write("BEGIN;\nSET TIME ZONE 'UTC';\n")

                    cursor.execute("""
                        SELECT mmsi, vessel_name, imo, call_sign, vessel_type,
                               vessel_category, length, width, draft, cargo,
                               transceiver, last_seen_at
                        FROM vessels WHERE mmsi = ANY(%s) ORDER BY mmsi
                    """, (list(all_mmsi),))
                    for row in cursor:
                        write_statement(output, cursor, VESSEL_INSERT, row)
                        counts["vessels"] += 1

                    for port_code in PORT_CODES:
                        positions, start, end, _ = selected[port_code]
                        first_day = daily_start or start.date()
                        last_day = daily_end or (end - timedelta(microseconds=1)).date()
                        if first_day > start.date() or last_day < (end - timedelta(microseconds=1)).date():
                            raise ValueError("Daily range must cover the playback window")
                        output.write(f"\n-- {port_code}: {start.isoformat()} to {end.isoformat()}\n")
                        for row in positions:
                            values = (*row, row[4], row[5])
                            write_statement(output, cursor, POSITION_INSERT, values)
                            counts["positions"] += 1

                        port_mmsi = list({row[1] for row in positions})
                        cursor.execute("""
                            SELECT port_code, mmsi, vessel_category, entered_at,
                                   exited_at, anchorage_wait_min, berth_stay_min,
                                   total_stay_min, stay_type, point_count, max_draft
                            FROM port_calls
                            WHERE port_code = %s AND mmsi = ANY(%s)
                              AND entered_at < %s AND exited_at >= %s
                            ORDER BY entered_at, mmsi
                        """, (port_code, port_mmsi, end, start))
                        for row in cursor:
                            write_statement(output, cursor, PORT_CALL_INSERT, row)
                            counts["port_calls"] += 1

                        cursor.execute("""
                            SELECT port_code, metric_date, active_vessels,
                                   anchored_vessels, berthed_vessels, arrivals,
                                   departures, avg_anchorage_wait_min,
                                   congestion_index, type_breakdown::text
                            FROM port_daily_metrics
                            WHERE port_code = %s
                              AND metric_date >= %s AND metric_date <= %s
                            ORDER BY metric_date
                        """, (port_code, first_day, last_day))
                        if daily_start and cursor.rowcount != (last_day - first_day).days + 1:
                            raise ValueError(f"{port_code}: incomplete port_daily_metrics series")
                        for row in cursor:
                            write_statement(output, cursor, METRIC_INSERT, row)
                            counts["port_daily_metrics"] += 1

                        cursor.execute("""
                            SELECT port_code, corridor_code, bucket_time, avg_speed_kph,
                                   volume_veh_per_hr, truck_share_pct, congestion_index,
                                   status, source_type
                            FROM land_corridor_metrics
                            WHERE port_code = %s AND bucket_time >= %s AND bucket_time < %s
                            ORDER BY bucket_time, corridor_code
                        """, (port_code, start, end))
                        for row in cursor:
                            write_statement(output, cursor, LAND_CORRIDOR_METRIC_INSERT, row)
                            counts["land_corridor_metrics"] += 1

                        cursor.execute("""
                            SELECT port_code, hub_code, bucket_time, queue_wait_min,
                                   throughput_teu_per_hr, utilization_pct, congestion_index,
                                   status, source_type
                            FROM land_hub_metrics
                            WHERE port_code = %s AND bucket_time >= %s AND bucket_time < %s
                            ORDER BY bucket_time, hub_code
                        """, (port_code, start, end))
                        for row in cursor:
                            write_statement(output, cursor, LAND_HUB_METRIC_INSERT, row)
                            counts["land_hub_metrics"] += 1

                        cursor.execute("""
                            SELECT port_code, metric_date, avg_corridor_congestion,
                                   highway_congestion_index, rail_utilization_pct,
                                   avg_gate_queue_min, peak_gate_queue_min,
                                   total_freight_volume, rail_mode_share_pct,
                                   bottleneck_corridor_code, bottleneck_hub_code,
                                   sea_land_lag_hours
                            FROM land_daily_metrics
                            WHERE port_code = %s
                              AND metric_date >= %s AND metric_date <= %s
                            ORDER BY metric_date
                        """, (port_code, first_day, last_day))
                        if daily_start and cursor.rowcount != (last_day - first_day).days + 1:
                            raise ValueError(f"{port_code}: incomplete land_daily_metrics series")
                        for row in cursor:
                            write_statement(output, cursor, LAND_DAILY_METRIC_INSERT, row)
                            counts["land_daily_metrics"] += 1

                    output.write("COMMIT;\n")
                # Publish only a complete file, even if a concurrent export wins the race.
                os.link(temp_path, output_path)
            finally:
                temp_path.unlink(missing_ok=True)
    return counts


def main(argv: Sequence[str] | None = None) -> int:
    args = parse_args(argv)
    counts = export_seed(args.db_dsn, args.output, args.per_port,
                         args.min_per_port, args.window_hours, args.window_start,
                         daily_start=args.daily_start, daily_end=args.daily_end)
    print(f"Wrote {args.output}: " + ", ".join(f"{name}={count:,}" for name, count in counts.items()),
          flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
