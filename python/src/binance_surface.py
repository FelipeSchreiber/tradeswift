"""Superficie de volatilidade observada a partir das opcoes reais da Binance.

Pega a cadeia de opcoes publica (`binance_data.options_chain`), inverte os mids
com Black-Scholes para recuperar a IV observada e monta um DataFrame *tidy*
`(tenor, T, F, k, K, iv)` — o MESMO formato produzido por
`market_data.simulate_surface`. Com isso, toda a maquinaria de interpolacao,
vol local (Dupire) e Monte Carlo (`interpolation`, `local_vol`) e reaproveitada
sem alteracao.

Aproximacoes da primeira versao ("comecar simples"):
  * juros r = 0 (cripto, sem carrego explicito) -> forward F ~= spot indice;
  * usa o lado OTM de cada strike (put se K < F, call se K >= F);
  * preco = mid (descarta strikes sem cotacao).
"""
from __future__ import annotations

import numpy as np
import pandas as pd

from . import binance_data, interpolation
from .black_scholes import gk_delta, implied_vol

YEAR_MS = 365.0 * 24.0 * 3600.0 * 1000.0

# Vencimentos com menos de ~1 dia tornam a vol local (Dupire) instavel
# (divisao por T ~ 0). Descartamos o vencimento do proprio dia.
MIN_T = 1.0 / 365.0

# Grade de delta (call-delta) usada no ajuste do smile: 10/25/50/75/90.
DELTA_GRID = (0.10, 0.25, 0.50, 0.75, 0.90)


def observed_surface(
    underlying: str = "BTCUSDT", n_expiries: int = 14, n_strikes: int = 16, n_grid: int = 61
) -> dict:
    """Superficie de IV observada + DataFrame tidy a partir da cadeia real.

    Devolve um dicionario com:
      spot, underlying, df (tidy), points (lista de dicts),
      ks/Ts/z (grade retangular para o surface plot) e tenors (labels).
    """
    chain = binance_data.options_chain(underlying, n_expiries, n_strikes)
    spot = float(chain["spot"])
    now_ms = float(chain.get("time") or 0.0)

    rows: list[dict] = []
    slices: list[dict] = []  # por vencimento: {tenor, T, ks[], ivs[]}
    for exp in chain["expiries"]:
        T = (float(exp["expiry"]) - now_ms) / YEAR_MS
        if T < MIN_T:
            continue
        F = spot  # r = 0
        tenor = exp["expiry_label"]
        ks, ivs = [], []
        for r in exp["rows"]:
            K = float(r["strike"])
            opt = "put" if K < F else "call"
            mid = r[opt]["mid"]
            if mid is None or mid <= 0:
                continue
            iv = float(implied_vol(mid, spot, K, T, 0.0, 0.0, opt))
            if not np.isfinite(iv) or iv <= 0:
                continue
            k = float(np.log(K / F))
            ks.append(k)
            ivs.append(iv)
            rows.append({
                "tenor": tenor, "T": float(T), "F": float(F),
                "k": round(k, 6), "K": round(K, 4), "option": opt,
                "price": round(float(mid), 5), "iv": round(iv, 6),
            })
        if len(ks) >= 3:  # slice precisa de pontos suficientes p/ ajustar
            order = np.argsort(ks)
            slices.append({
                "tenor": tenor, "T": float(T),
                "ks": np.asarray(ks)[order], "ivs": np.asarray(ivs)[order],
            })

    # grade retangular comum (interpola cada slice no mesmo k_grid p/ o surface)
    if slices:
        kmin = min(float(s["ks"].min()) for s in slices)
        kmax = max(float(s["ks"].max()) for s in slices)
    else:
        kmin, kmax = -0.2, 0.2
    k_grid = np.linspace(kmin, kmax, n_grid)
    Ts = [s["T"] for s in slices]
    z = [list(np.interp(k_grid, s["ks"], s["ivs"])) for s in slices]

    df = pd.DataFrame([r for r in rows if r["tenor"] in {s["tenor"] for s in slices}])
    return {
        "underlying": underlying,
        "spot": spot,
        "df": df,
        "points": rows,
        "ks": [round(float(k), 4) for k in k_grid],
        "Ts": [float(t) for t in Ts],
        "z": [[float(v) for v in row] for row in z],
        "tenors": [s["tenor"] for s in slices],
    }


def delta_grid_fit(
    surf: dict, method: str = "poly", deltas: tuple = DELTA_GRID
) -> dict:
    """Ajusta o smile de cada vencimento e amostra na grade de delta 10/25/50/75/90.

    `surf` e a saida de `observed_surface`. Para cada vencimento devolve a curva
    fina ajustada (k, iv), os pontos observados e os 5 pontos de delta-alvo.
    """
    df = surf["df"]
    F = surf["spot"]
    out_slices = []
    for tenor in surf["tenors"]:
        g = df[df.tenor == tenor].sort_values("k")
        if len(g) < 3:
            continue
        T = float(g["T"].iloc[0])
        k = g["k"].to_numpy(dtype=float)
        iv = g["iv"].to_numpy(dtype=float)
        try:
            fit = interpolation.fit_slice_curve(k, iv, T, F, method=method)
        except Exception:  # noqa: BLE001 — slice esparso pode quebrar SVI/SABR
            continue

        # delta (call) ao longo da curva ajustada -> inverte p/ achar k(delta)
        ck = np.array([p["k"] for p in fit["curve"]])
        civ = np.array([p["iv"] for p in fit["curve"]])
        cdelta = np.array([
            float(gk_delta(F, F * np.exp(kk), T, 0.0, 0.0, vv, "call"))
            for kk, vv in zip(ck, civ)
        ])
        # call-delta decresce com k -> ordena crescente p/ np.interp
        order = np.argsort(cdelta)
        dgrid = cdelta[order]
        pts = []
        for d in deltas:
            if d < dgrid[0] or d > dgrid[-1]:
                continue  # fora do range observado p/ esse vencimento
            kk = float(np.interp(d, dgrid, ck[order]))
            vv = float(np.interp(kk, ck, civ))
            pts.append({
                "delta": d, "k": round(kk, 6),
                "K": round(F * np.exp(kk), 4), "iv": round(vv, 6),
            })

        out_slices.append({
            "tenor": tenor, "T": T,
            "market": [{"k": float(a), "iv": float(b)} for a, b in zip(k, iv)],
            "curve": fit["curve"],
            "params": fit["params"],
            "rmse": fit["rmse"],
            "delta_points": pts,
        })

    return {
        "method": method,
        "underlying": surf["underlying"],
        "spot": surf["spot"],
        "deltas": list(deltas),
        "slices": out_slices,
    }
