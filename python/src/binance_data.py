"""Acesso aos dados públicos de opções da Binance (EAPI).

Os endpoints de market data de opções são públicos (sem autenticação). Como o
navegador não consegue chamar a Binance diretamente (sem cabeçalhos CORS), o
backend atua como proxy: monta a cadeia de opções (option chain) a partir de
três chamadas — index (spot), exchangeInfo (contratos) e ticker (bid/ask).
"""
from __future__ import annotations

import json
import time
import urllib.request

EAPI = "https://eapi.binance.com"

# Cache leve do exchangeInfo (muda raramente; evita refazer a cada refresh).
_INFO_CACHE: dict = {"t": 0.0, "data": None}
_INFO_TTL = 300.0


def _get(url: str, timeout: float = 12.0):
    req = urllib.request.Request(url, headers={"User-Agent": "tradeswift"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.loads(r.read())


def _exchange_info():
    now = time.time()
    if _INFO_CACHE["data"] is not None and now - _INFO_CACHE["t"] < _INFO_TTL:
        return _INFO_CACHE["data"]
    data = _get(f"{EAPI}/eapi/v1/exchangeInfo")
    _INFO_CACHE.update(t=now, data=data)
    return data


def _price(x):
    """Converte preço string -> float; 0/ausente vira None (sem cotação)."""
    try:
        v = float(x)
        return v if v > 0 else None
    except (TypeError, ValueError):
        return None


def _ping(url: str, timeout: float = 8.0) -> float:
    """Mede a latência (ms) de uma chamada; levanta exceção se falhar."""
    t0 = time.time()
    _get(url, timeout)
    return (time.time() - t0) * 1000.0


# Serviços monitorados na Status Page (extensível para outros provedores).
_STATUS_CHECKS = [
    ("Binance · Spot API", f"https://api.binance.com/api/v3/ping", "ping"),
    ("Binance · Options API (EAPI)", f"{EAPI}/eapi/v1/ping", "ping"),
    ("Binance · System Status", "https://api.binance.com/sapi/v1/system/status", "system"),
]


def service_status() -> dict:
    """Status dos serviços (verde quando operacional). Pensado para crescer."""
    services = []
    for name, url, kind in _STATUS_CHECKS:
        try:
            if kind == "system":
                st = _get(url)
                ok = st.get("status") == 0
                services.append({"service": name, "ok": ok, "latency_ms": None,
                                 "detail": st.get("msg", "")})
            else:
                ms = _ping(url)
                services.append({"service": name, "ok": True, "latency_ms": round(ms, 1),
                                 "detail": "operacional"})
        except Exception as e:  # noqa: BLE001
            services.append({"service": name, "ok": False, "latency_ms": None,
                             "detail": str(e)})
    return {
        "overall": all(s["ok"] for s in services),
        "services": services,
        "time": int(time.time() * 1000),
    }


def options_chain(underlying: str = "BTCUSDT", n_expiries: int = 5, n_strikes: int = 5) -> dict:
    """Monta a cadeia de opções: para cada vencimento, n_strikes abaixo e acima do spot.

    Cada linha traz, para call e put, bid/ask/mid (mid = (bid+ask)/2).
    """
    idx = _get(f"{EAPI}/eapi/v1/index?underlying={underlying}")
    spot = float(idx["indexPrice"])
    info = _exchange_info()
    quotes = {t["symbol"]: t for t in _get(f"{EAPI}/eapi/v1/ticker")}

    # agrupa contratos por vencimento
    by_exp: dict[int, list] = {}
    for s in info.get("optionSymbols", []):
        if s.get("underlying") != underlying:
            continue
        by_exp.setdefault(int(s["expiryDate"]), []).append(s)

    now_ms = int(time.time() * 1000)
    expiries = sorted(e for e in by_exp if e >= now_ms)[:n_expiries]

    out = []
    for exp in expiries:
        # strike -> {CALL: symbol, PUT: symbol}
        strikes: dict[float, dict] = {}
        for c in by_exp[exp]:
            strikes.setdefault(float(c["strikePrice"]), {})[c["side"]] = c["symbol"]

        ks = sorted(strikes)
        below = [k for k in ks if k < spot][-n_strikes:]
        above = [k for k in ks if k >= spot][:n_strikes]
        selected = below + above

        rows = []
        for k in selected:
            row = {"strike": k, "atm": False}
            for side, key in (("CALL", "call"), ("PUT", "put")):
                sym = strikes[k].get(side)
                q = quotes.get(sym) if sym else None
                bid = _price(q["bidPrice"]) if q else None
                ask = _price(q["askPrice"]) if q else None
                mid = (bid + ask) / 2 if (bid is not None and ask is not None) else None
                row[key] = {"symbol": sym, "bid": bid, "ask": ask, "mid": mid}
            rows.append(row)

        # marca o strike mais próximo do spot como ATM
        if rows:
            atm = min(rows, key=lambda r: abs(r["strike"] - spot))
            atm["atm"] = True

        out.append({
            "expiry": exp,
            "expiry_label": time.strftime("%Y-%m-%d", time.gmtime(exp / 1000)),
            "rows": rows,
        })

    return {
        "underlying": underlying,
        "spot": spot,
        "time": idx.get("time"),
        "expiries": out,
    }
