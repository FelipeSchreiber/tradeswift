"""Convert trusted legacy Strategy pickle files to TradeSwift's portable JSON schema.

Pickle can execute code while loading. Only run this converter on files you trust.
The output JSON is readable by the Java and C++ Strategy loaders.
"""
from __future__ import annotations

import argparse
import json
import math
import pickle
from datetime import date, datetime
from pathlib import Path
from typing import Any

import numpy as np
import pandas as pd

from lib.strategy_and_portfolio_obj import Strategy


def _json_value(value: Any) -> Any:
    if value is None or value is pd.NA or value is pd.NaT:
        return None
    if isinstance(value, (pd.Timestamp, datetime, date)):
        return value.isoformat()
    if isinstance(value, np.generic):
        value = value.item()
    if isinstance(value, float):
        return value if math.isfinite(value) else None
    if isinstance(value, dict):
        return {str(key): _json_value(item) for key, item in value.items()}
    if isinstance(value, (list, tuple)):
        return [_json_value(item) for item in value]
    if isinstance(value, (str, int, bool)):
        return value
    raise TypeError(f"Value of type {type(value).__name__} is not JSON-compatible")


def strategy_to_json(strategy: Strategy) -> dict[str, Any]:
    if not isinstance(strategy, Strategy):
        raise TypeError("Pickle does not contain a lib.strategy_and_portfolio_obj.Strategy")
    portfolio = strategy.portfolio
    required = {"date", "returns"}
    if not required.issubset(portfolio.data.columns):
        raise ValueError("Portfolio.data must contain date and returns columns")
    data = [_json_value(row) for row in portfolio.data.to_dict(orient="records")]
    signals = None
    if strategy.signals_df is not None:
        signals = [_json_value(row) for row in strategy.signals_df.to_dict(orient="records")]
    return {
        "name": strategy.name,
        "asset": strategy.asset,
        "indicator": strategy.indicator,
        "portfolio": {
            "name": portfolio.name,
            "data": data,
            "metadata": _json_value(portfolio.metadata),
        },
        "params": _json_value(strategy.params),
        "signals": signals,
    }


def convert_pickle(input_path: Path, output_path: Path) -> Path:
    with input_path.open("rb") as source:
        legacy = pickle.load(source)
    payload = strategy_to_json(legacy)
    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_text(json.dumps(payload, ensure_ascii=False, indent=2, allow_nan=False) + "\n", encoding="utf-8")
    return output_path


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input_pickle", type=Path)
    parser.add_argument("output_json", type=Path)
    args = parser.parse_args()
    print(convert_pickle(args.input_pickle, args.output_json))


if __name__ == "__main__":
    main()
