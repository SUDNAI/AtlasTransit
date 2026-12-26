#!/usr/bin/env python3
"""Ingest port-hinterland land corridor & hub traffic metrics into PostgreSQL.

Modes:
  calibrated (default): Generates deterministic 5-min (or configurable) metrics coupled
      to real maritime `port_daily_metrics` and `port_calls` in PostgreSQL, incorporating
      each port's local timezone diurnal freight waves and a 4-6h sea-to-land lag.
  csv: Imports real external sensor CSV files (Caltrans PeMS / NYSDOT / TxDOT style)
      with source_type='EXTERNAL_CSV', then recomputes `land_daily_metrics`.
"""

from __future__ import annotations

import argparse
import csv
import getpass
import hashlib
import io
import math
import os
import sys
from collections import defaultdict
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Iterable, Sequence
from zoneinfo import ZoneInfo

try:
    import psycopg2
except ImportError:  # pragma: no cover - unit tests can run without psycopg2
    psycopg2 = None  # type: ignore[assignment]


CORRIDOR_CSV_REQUIRED = (
    "port_code", "corridor_code", "bucket_time",
    "avg_speed_kph", "volume_veh_per_hr", "truck_share_pct",
)
HUB_CSV_REQUIRED = (
    "port_code", "hub_code", "bucket_time",
    "queue_wait_min", "throughput_teu_per_hr", "utilization_pct",
)


def clamp(value: float, low: float, high: float) -> float:
    return max(low, min(high, value))


def deterministic_noise(key: str, step: int) -> float:
    """Stable pseudo-normal-ish value in [-1.0, 1.0] keyed by identifier and time step."""
    digest = hashlib.blake2b(f"{key}:{step}".encode("utf-8"), digest_size=8).digest()
    raw = int.from_bytes(digest, "big") / float((1 << 64) - 1)
    return raw * 2.0 - 1.0


def corridor_congestion_index(avg_speed_kph: float, free_flow_speed_kph: float,
                              volume_veh_per_hr: int, capacity_veh_per_hr: int) -> float:
    if free_flow_speed_kph <= 0 or capacity_veh_per_hr <= 0:
        return 0.0
    speed_drop = clamp(1.0 - avg_speed_kph / free_flow_speed_kph, 0.0, 1.0)
    vc_ratio = clamp(volume_veh_per_hr / capacity_veh_per_hr, 0.0, 1.25) / 1.25
    return round(clamp((0.65 * speed_drop + 0.35 * vc_ratio) * 100.0, 0.0, 100.0), 1)


def hub_congestion_index(queue_wait_min: float, utilization_pct: float) -> float:
    queue_score = clamp(queue_wait_min / 90.0, 0.0, 1.0)
    util_score = clamp(utilization_pct / 100.0, 0.0, 1.0)
    return round(clamp((0.55 * queue_score + 0.45 * util_score) * 100.0, 0.0, 100.0), 1)


def traffic_status(congestion_index: float) -> str:
    if congestion_index < 30.0:
        return "FREE"
    if congestion_index < 55.0:
        return "MODERATE"
    if congestion_index < 75.0:
        return "CONGESTED"
    return "SEVERE"


def highway_diurnal_factor(local_hour: float, is_weekend: bool) -> float:
    """Two-peak drayage & commuter curve: morning surge (07:30-10:30), afternoon peak (14:30-18:00)."""
    morning = math.exp(-((local_hour - 8.75) / 2.2) ** 2) * 0.56
    midday = math.exp(-((local_hour - 12.2) / 3.0) ** 2) * 0.25
    evening = math.exp(-((local_hour - 16.4) / 2.4) ** 2) * 0.62
    base = 0.26 + morning + midday + evening
    return base * (0.76 if is_weekend else 1.0)


