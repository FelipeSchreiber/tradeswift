import json
import tempfile
import unittest
from pathlib import Path

import numpy as np
import pandas as pd

from lib.strategy_and_portfolio_obj import Portfolio, Strategy
from strategy_pickle_to_json import convert_pickle


class StrategyPickleToJsonTest(unittest.TestCase):
    def test_converts_legacy_strategy_into_portable_json(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            strategy = Strategy(
                name="demo",
                asset="IBOV",
                indicator="trend",
                portfolio=Portfolio(
                    name="demo_portfolio",
                    data=pd.DataFrame({"date": pd.to_datetime(["2025-01-02", "2025-01-03"]), "returns": [0.1, np.nan]}),
                    metadata={"source": "fixture"},
                ),
                params={"window": np.int64(5)},
                signals_df=pd.DataFrame({"date": pd.to_datetime(["2025-01-02"]), "signal": [1]}),
            )
            pickle_path, json_path = root / "old.pkl", root / "new.json"
            strategy.to_pickle(str(pickle_path))
            convert_pickle(pickle_path, json_path)
            result = json.loads(json_path.read_text(encoding="utf-8"))
            self.assertEqual(result["portfolio"]["data"][0]["date"], "2025-01-02T00:00:00")
            self.assertIsNone(result["portfolio"]["data"][1]["returns"])
            self.assertEqual(result["params"]["window"], 5)
            self.assertEqual(result["signals"][0]["signal"], 1)


if __name__ == "__main__":
    unittest.main()
