"""Parser tests for the two NOAA 2024 AIS archive formats."""

import csv
import tempfile
import unittest
import zipfile
from datetime import date, datetime, timezone
from pathlib import Path

import zstandard

from scripts.etl.ingest_noaa_ais import (
    INSERT_POSITIONS_SQL,
    build_column_index,
    open_csv_source,
    parse_ais_row,
    port_for_point,
    source_for_date,
    vessel_category,
)


H1_HEADER = (
    "mmsi,base_date_time,longitude,latitude,sog,cog,heading,vessel_name,"
    "imo,call_sign,vessel_type,status,length,width,draft,cargo,transceiver\n"
)
H1_ROW = (
    " 367542320 ,2024-06-30 00:00:01,-118.21,33.73,5.4,226.8,226,"
    " sea falcon ,IMO1234567, wdG5004 ,31,0,27,10,3.1,31,A\n"
)
H2_HEADER = (
    "MMSI,BaseDateTime,LAT,LON,SOG,COG,Heading,VesselName,IMO,CallSign,"
    "VesselType,Status,Length,Width,Draft,Cargo,TransceiverClass\n"
)
H2_ROW = (
    "209951000,2024-07-01T00:00:01,40.62,-74.08,75,360,511.0,"
    " sea falcon ,, ab12 ,80,,231,49,14.0,80,B\n"
)


class EtlParserTests(unittest.TestCase):
    def test_h1_zst_stream_and_row_normalization(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "ais-2024-06-30.csv.zst"
            path.write_bytes(zstandard.ZstdCompressor().compress((H1_HEADER + H1_ROW).encode()))
            with open_csv_source(path, "CSV_ZST") as stream:
                reader = csv.reader(stream)
                index = build_column_index(next(reader), "CSV_ZST")
                point = parse_ais_row(next(reader), index, ("USLAX",), 2, date(2024, 6, 30))
            self.assertIsNotNone(point)
            self.assertEqual(point.port_code, "USLAX")
            self.assertEqual(point.mmsi, 367542320)
            self.assertEqual(point.base_date_time, datetime(2024, 6, 30, 0, 0, 1, tzinfo=timezone.utc))
            self.assertEqual(point.bucket_minute, datetime(2024, 6, 30, tzinfo=timezone.utc))
            self.assertEqual(point.vessel_name, "SEA FALCON")
            self.assertEqual(point.call_sign, "WDG5004")
            self.assertEqual(point.vessel_category, "TUG_SERVICE")
            self.assertEqual(point.heading, 226)

    def test_h2_zip_stream_and_invalid_telemetry_cleaning(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "AIS_2024_07_01.zip"
            with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_DEFLATED) as archive:
                archive.writestr("AIS_2024_07_01.csv", H2_HEADER + H2_ROW)
            with open_csv_source(path, "LEGACY_ZIP") as stream:
                reader = csv.reader(stream)
                index = build_column_index(next(reader), "LEGACY_ZIP")
                point = parse_ais_row(next(reader), index, ("USNYC",), 2, date(2024, 7, 1))
            self.assertIsNotNone(point)
            self.assertEqual(point.port_code, "USNYC")
            self.assertEqual(point.vessel_category, "TANKER")
            self.assertIsNone(point.sog)
            self.assertIsNone(point.cog)
            self.assertIsNone(point.heading)
            self.assertEqual(point.nav_status, 15)
            self.assertEqual(point.vessel_name, "SEA FALCON")
            self.assertEqual(sorted(child.name for child in Path(directory).iterdir()), [path.name])

    def test_bbox_membership_is_inclusive_and_rejects_nonfinite_coordinates(self):
        self.assertEqual(port_for_point(-118.35, 33.62, ("USLAX",)), "USLAX")
        self.assertEqual(port_for_point(-95.32, 29.24, ("USHOU",)), "USHOU")
        self.assertIsNone(port_for_point(-118.350001, 33.62, ("USLAX",)))
        self.assertIsNone(port_for_point(float("nan"), 33.73, ("USLAX",)))
        self.assertIsNone(port_for_point(-118.21, 91, ("USLAX",)))

    def test_vessel_category_codes(self):
        expected = {
            70: "CARGO", 79: "CARGO", 80: "TANKER", 89: "TANKER",
            60: "PASSENGER", 69: "PASSENGER", 31: "TUG_SERVICE",
            32: "TUG_SERVICE", 50: "TUG_SERVICE", 59: "TUG_SERVICE",
            30: "FISHING", 36: "PLEASURE", 37: "PLEASURE",
            90: "OTHER", None: "OTHER",
        }
        for code, category in expected.items():
            with self.subTest(code=code):
                self.assertEqual(vessel_category(code), category)

    def test_invalid_mmsi_or_wrong_daily_date_is_discarded(self):
        header = next(csv.reader([H1_HEADER]))
        index = build_column_index(header, "CSV_ZST")
        row = next(csv.reader([H1_ROW]))
        row[index["mmsi"]] = "12345678"
        self.assertIsNone(parse_ais_row(row, index, ("USLAX",), 2))
        row[index["mmsi"]] = "367542320"
        self.assertIsNone(parse_ais_row(row, index, ("USLAX",), 2, date(2024, 7, 1)))

    def test_utc_conversion_and_optional_measurements(self):
        header = next(csv.reader([H1_HEADER]))
        index = build_column_index(header, "CSV_ZST")
        row = next(csv.reader([H1_ROW]))
        row[index["base_date_time"]] = "2024-06-29T17:01:05-07:00"
        row[index["sog"]] = "-1"
        row[index["heading"]] = "511"
        row[index["length"]] = "0"
        point = parse_ais_row(row, index, ("USLAX",), 2, date(2024, 6, 30))
        self.assertEqual(point.base_date_time, datetime(2024, 6, 30, 0, 1, 5, tzinfo=timezone.utc))
        self.assertEqual(point.bucket_minute, datetime(2024, 6, 30, 0, 1, tzinfo=timezone.utc))
        self.assertIsNone(point.sog)
        self.assertIsNone(point.heading)
        self.assertIsNone(point.length)

    def test_source_selection_and_sql_minute_deduplication(self):
        root = Path("/tmp/noaa")
        self.assertEqual(source_for_date(root, date(2024, 6, 30)),
                         (root / "csv2024" / "ais-2024-06-30.csv.zst", "CSV_ZST"))
        self.assertEqual(source_for_date(root, date(2024, 7, 1)),
                         (root / "legacy-2024" / "AIS_2024_07_01.zip", "LEGACY_ZIP"))
        self.assertIn("DISTINCT ON (port_code, mmsi, bucket_minute)", INSERT_POSITIONS_SQL)
        self.assertIn("ORDER BY port_code, mmsi, bucket_minute, base_date_time ASC", INSERT_POSITIONS_SQL)
        self.assertIn("ON CONFLICT DO NOTHING", INSERT_POSITIONS_SQL)


if __name__ == "__main__":
    unittest.main()