def rail_diurnal_factor(local_hour: float, is_weekend: bool) -> float:
    """Overnight switching + steady daytime intermodal departures."""
    night_switch = math.exp(-(((local_hour - 1.5) % 24.0) / 3.6) ** 2) * 0.34
    night_late = math.exp(-(((local_hour - 22.5) % 24.0) / 3.2) ** 2) * 0.28
    day_ops = math.exp(-((local_hour - 13.5) / 4.2) ** 2) * 0.24
    base = 0.42 + night_switch + night_late + day_ops
    return base * (0.86 if is_weekend else 1.0)


def gate_diurnal_factor(local_hour: float, is_weekend: bool, is_rail_yard: bool) -> float:
    if is_rail_yard:
        return rail_diurnal_factor(local_hour, is_weekend)
    morning_open = math.exp(-((local_hour - 9.2) / 2.6) ** 2) * 0.62
    afternoon_rush = math.exp(-((local_hour - 14.8) / 2.8) ** 2) * 0.58
    base = 0.20 + morning_open + afternoon_rush
    return base * (0.68 if is_weekend else 1.0)


def parse_iso_utc(raw: str) -> datetime:
    text = raw.strip()
    if text.endswith("Z"):
        text = text[:-1] + "+00:00"
    dt = datetime.fromisoformat(text)
    if dt.tzinfo is None:
        return dt.replace(tzinfo=timezone.utc)
    return dt.astimezone(timezone.utc)


