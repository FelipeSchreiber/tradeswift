# %%
"""Ingestão do histórico da Binance no catálogo CKAN do data lake.

Executável: baixa candles OHLCV da Binance Spot e os materializa como dataset
padronizado CKAN em ``data_lake/ckan/binance/...`` (datapackage.json + CSV +
registro no catalog.json).

Exemplos:
    python ingest_binance_history.py                       # BTCUSDT 1d, 1000 candles
    python ingest_binance_history.py --symbol ETHUSDT --interval 1h --limit 500
    python ingest_binance_history.py --symbol BTCUSDT --interval 1d \
        --start 2020-01-01 --end 2024-01-01
"""
import argparse
import sys
from pathlib import Path

# raiz do repo no sys.path para resolver os pacotes config/ e data/
sys.path.insert(0, str(Path(__file__).resolve().parents[4]))

from data.collectors.market.binance_ckan import ingest_binance_history


def main() -> None:
    p = argparse.ArgumentParser(description="Ingere histórico Binance no CKAN.")
    p.add_argument("--symbol", default="BTCUSDT")
    p.add_argument("--interval", default="1d")
    p.add_argument("--start", default=None, help="ISO YYYY-MM-DD (opcional)")
    p.add_argument("--end", default=None, help="ISO YYYY-MM-DD (opcional)")
    p.add_argument("--limit", type=int, default=1000,
                   help="nº de candles (ignorado se --start for dado)")
    args = p.parse_args()

    limit = None if args.start else args.limit
    df, dp_path = ingest_binance_history(
        symbol=args.symbol, interval=args.interval,
        start=args.start, end=args.end, limit=limit,
    )
    print(f"OK: {len(df)} candles de {args.symbol} {args.interval}")
    print(f"Período: {df['open_time'].min()} -> {df['open_time'].max()}")
    print(f"datapackage: {dp_path}")


# %%
if __name__ == "__main__":
    main()
