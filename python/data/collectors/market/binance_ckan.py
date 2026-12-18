"""Adaptador: histórico da Binance → dataset padronizado CKAN.

Liga o coletor :func:`data.collectors.market.binance.fetch_klines` ao pipe de
ingestão :class:`data.ckan.CKANPipe`, mapeando o OHLCV para um dataset CKAN com
metadados ricos (organização ``binance``, schema tabular, fonte, licença).
"""
from __future__ import annotations

from pathlib import Path

import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[3]))

import pandas as pd

from data.ckan import CKANPipe, Dataset, Resource, fields_from_dataframe

from .binance import fetch_klines

# Descrições por coluna, anexadas ao Table Schema do recurso.
_FIELD_DOCS = {
    "symbol": "Par negociado (ex.: BTCUSDT).",
    "interval": "Intervalo do candle (ex.: 1d, 1h).",
    "open_time": "Início do candle (UTC).",
    "open": "Preço de abertura.",
    "high": "Máxima do período.",
    "low": "Mínima do período.",
    "close": "Preço de fechamento.",
    "volume": "Volume na moeda base.",
    "close_time": "Fim do candle (UTC).",
    "quote_volume": "Volume na moeda de cotação.",
    "trades": "Número de negócios no período.",
    "taker_buy_base": "Volume comprador (base).",
    "taker_buy_quote": "Volume comprador (cotação).",
}

ORG = "binance"


def ingest_binance_history(
    symbol: str = "BTCUSDT",
    interval: str = "1d",
    start: str | None = None,
    end: str | None = None,
    limit: int | None = None,
    pipe: CKANPipe | None = None,
) -> tuple[pd.DataFrame, Path]:
    """Coleta o histórico e o ingere como dataset CKAN.

    Cria/atualiza o dataset ``binance/binance-<symbol>-<interval>`` com um único
    recurso CSV. Retorna ``(df, caminho_do_datapackage.json)``.
    """
    df = fetch_klines(symbol=symbol, interval=interval, start=start, end=end,
                      limit=limit)
    if df.empty:
        raise RuntimeError(
            f"Nenhum candle retornado para {symbol} {interval} "
            f"(start={start}, end={end})."
        )

    pipe = pipe or CKANPipe()
    sym, ival = symbol.lower(), interval.lower()
    ds_name = f"binance-{sym}-{ival}"
    res_name = f"{sym}-{ival}"

    span_lo = df["open_time"].min().date().isoformat()
    span_hi = df["open_time"].max().date().isoformat()

    dataset = Dataset(
        name=ds_name,
        title=f"Binance {symbol} {interval} OHLCV",
        owner_org=ORG,
        description=(
            f"Candles históricos OHLCV de {symbol} no intervalo {interval}, "
            f"coletados da Binance Spot API. Cobertura: {span_lo} a {span_hi}."
        ),
        keywords=["crypto", "ohlcv", "binance", symbol.lower(), interval],
        licenses=[{
            "name": "binance-terms",
            "title": "Binance API Terms of Use",
            "path": "https://www.binance.com/en/terms",
        }],
        sources=[{
            "title": "Binance Spot API · klines",
            "path": "https://api.binance.com/api/v3/klines",
        }],
        extras={
            "symbol": symbol,
            "interval": interval,
            "coverage_start": span_lo,
            "coverage_end": span_hi,
            "frequency": interval,
        },
    )

    resource = Resource(
        name=res_name,
        path=f"{res_name}.csv",
        format="csv",
        description=f"OHLCV {symbol} {interval} (1 linha por candle).",
        fields=fields_from_dataframe(df, _FIELD_DOCS),
        primary_key=["open_time"],
    )

    dp_path = pipe.ingest(df, dataset, resource)
    return df, dp_path