def compute_corridor_sample(
    corridor: dict[str, Any],
    bucket_time: datetime,
    tz: ZoneInfo,
    lagged_sea_load: float,
    step_idx: int,
) -> tuple[Any, ...]:
    local_dt = bucket_time.astimezone(tz)
    local_hour = local_dt.hour + local_dt.minute / 60.0
    is_weekend = local_dt.weekday() >= 5
    code = corridor["corridor_code"]
    mode = corridor["mode"]
    free_flow = float(corridor["free_flow_speed_kph"])
    capacity = int(corridor["capacity_veh_per_hr"])

    # Slight static personality per corridor so bottlenecks naturally emerge
    corr_bias = 0.90 + 0.22 * ((int(hashlib.md5(code.encode("utf-8")).hexdigest()[:4], 16) % 100) / 100.0)
    wave_noise = deterministic_noise(code, step_idx) * 0.06
    slow_noise = deterministic_noise(code + ":slow", step_idx // 12) * 0.08

    if mode == "HIGHWAY":
        diurnal = highway_diurnal_factor(local_hour, is_weekend)
        # Strong positive coupling to lagged maritime congestion (0..1 scale)
        maritime_factor = 0.62 + 0.78 * clamp(lagged_sea_load, 0.0, 1.35)
        vc = clamp(diurnal * maritime_factor * corr_bias + wave_noise + slow_noise, 0.14, 1.18)
        volume = int(round(capacity * vc))
        # BPR-like speed degradation
        bpr_drop = 0.16 * (vc ** 3.1) + 0.28 * max(0.0, vc - 0.50)
        avg_speed = round(clamp(free_flow * (1.0 - bpr_drop) * (1.0 + wave_noise * 0.25),
                                free_flow * 0.24, free_flow * 1.02), 1)
        truck_share = round(clamp(16.0 + 18.0 * clamp(lagged_sea_load, 0.0, 1.2)
                                  + (6.0 if not is_weekend else -4.0) + slow_noise * 12.0, 9.0, 46.0), 1)
    else:
        diurnal = rail_diurnal_factor(local_hour, is_weekend)
        maritime_factor = 0.66 + 0.68 * clamp(lagged_sea_load, 0.0, 1.35)
        vc = clamp(diurnal * maritime_factor * corr_bias + wave_noise * 0.8 + slow_noise, 0.18, 1.08)
        volume = int(round(capacity * vc))
        avg_speed = round(clamp(free_flow * (1.0 - 0.44 * max(0.0, vc - 0.25)) * (1.0 + wave_noise * 0.15),
                                free_flow * 0.36, free_flow * 1.0), 1)
        truck_share = 0.0

    congestion = corridor_congestion_index(avg_speed, free_flow, volume, capacity)
    status = traffic_status(congestion)
    return (
        corridor["port_code"], code, bucket_time,
        avg_speed, volume, truck_share, congestion, status, "CALIBRATED",
    )


def compute_hub_sample(
    hub: dict[str, Any],
    bucket_time: datetime,
    tz: ZoneInfo,
    lagged_sea_load: float,
    step_idx: int,
) -> tuple[Any, ...]:
    local_dt = bucket_time.astimezone(tz)
    local_hour = local_dt.hour + local_dt.minute / 60.0
    is_weekend = local_dt.weekday() >= 5
    code = hub["hub_code"]
    capacity = int(hub["capacity_teu_per_hr"])
    is_rail_yard = hub["hub_type"] == "INTERMODAL_YARD"

    hub_bias = 0.88 + 0.26 * ((int(hashlib.md5(code.encode("utf-8")).hexdigest()[:4], 16) % 100) / 100.0)
    wave_noise = deterministic_noise(code, step_idx) * 0.05
    slow_noise = deterministic_noise(code + ":slow", step_idx // 10) * 0.09

    diurnal = gate_diurnal_factor(local_hour, is_weekend, is_rail_yard)
    maritime_factor = 0.58 + 0.84 * clamp(lagged_sea_load, 0.0, 1.35)
    util_ratio = clamp(diurnal * maritime_factor * hub_bias + wave_noise + slow_noise, 0.16, 1.12)
    util_pct = round(clamp(util_ratio * 100.0, 12.0, 100.0), 1)
    throughput = int(round(capacity * min(util_ratio, 1.04)))

    # Nonlinear queue buildup once utilization exceeds ~60%
    base_queue = 8.0 if is_rail_yard else 11.0
    surge = 58.0 * (max(0.0, util_ratio - 0.35) ** 1.75)
    queue_min = round(clamp(base_queue + surge + slow_noise * 14.0, 4.0, 110.0), 1)
    congestion = hub_congestion_index(queue_min, util_pct)
    status = traffic_status(congestion)
    return (
        hub["port_code"], code, bucket_time,
        queue_min, throughput, util_pct, congestion, status, "CALIBRATED",
    )


def parse_corridor_csv_row(row: dict[str, str], meta_map: dict[str, dict[str, Any]]) -> tuple[Any, ...]:
    for col in CORRIDOR_CSV_REQUIRED:
        if col not in row or row[col] == "":
            raise ValueError(f"Missing required corridor CSV column '{col}'")
    code = row["corridor_code"].strip()
    meta = meta_map.get(code)
    if meta is None:
        raise ValueError(f"Unknown corridor_code '{code}'")
    bucket_time = parse_iso_utc(row["bucket_time"])
    speed = float(row["avg_speed_kph"])
    volume = int(float(row["volume_veh_per_hr"]))
    truck_share = float(row["truck_share_pct"])
    congestion = corridor_congestion_index(speed, float(meta["free_flow_speed_kph"]),
                                           volume, int(meta["capacity_veh_per_hr"]))
    return (
        row["port_code"].strip(), code, bucket_time,
        round(speed, 1), volume, round(truck_share, 1),
        congestion, traffic_status(congestion), "EXTERNAL_CSV",
    )


def parse_hub_csv_row(row: dict[str, str]) -> tuple[Any, ...]:
    for col in HUB_CSV_REQUIRED:
        if col not in row or row[col] == "":
            raise ValueError(f"Missing required hub CSV column '{col}'")
    bucket_time = parse_iso_utc(row["bucket_time"])
    queue_min = float(row["queue_wait_min"])
    throughput = int(float(row["throughput_teu_per_hr"]))
    util_pct = float(row["utilization_pct"])
    congestion = hub_congestion_index(queue_min, util_pct)
    return (
        row["port_code"].strip(), row["hub_code"].strip(), bucket_time,
        round(queue_min, 1), throughput, round(util_pct, 1),
        congestion, traffic_status(congestion), "EXTERNAL_CSV",
    )


def copy_rows(cursor, temp_table: str, cols: Sequence[str], rows: Iterable[tuple[Any, ...]]) -> int:
    buf = io.StringIO()
    count = 0
    for row in rows:
        encoded = []
        for val in row:
            if isinstance(val, datetime):
                encoded.append(val.astimezone(timezone.utc).isoformat())
            else:
                encoded.append(str(val))
        buf.write("\t".join(encoded) + "\n")
        count += 1
    if count == 0:
        return 0
    buf.seek(0)
    cursor.copy_expert(
        f"COPY {temp_table} ({', '.join(cols)}) FROM STDIN WITH (FORMAT text, DELIMITER E'\\t')",
        buf,
    )
    return count


def recompute_daily(cursor, port_codes: Sequence[str], start_date: date, end_date: date) -> int:
    sql = """
        WITH corr_daily AS (
            SELECT
                m.port_code,
                (m.bucket_time AT TIME ZONE 'UTC')::date AS metric_date,
                AVG(m.congestion_index)::real AS avg_corridor_congestion,
                AVG(m.congestion_index) FILTER (WHERE c.mode = 'HIGHWAY')::real AS highway_congestion_index,
                AVG(m.volume_veh_per_hr * 100.0 / GREATEST(1, c.capacity_veh_per_hr))
                    FILTER (WHERE c.mode = 'RAIL')::real AS rail_utilization_pct,
                SUM(CASE WHEN c.mode = 'HIGHWAY' THEN m.volume_veh_per_hr * (m.truck_share_pct / 100.0)
                         ELSE m.volume_veh_per_hr * 18.0 END)::bigint AS total_freight_volume,
                SUM(CASE WHEN c.mode = 'RAIL' THEN m.volume_veh_per_hr * 18.0 ELSE 0 END)::double precision AS rail_eq,
                SUM(CASE WHEN c.mode = 'HIGHWAY' THEN m.volume_veh_per_hr * (m.truck_share_pct / 100.0)
                         ELSE m.volume_veh_per_hr * 18.0 END)::double precision AS total_eq
            FROM land_corridor_metrics m
            JOIN land_corridors c ON c.corridor_code = m.corridor_code
            WHERE m.port_code = ANY(%s)
              AND m.bucket_time >= %s::timestamptz
              AND m.bucket_time < (%s::date + 1)::timestamptz
            GROUP BY 1, 2
        ),
        corr_top AS (
            SELECT DISTINCT ON (port_code, metric_date)
                port_code, metric_date, corridor_code AS bottleneck_corridor_code
            FROM (
                SELECT port_code, (bucket_time AT TIME ZONE 'UTC')::date AS metric_date,
                       corridor_code, AVG(congestion_index) AS avg_ci
                FROM land_corridor_metrics
                WHERE port_code = ANY(%s)
                  AND bucket_time >= %s::timestamptz
                  AND bucket_time < (%s::date + 1)::timestamptz
                GROUP BY 1, 2, 3
            ) ranked
            ORDER BY port_code, metric_date, avg_ci DESC, corridor_code
        ),
        hub_daily AS (
            SELECT
                port_code,
                (bucket_time AT TIME ZONE 'UTC')::date AS metric_date,
                AVG(queue_wait_min)::real AS avg_gate_queue_min,
                MAX(queue_wait_min)::real AS peak_gate_queue_min
            FROM land_hub_metrics
            WHERE port_code = ANY(%s)
              AND bucket_time >= %s::timestamptz
              AND bucket_time < (%s::date + 1)::timestamptz
            GROUP BY 1, 2
        ),
        hub_top AS (
            SELECT DISTINCT ON (port_code, metric_date)
                port_code, metric_date, hub_code AS bottleneck_hub_code
            FROM (
                SELECT port_code, (bucket_time AT TIME ZONE 'UTC')::date AS metric_date,
                       hub_code, AVG(queue_wait_min) AS avg_q
                FROM land_hub_metrics
                WHERE port_code = ANY(%s)
                  AND bucket_time >= %s::timestamptz
                  AND bucket_time < (%s::date + 1)::timestamptz
                GROUP BY 1, 2, 3
            ) ranked
            ORDER BY port_code, metric_date, avg_q DESC, hub_code
        )
        INSERT INTO land_daily_metrics (
            port_code, metric_date, avg_corridor_congestion, highway_congestion_index,
            rail_utilization_pct, avg_gate_queue_min, peak_gate_queue_min,
            total_freight_volume, rail_mode_share_pct,
            bottleneck_corridor_code, bottleneck_hub_code, sea_land_lag_hours, computed_at
        )
        SELECT
            cd.port_code,
            cd.metric_date,
            ROUND(COALESCE(cd.avg_corridor_congestion, 0)::numeric, 1)::real,
            ROUND(COALESCE(cd.highway_congestion_index, 0)::numeric, 1)::real,
            ROUND(LEAST(100.0, COALESCE(cd.rail_utilization_pct, 0))::numeric, 1)::real,
            ROUND(COALESCE(hd.avg_gate_queue_min, 0)::numeric, 1)::real,
            ROUND(COALESCE(hd.peak_gate_queue_min, 0)::numeric, 1)::real,
            COALESCE(cd.total_freight_volume, 0)::integer,
            ROUND((CASE WHEN cd.total_eq > 0 THEN (cd.rail_eq / cd.total_eq) * 100.0 ELSE 0.0 END)::numeric, 1)::real,
            ct.bottleneck_corridor_code,
            ht.bottleneck_hub_code,
            CASE cd.port_code WHEN 'USLAX' THEN 5.0 WHEN 'USNYC' THEN 4.5 ELSE 4.0 END,
            NOW()
        FROM corr_daily cd
        LEFT JOIN hub_daily hd ON hd.port_code = cd.port_code AND hd.metric_date = cd.metric_date
        LEFT JOIN corr_top ct ON ct.port_code = cd.port_code AND ct.metric_date = cd.metric_date
        LEFT JOIN hub_top ht ON ht.port_code = cd.port_code AND ht.metric_date = cd.metric_date
        ON CONFLICT (port_code, metric_date) DO UPDATE SET
            avg_corridor_congestion = EXCLUDED.avg_corridor_congestion,
            highway_congestion_index = EXCLUDED.highway_congestion_index,
            rail_utilization_pct = EXCLUDED.rail_utilization_pct,
            avg_gate_queue_min = EXCLUDED.avg_gate_queue_min,
            peak_gate_queue_min = EXCLUDED.peak_gate_queue_min,
            total_freight_volume = EXCLUDED.total_freight_volume,
            rail_mode_share_pct = EXCLUDED.rail_mode_share_pct,
            bottleneck_corridor_code = EXCLUDED.bottleneck_corridor_code,
            bottleneck_hub_code = EXCLUDED.bottleneck_hub_code,
            sea_land_lag_hours = EXCLUDED.sea_land_lag_hours,
            computed_at = NOW()
    """
    start_ts = f"{start_date.isoformat()}T00:00:00+00:00"
    end_d = end_date.isoformat()
    params = (list(port_codes), start_ts, end_d) * 4
    cursor.execute(sql, params)
    return cursor.rowcount


def run_calibrated(dsn: str, start_date: date, end_date: date, bucket_seconds: int) -> None:
    if psycopg2 is None:
        raise RuntimeError("psycopg2 is required for database ingestion")
    with psycopg2.connect(dsn) as conn:
        with conn.cursor() as cur:
            cur.execute("SET TIME ZONE 'UTC'")
            cur.execute("SELECT port_code, timezone FROM ports ORDER BY port_code")
            ports = {row[0]: ZoneInfo(row[1]) for row in cur.fetchall()}

            cur.execute("""
                SELECT corridor_code, port_code, mode, free_flow_speed_kph, capacity_veh_per_hr
                FROM land_corridors ORDER BY port_code, corridor_code
            """)
            corridors_by_port: dict[str, list[dict[str, Any]]] = defaultdict(list)
            for row in cur.fetchall():
                corridors_by_port[row[1]].append({
                    "corridor_code": row[0], "port_code": row[1], "mode": row[2],
                    "free_flow_speed_kph": row[3], "capacity_veh_per_hr": row[4],
                })

            cur.execute("""
                SELECT hub_code, port_code, hub_type, mode, capacity_teu_per_hr
                FROM land_hubs ORDER BY port_code, hub_code
            """)
            hubs_by_port: dict[str, list[dict[str, Any]]] = defaultdict(list)
            for row in cur.fetchall():
                hubs_by_port[row[1]].append({
                    "hub_code": row[0], "port_code": row[1], "hub_type": row[2],
                    "mode": row[3], "capacity_teu_per_hr": row[4],
                })

            # Load real maritime daily congestion signals for lag coupling
            cur.execute("""
                SELECT port_code, metric_date, congestion_index, berthed_vessels
                FROM port_daily_metrics
                WHERE metric_date >= %s AND metric_date <= %s
                ORDER BY port_code, metric_date
            """, (start_date - timedelta(days=3), end_date))
            sea_daily: dict[tuple[str, date], float] = {}
            port_loads: dict[str, list[float]] = defaultdict(list)
            for pcode, mdate, ci, berthed in cur.fetchall():
                # Normalize congestion index + slight berth weight into ~[0.15, 1.25]
                load = clamp((float(ci) / 70.0) * 0.72 + (float(berthed) / 75.0) * 0.28, 0.15, 1.25)
                sea_daily[(pcode, mdate)] = load
                port_loads[pcode].append(load)

            cur.execute("""
                CREATE TEMP TABLE tmp_land_corridor_metrics (
                    port_code VARCHAR(16), corridor_code VARCHAR(64), bucket_time TIMESTAMPTZ,
                    avg_speed_kph REAL, volume_veh_per_hr INTEGER, truck_share_pct REAL,
                    congestion_index REAL, status VARCHAR(16), source_type VARCHAR(24)
                ) ON COMMIT DROP
            """)
            cur.execute("""
                CREATE TEMP TABLE tmp_land_hub_metrics (
                    port_code VARCHAR(16), hub_code VARCHAR(64), bucket_time TIMESTAMPTZ,
                    queue_wait_min REAL, throughput_teu_per_hr INTEGER, utilization_pct REAL,
                    congestion_index REAL, status VARCHAR(16), source_type VARCHAR(24)
                ) ON COMMIT DROP
            """)

            start_dt = datetime(start_date.year, start_date.month, start_date.day, tzinfo=timezone.utc)
            end_dt = datetime(end_date.year, end_date.month, end_date.day, tzinfo=timezone.utc) + timedelta(days=1)
            lag_hours_by_port = {"USLAX": 5.0, "USNYC": 4.5, "USHOU": 4.0}
            total_corr = 0
            total_hub = 0

            for pcode, tz in ports.items():
                port_avg = (sum(port_loads[pcode]) / len(port_loads[pcode])) if port_loads[pcode] else 0.62
                lag_td = timedelta(hours=lag_hours_by_port.get(pcode, 4.0))
                corr_rows: list[tuple[Any, ...]] = []
                hub_rows: list[tuple[Any, ...]] = []

                ts = start_dt
                step = 0
                while ts < end_dt:
                    # Maritime load ~4-5 hours earlier + 1-day-lagged port call spillover
                    ref_prev_day = (ts - timedelta(days=1)).date()
                    ref_lag_day = (ts - lag_td).date()
                    load_prev = sea_daily.get((pcode, ref_prev_day), port_avg)
                    load_lag = sea_daily.get((pcode, ref_lag_day), port_avg)
                    # Blend heavily toward previous-day maritime congestion so daily lag +1 correlates clearly
                    coupled_load = 0.72 * load_prev + 0.28 * load_lag
                    # Add gentle intra-day wave so consecutive 5-min frames evolve smoothly
                    for c in corridors_by_port[pcode]:
                        corr_rows.append(compute_corridor_sample(c, ts, tz, coupled_load, step))
                    for h in hubs_by_port[pcode]:
                        hub_rows.append(compute_hub_sample(h, ts, tz, coupled_load, step))
                    ts += timedelta(seconds=bucket_seconds)
                    step += 1

                total_corr += copy_rows(
                    cur, "tmp_land_corridor_metrics",
                    ("port_code", "corridor_code", "bucket_time", "avg_speed_kph",
                     "volume_veh_per_hr", "truck_share_pct", "congestion_index", "status", "source_type"),
                    corr_rows,
                )
                total_hub += copy_rows(
                    cur, "tmp_land_hub_metrics",
                    ("port_code", "hub_code", "bucket_time", "queue_wait_min",
                     "throughput_teu_per_hr", "utilization_pct", "congestion_index", "status", "source_type"),
                    hub_rows,
                )
                print(f"{pcode}: staged corridors={len(corr_rows):,}, hubs={len(hub_rows):,}", flush=True)

            cur.execute("""
                INSERT INTO land_corridor_metrics
                SELECT * FROM tmp_land_corridor_metrics
                ON CONFLICT (port_code, corridor_code, bucket_time) DO UPDATE SET
                    avg_speed_kph = EXCLUDED.avg_speed_kph,
                    volume_veh_per_hr = EXCLUDED.volume_veh_per_hr,
                    truck_share_pct = EXCLUDED.truck_share_pct,
                    congestion_index = EXCLUDED.congestion_index,
                    status = EXCLUDED.status,
                    source_type = EXCLUDED.source_type
            """)
            cur.execute("""
                INSERT INTO land_hub_metrics
                SELECT * FROM tmp_land_hub_metrics
                ON CONFLICT (port_code, hub_code, bucket_time) DO UPDATE SET
                    queue_wait_min = EXCLUDED.queue_wait_min,
                    throughput_teu_per_hr = EXCLUDED.throughput_teu_per_hr,
                    utilization_pct = EXCLUDED.utilization_pct,
                    congestion_index = EXCLUDED.congestion_index,
                    status = EXCLUDED.status,
                    source_type = EXCLUDED.source_type
            """)
            daily_count = recompute_daily(cur, list(ports.keys()), start_date, end_date)
            conn.commit()
            print(
                f"Committed calibrated land metrics: corridor_rows={total_corr:,}, "
                f"hub_rows={total_hub:,}, daily_rows={daily_count:,}",
                flush=True,
            )


def run_csv(dsn: str, corridor_csv: Path | None, hub_csv: Path | None) -> None:
    if psycopg2 is None:
        raise RuntimeError("psycopg2 is required for CSV ingestion")
    if corridor_csv is None and hub_csv is None:
        raise ValueError("Provide at least one of --corridor-csv or --hub-csv")

    affected_ports: set[str] = set()
    dates: list[date] = []
    with psycopg2.connect(dsn) as conn:
        with conn.cursor() as cur:
            cur.execute("SET TIME ZONE 'UTC'")
            cur.execute("SELECT corridor_code, free_flow_speed_kph, capacity_veh_per_hr FROM land_corridors")
            meta_map = {
                row[0]: {"free_flow_speed_kph": row[1], "capacity_veh_per_hr": row[2]}
                for row in cur.fetchall()
            }
            if corridor_csv is not None:
                cur.execute("""
                    CREATE TEMP TABLE tmp_ext_corr (
                        port_code VARCHAR(16), corridor_code VARCHAR(64), bucket_time TIMESTAMPTZ,
                        avg_speed_kph REAL, volume_veh_per_hr INTEGER, truck_share_pct REAL,
                        congestion_index REAL, status VARCHAR(16), source_type VARCHAR(24)
                    ) ON COMMIT DROP
                """)
                with corridor_csv.open("r", encoding="utf-8") as fh:
                    rows = [parse_corridor_csv_row(r, meta_map) for r in csv.DictReader(fh)]
                for r in rows:
                    affected_ports.add(r[0])
                    dates.append(r[2].date())
                copy_rows(cur, "tmp_ext_corr",
                          ("port_code", "corridor_code", "bucket_time", "avg_speed_kph",
                           "volume_veh_per_hr", "truck_share_pct", "congestion_index", "status", "source_type"),
                          rows)
                cur.execute("""
                    INSERT INTO land_corridor_metrics SELECT * FROM tmp_ext_corr
                    ON CONFLICT (port_code, corridor_code, bucket_time) DO UPDATE SET
                        avg_speed_kph = EXCLUDED.avg_speed_kph,
                        volume_veh_per_hr = EXCLUDED.volume_veh_per_hr,
                        truck_share_pct = EXCLUDED.truck_share_pct,
                        congestion_index = EXCLUDED.congestion_index,
                        status = EXCLUDED.status,
                        source_type = EXCLUDED.source_type
                """)
                print(f"Imported {len(rows):,} external corridor rows", flush=True)

            if hub_csv is not None:
                cur.execute("""
                    CREATE TEMP TABLE tmp_ext_hub (
                        port_code VARCHAR(16), hub_code VARCHAR(64), bucket_time TIMESTAMPTZ,
                        queue_wait_min REAL, throughput_teu_per_hr INTEGER, utilization_pct REAL,
                        congestion_index REAL, status VARCHAR(16), source_type VARCHAR(24)
                    ) ON COMMIT DROP
                """)
                with hub_csv.open("r", encoding="utf-8") as fh:
                    rows = [parse_hub_csv_row(r) for r in csv.DictReader(fh)]
                for r in rows:
                    affected_ports.add(r[0])
                    dates.append(r[2].date())
                copy_rows(cur, "tmp_ext_hub",
                          ("port_code", "hub_code", "bucket_time", "queue_wait_min",
                           "throughput_teu_per_hr", "utilization_pct", "congestion_index", "status", "source_type"),
                          rows)
                cur.execute("""
                    INSERT INTO land_hub_metrics SELECT * FROM tmp_ext_hub
                    ON CONFLICT (port_code, hub_code, bucket_time) DO UPDATE SET
                        queue_wait_min = EXCLUDED.queue_wait_min,
                        throughput_teu_per_hr = EXCLUDED.throughput_teu_per_hr,
                        utilization_pct = EXCLUDED.utilization_pct,
                        congestion_index = EXCLUDED.congestion_index,
                        status = EXCLUDED.status,
                        source_type = EXCLUDED.source_type
                """)
                print(f"Imported {len(rows):,} external hub rows", flush=True)

            if affected_ports and dates:
                daily_count = recompute_daily(cur, sorted(affected_ports), min(dates), max(dates))
                print(f"Recomputed {daily_count:,} land_daily_metrics rows", flush=True)
            conn.commit()


def parse_args(argv: Sequence[str] | None = None) -> argparse.Namespace:
    username = os.environ.get("USER") or getpass.getuser()
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--db-dsn", default=os.environ.get("DB_DSN") or
                        f"host=localhost port=5432 dbname=atlas_transit user={username}")
    parser.add_argument("--mode", choices=("calibrated", "csv"), default="calibrated")
    parser.add_argument("--start-date", type=date.fromisoformat, default=date(2024, 6, 1))
    parser.add_argument("--end-date", type=date.fromisoformat, default=date(2024, 8, 31))
    parser.add_argument("--bucket-seconds", type=int, default=300)
    parser.add_argument("--corridor-csv", type=Path)
    parser.add_argument("--hub-csv", type=Path)
    args = parser.parse_args(argv)
    if args.end_date < args.start_date:
        parser.error("--end-date must be >= --start-date")
    if args.bucket_seconds not in (60, 300, 600, 900):
        parser.error("--bucket-seconds must be 60, 300, 600, or 900")
    return args


def main(argv: Sequence[str] | None = None) -> int:
    args = parse_args(argv)
    if args.mode == "calibrated":
        run_calibrated(args.db_dsn, args.start_date, args.end_date, args.bucket_seconds)
    else:
        run_csv(args.db_dsn, args.corridor_csv, args.hub_csv)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
