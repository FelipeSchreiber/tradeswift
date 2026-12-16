"""Run inside an entitled Bloomberg BQuant Python session."""
from __future__ import annotations

import argparse
import csv
from datetime import date
import math
import os
from pathlib import Path
import sys

ALIASES = {"O": "px_open", "H": "px_high", "L": "px_low", "C": "px_last"}


class BQuantError(RuntimeError):
    pass


def daily_ohlc(symbol, start, end, *, bql_module=None, service=None):
    """Return sorted, validated (date, open, high, low, close) records."""
    if not isinstance(symbol, str) or not symbol.strip() or any(ord(c) < 32 for c in symbol):
        raise ValueError("provide one Bloomberg security, e.g. 'AAPL US Equity'")
    # Require explicit ISO calendar dates, rather than relative dates or datetimes.
    start_date, end_date = date.fromisoformat(start), date.fromisoformat(end)
    if start != start_date.isoformat() or end != end_date.isoformat() or start_date > end_date:
        raise ValueError("dates must be ordered YYYY-MM-DD values")
    try:
        if bql_module is None:
            import bql as bql_module
        import pandas as pd
        bq = service if service is not None else bql_module.Service()
        days = bq.func.range(start, end)
        fields = {alias: getattr(bq.data, field)(dates=days) for alias, field in ALIASES.items()}
        response = list(bq.execute(bql_module.Request([symbol.strip()], fields)))
    except Exception as exc:
        raise BQuantError("BQL request failed; verify BQuant session, field availability and entitlements") from exc

    # DATE is not the dataframe index in BQL; each response has its own row order.
    data, ids = {}, set()
    for item in response:
        frame = item.df()
        aliases = set(frame.columns) & ALIASES.keys()
        if not frame.columns.is_unique or len(aliases) != 1 or "DATE" not in frame.columns:
            raise BQuantError("BQL response did not contain one expected OHLC alias and DATE")
        alias = aliases.pop()
        if alias in data:
            raise BQuantError("BQL returned a duplicate OHLC field")
        if "ID" in frame.columns:
            ids.update(str(value) for value in frame["ID"].dropna().unique())
        elif "ID" in frame.index.names:
            ids.update(str(value) for value in frame.index.get_level_values("ID").dropna().unique())
        values = data[alias] = {}
        for raw_date, raw_value in frame[["DATE", alias]].itertuples(index=False, name=None):
            timestamp = pd.Timestamp(raw_date)
            if pd.isna(timestamp):
                if pd.isna(raw_value):
                    continue
                raise BQuantError("BQL returned a price without a session date")
            day = timestamp.date()
            if day in values or not start_date <= day <= end_date:
                raise BQuantError("BQL returned a duplicate or out-of-range session date")
            values[day] = None if pd.isna(raw_value) else float(raw_value)
    if len(ids) > 1 or data.keys() != ALIASES.keys():
        raise BQuantError("BQL returned multiple securities or missing OHLC fields")

    result = []
    for day in sorted(set().union(*(v.keys() for v in data.values()))):
        o, h, low, c = (data[a].get(day) for a in ALIASES)
        prices = (o, h, low, c)
        if all(value is None for value in prices):
            continue  # A holiday with no data is not fabricated.
        if (any(value is None or not math.isfinite(value) or value <= 0 for value in prices)
                or low > min(o, c) or h < max(o, c)):
            raise BQuantError(f"missing or invalid OHLC bar on {day}")
        result.append((day.isoformat(), *prices))
    if not result:
        raise BQuantError("no complete OHLC observations in requested dates")
    return result


def write_csv(rows, stream):
    writer = csv.writer(stream, lineterminator="\n")
    writer.writerow(("date", *ALIASES))
    writer.writerows(rows)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--symbol", required=True)
    parser.add_argument("--start", required=True)
    parser.add_argument("--end", required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--allow-licensed-export", action="store_true",
                        help="confirm your data agreement allows this export and its destination")
    args = parser.parse_args(argv)
    if not args.allow_licensed_export:
        parser.error("confirm authorized export with --allow-licensed-export")
    if args.output.exists():
        parser.error("output already exists; choose a new path")
    try:
        rows = daily_ohlc(args.symbol, args.start, args.end)
        fd = os.open(args.output, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
        with os.fdopen(fd, "w", encoding="utf-8", newline="") as stream:
            write_csv(rows, stream)
    except (ValueError, TypeError, OSError, BQuantError) as exc:
        print(f"BQuant export: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

