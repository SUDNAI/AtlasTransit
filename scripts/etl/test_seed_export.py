"""No service connections. Check read-only export and preservation of existing files."""
from contextlib import redirect_stderr, redirect_stdout
from datetime import datetime, timedelta, timezone
from io import StringIO
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from scripts.etl import export_seed_sql as seed


class SeedTests(unittest.TestCase):
    def test_daily_bounds(self):
        with redirect_stderr(StringIO()):
            for options in (["--daily-start", "2024-06-01"],
                            ["--daily-start", "2024-08-01", "--daily-end", "2024-07-01"]):
                with self.assertRaises(SystemExit):
                    seed.parse_args(options)

    @patch.object(seed.psycopg2, "connect")
    def test_existing_file_is_untouched(self, connect):
        with TemporaryDirectory() as folder:
            output = Path(folder) / "sample.sql.gz"
            output.write_bytes(b"original")
            with self.assertRaises(FileExistsError):
                seed.export_seed("", output, 1, 1, 12)
            self.assertEqual(output.read_bytes(), b"original")
            connect.assert_not_called()

    @patch.object(seed.psycopg2, "connect")
    @patch.object(seed, "collect_sample")
    def test_incomplete_series_has_no_output(self, sample, connect):
        start = datetime(2024, 7, 1, tzinfo=timezone.utc)
        sample.return_value = ([], start, start + timedelta(hours=12), 0)
        conn = connect.return_value.__enter__.return_value
        conn.cursor.return_value.__enter__.return_value.rowcount = 0
        with TemporaryDirectory() as folder, redirect_stdout(StringIO()):
            with self.assertRaisesRegex(ValueError, "incomplete port_daily_metrics"):
                seed.export_seed("", Path(folder) / "new.gz", 1, 1, 12,
                                 daily_start=start.date(), daily_end=start.date())
            conn.set_session.assert_called_once_with(readonly=True, isolation_level="REPEATABLE READ")
            self.assertEqual(list(Path(folder).iterdir()), [])

    @patch.object(seed.psycopg2, "connect")
    @patch.object(seed, "collect_sample")
    def test_92_day_bounds_for_each_port_and_both_tables(self, sample, connect):
        start = datetime(2024, 7, 1, tzinfo=timezone.utc)
        first = start.date().replace(month=6)
        last = start.date().replace(month=8, day=31)
        sample.return_value = ([], start, start + timedelta(hours=12), 0)
        cursor = connect.return_value.__enter__.return_value.cursor.return_value.__enter__.return_value
        cursor.rowcount = 92
        with TemporaryDirectory() as folder, redirect_stdout(StringIO()):
            output = Path(folder) / "daily.gz"
            seed.export_seed("", output, 1, 1, 12, daily_start=first, daily_end=last)
            self.assertTrue(output.is_file())
            for table in ("port_daily_metrics", "land_daily_metrics"):
                params = [call.args[1] for call in cursor.execute.call_args_list
                          if f"FROM {table}" in call.args[0]]
                self.assertEqual(params, [(code, first, last) for code in seed.PORT_CODES])
