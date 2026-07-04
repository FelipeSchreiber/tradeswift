"""Coletor de dados históricos (klines/OHLCV) da Binance Spot.

Coleta bruta apenas (regra da arquitetura: ``collectors/`` não transforma nem
agrega — só ingere). O endpoint ``/api/v3/klines`` é público e não exige
autenticação. Usa ``urllib`` para não introduzir dependências novas, no mesmo
estilo de :mod:`src.binance_data`.

A API limita 1000 candles por chamada; este módulo pagina no tempo até cobrir
todo o intervalo pedido.
"""
from __future__ import annotations

import json
import time
import urllib.parse
import urllib.request
from datetime import datetime, timezone

import pandas as pd

SPOT_API = "https://api.binance.com"
KLINES_PATH = "/api/v3/klines"
_MAX_LIMIT = 1000

# Colunas cruas devolvidas pela Binance (ordem fixa do array).
_RAW_COLUMNS = [
    "open_time", "open", "high", "low", "close", "volume",
    "close_time", "quote_volume", "trades",
    "taker_buy_base", "taker_buy_quote", "ignore",
]

# Intervalo (string da Binance) -> milissegundos, p/ paginação no tempo.
_INTERVAL_MS = {
    "1m": 60_000, "3m": 180_000, "5m": 300_000, "15m": 900_000,
    "30m": 1_800_000, "1h": 3_600_000, "2h": 7_200_000, "4h": 14_400_000,
    "6h": 21_600_000, "8h": 28_800_000, "12h": 43_200_000,
    "1d": 86_400_000, "3d": 259_200_000, "1w": 604_800_000,
}


def _to_ms(when: str | int | datetime | None) -> int | None:
    """Converte data (ISO 'YYYY-MM-DD', epoch ms, ou datetime) p/ epoch ms."""
    if when is None:
        return None
    if isinstance(when, int):
        return when
    if isinstance(when, datetime):
        dt = when if when.tzinfo else when.replace(tzinfo=timezone.utc)
        return int(dt.timestamp() * 1000)
    dt = datetime.fromisoformat(str(when))
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return int(dt.timestamp() * 1000)


def _get(url: str, timeout: float = 15.0):
    req = urllib.request.Request(url, headers={"User-Agent": "tradeswift"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.loads(r.read())


def fetch_klines(
    symbol: str = "BTCUSDT",
    interval: str = "1d",
    start: str | int | datetime | None = None,
    end: str | int | datetime | None = None,
    limit: int | None = None,
    pause: float = 0.2,
) -> pd.DataFrame:
    """Baixa candles históricos da Binance Spot e devolve um DataFrame tidy.

    Args:
        symbol: par, ex. ``"BTCUSDT"``.
        interval: intervalo Binance, ex. ``"1d"``, ``"1h"``, ``"15m"``.
        start: início (ISO 'YYYY-MM-DD', epoch ms ou datetime). Se ``None`` e
            ``limit`` for dado, pega os ``limit`` candles mais recentes.
        end: fim (mesmos formatos). ``None`` = agora.
        limit: nº máximo de candles a retornar (corta o resultado final).
        pause: pausa (s) entre páginas, para respeitar o rate limit.

    Returns:
        DataFrame com colunas padronizadas:
        ``open_time`` (datetime UTC), ``open, high, low, close`` (float),
        ``volume, quote_volume`` (float), ``trades`` (int),
        ``close_time`` (datetime UTC), ``symbol``, ``interval``.
    """
    if interval not in _INTERVAL_MS:
        raise ValueError(f"Intervalo inválido: {interval!r}")

    start_ms = _to_ms(start)
    end_ms = _to_ms(end)
    step = _INTERVAL_MS[interval]

    # Sem start mas com limit: janela retroativa a partir de end/agora.
    if start_ms is None and limit is not None:
        anchor = end_ms if end_ms is not None else int(time.time() * 1000)
        start_ms = anchor - limit * step

    rows: list[list] = []
    cursor = start_ms
    while True:
        params = {"symbol": symbol, "interval": interval, "limit": _MAX_LIMIT}
        if cursor is not None:
            params["startTime"] = cursor
        if end_ms is not None:
            params["endTime"] = end_ms
        url = f"{SPOT_API}{KLINES_PATH}?{urllib.parse.urlencode(params)}"

        batch = _get(url)
        if not batch:
            break
        rows.extend(batch)

        if limit is not None and start is None and len(rows) >= limit:
            break
        if len(batch) < _MAX_LIMIT:
            break  # última página

        cursor = batch[-1][0] + step  # avança 1 candle após o último open_time
        if end_ms is not None and cursor > end_ms:
            break
        time.sleep(pause)

    df = pd.DataFrame(rows, columns=_RAW_COLUMNS)
    if df.empty:
        return df

    # padronização de tipos
    for col in ("open", "high", "low", "close", "volume", "quote_volume",
                "taker_buy_base", "taker_buy_quote"):
        df[col] = pd.to_numeric(df[col], errors="coerce")
    df["trades"] = pd.to_numeric(df["trades"], errors="coerce").astype("int64")
    df["open_time"] = pd.to_datetime(df["open_time"], unit="ms", utc=True)
    df["close_time"] = pd.to_datetime(df["close_time"], unit="ms", utc=True)

    df = df.drop(columns=["ignore"])
    df.insert(0, "symbol", symbol)
    df.insert(1, "interval", interval)

    df = (
        df.drop_duplicates(subset=["open_time"])
        .sort_values("open_time")
        .reset_index(drop=True)
    )
    if limit is not None:
        df = df.tail(limit).reset_index(drop=True)
    return df
