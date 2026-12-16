import csv
import io
from types import SimpleNamespace
import unittest
from unittest.mock import patch

import pandas as pd
from integrations import bquant_export as adapter


def fake(payload):
    class Data:
        def __getattr__(self, field):
            return lambda *, dates: (field, dates)

    def execute(request):
        universe, fields = request
        assert universe == ["AAPL US Equity"]
        assert fields["C"] == ("px_last", ("2025-01-02", "2025-01-04"))
        return [SimpleNamespace(df=lambda a=a, rows=rows: pd.DataFrame({
            "DATE": [r[0] for r in rows], a: [r[1] for r in rows],
        }, index=pd.Index(["AAPL US Equity"] * len(rows), name="ID")))
                for a, rows in payload.items()]

    return SimpleNamespace(
        Request=lambda universe, fields: (universe, fields),
        Service=lambda: SimpleNamespace(func=SimpleNamespace(range=lambda a, b: (a, b)),
                                         data=Data(), execute=execute),
    )


class BQuantExportTests(unittest.TestCase):
    def setUp(self):
        self.payload = {
            "C": [("2025-01-03", 12), ("2025-01-02", 10), ("2025-01-04", None)],
            "O": [("2025-01-02", 9), ("2025-01-03", 11)],
            "L": [("2025-01-03", 10), ("2025-01-02", 8)],
            "H": [("2025-01-02", 11), ("2025-01-03", 13)],
        }

    def fetch(self):
        return adapter.daily_ohlc("AAPL US Equity", "2025-01-02", "2025-01-04",
                                  bql_module=fake(self.payload))

    def test_joins_by_date_and_writes_native_schema(self):
        stream = io.StringIO()
        adapter.write_csv(self.fetch(), stream)
        self.assertEqual(list(csv.reader(io.StringIO(stream.getvalue()))), [
            ["date", "O", "H", "L", "C"],
            ["2025-01-02", "9.0", "11.0", "8.0", "10.0"],
            ["2025-01-03", "11.0", "13.0", "10.0", "12.0"],
        ])

    def test_missing_bar_fails(self):
        self.payload["L"].pop()
        with self.assertRaisesRegex(adapter.BQuantError, "invalid OHLC bar"):
            self.fetch()

    def test_duplicate_date_fails(self):
        self.payload["L"].append(("2025-01-03", 10))
        with self.assertRaisesRegex(adapter.BQuantError, "duplicate"):
            self.fetch()

    def test_inconsistent_bar_fails(self):
        self.payload["H"][0] = ("2025-01-02", 7)
        with self.assertRaisesRegex(adapter.BQuantError, "invalid OHLC bar"):
            self.fetch()

    def test_requires_export_opt_in_before_fetching(self):
        with patch.object(adapter, "daily_ohlc") as fetch, patch("sys.stderr", io.StringIO()):
            with self.assertRaises(SystemExit):
                adapter.main(["--symbol", "ABC US Equity", "--start", "2025-01-02",
                              "--end", "2025-01-04", "--output", "never.csv"])
            fetch.assert_not_called()


if __name__ == "__main__":
    unittest.main()

