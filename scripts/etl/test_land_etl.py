#!/usr/bin/env python3
"""Unit tests for land network fallback builder and land traffic ETL helpers."""

from __future__ import annotations

import sys
import unittest
from datetime import datetime, timezone
from pathlib import Path
from zoneinfo import ZoneInfo

sys.path.insert(0, str(Path(__file__).resolve().parent))

import fetch_osm_land_network as net_mod  # noqa: E402
import ingest_land_traffic as etl_mod  # noqa: E402


class LandEtlTests(unittest.TestCase):
    def test_congestion_formulas_and_status_thresholds(self) -> None:
        self.assertEqual(etl_mod.corridor_congestion_index(96.0, 96.0, 0, 9000), 0.0)
        self.assertEqual(etl_mod.traffic_status(29.9), "FREE")
        self.assertEqual(etl_mod.traffic_status(30.0), "MODERATE")
        self.assertEqual(etl_mod.traffic_status(55.0), "CONGESTED")
        self.assertEqual(etl_mod.traffic_status(75.0), "SEVERE")
        severe = etl_mod.corridor_congestion_index(25.0, 96.0, 10500, 9000)
        self.assertGreaterEqual(severe, 75.0)
        self.assertEqual(etl_mod.traffic_status(severe), "SEVERE")
        hub_ci = etl_mod.hub_congestion_index(60.0, 88.0)
        self.assertGreater(hub_ci, 70.0)
        self.assertLessEqual(hub_ci, 100.0)

    def test_calibrated_generation_is_deterministic_and_sea_coupled(self) -> None:
        corr = {
            "corridor_code": "USLAX_HWY_I710",
            "port_code": "USLAX",
            "mode": "HIGHWAY",
            "free_flow_speed_kph": 96.0,
            "capacity_veh_per_hr": 9200,
        }
        ts = datetime(2024, 7, 1, 16, 0, tzinfo=timezone.utc)  # 09:00 PDT
        tz = ZoneInfo("America/Los_Angeles")
        low = etl_mod.compute_corridor_sample(corr, ts, tz, 0.25, 192)
        low_repeat = etl_mod.compute_corridor_sample(corr, ts, tz, 0.25, 192)
        high = etl_mod.compute_corridor_sample(corr, ts, tz, 1.10, 192)
        self.assertEqual(low, low_repeat)
        self.assertGreater(high[6], low[6])  # congestion_index increases with sea load
        self.assertLess(high[3], low[3])  # avg_speed_kph drops with sea load

        hub = {
            "hub_code": "USLAX_GATE_PIER400",
            "port_code": "USLAX",
            "hub_type": "PORT_GATE",
            "mode": "ROAD",
            "capacity_teu_per_hr": 460,
        }
        hub_low = etl_mod.compute_hub_sample(hub, ts, tz, 0.25, 192)
        hub_high = etl_mod.compute_hub_sample(hub, ts, tz, 1.10, 192)
        self.assertGreater(hub_high[3], hub_low[3])  # queue_wait_min increases

    def test_csv_row_parsers_compute_indices(self) -> None:
        meta = {"USLAX_HWY_I710": {"free_flow_speed_kph": 96.0, "capacity_veh_per_hr": 9200}}
        corr_row = etl_mod.parse_corridor_csv_row({
            "port_code": "USLAX",
            "corridor_code": "USLAX_HWY_I710",
            "bucket_time": "2024-07-01T12:00:00Z",
            "avg_speed_kph": "48.0",
            "volume_veh_per_hr": "7360",
            "truck_share_pct": "28.5",
        }, meta)
        self.assertEqual(corr_row[8], "EXTERNAL_CSV")
        self.assertIn(corr_row[7], ("MODERATE", "CONGESTED", "SEVERE"))

        hub_row = etl_mod.parse_hub_csv_row({
            "port_code": "USLAX",
            "hub_code": "USLAX_GATE_PIER400",
            "bucket_time": "2024-07-01T12:00:00Z",
            "queue_wait_min": "42.0",
            "throughput_teu_per_hr": "390",
            "utilization_pct": "84.0",
        })
        self.assertEqual(hub_row[8], "EXTERNAL_CSV")
        self.assertEqual(hub_row[3], 42.0)

    def test_offline_network_contains_all_ports_corridors_and_hubs(self) -> None:
        geojson = net_mod.build_network(offline=True)
        corridors = [f for f in geojson["features"] if f["properties"]["entityType"] == "CORRIDOR"]
        hubs = [f for f in geojson["features"] if f["properties"]["entityType"] == "HUB"]
        self.assertEqual(len(corridors), 18)
        self.assertEqual(len(hubs), 12)
        for port in ("USLAX", "USNYC", "USHOU"):
            pc = [c for c in corridors if c["properties"]["portCode"] == port]
            ph = [h for h in hubs if h["properties"]["portCode"] == port]
            self.assertEqual(len(pc), 6)
            self.assertEqual(sum(1 for c in pc if c["properties"]["mode"] == "HIGHWAY"), 4)
            self.assertEqual(sum(1 for c in pc if c["properties"]["mode"] == "RAIL"), 2)
            self.assertEqual(len(ph), 4)
        for c in corridors:
            self.assertEqual(c["geometry"]["type"], "MultiLineString")
            self.assertGreater(c["properties"]["lengthKm"], 1.0)
            for line in c["geometry"]["coordinates"]:
                self.assertGreaterEqual(len(line), 2)


if __name__ == "__main__":
    unittest.main()
