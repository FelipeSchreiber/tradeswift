"""Metodos de interpolacao/ajuste do smile de volatilidade.

Reune cinco metodologias sob uma interface comum, devolvendo para um slice
(maturidade fixa) uma funcao continua iv(k), os parametros do ajuste (quando
houver) e o RMSE em vol contra os pontos de mercado:

    linear  -> interpolacao linear por partes (np.interp, flat nas pontas)
    spline  -> spline cubico natural (scipy CubicSpline)
    poly    -> ajuste polinomial de grau 2 em k (np.polyfit)
    svi     -> parametrizacao raw de Gatheral (reusa src/svi.py)
    sabr    -> aproximacao de Hagan (reusa src/sabr.py)

Tambem expoe `build_slice_vol_fns`, que constroi as funcoes de variancia total
por slice usadas pela superficie de vol local (Dupire) e pela simulacao.
"""
from __future__ import annotations

import numpy as np
from scipy.interpolate import CubicSpline

from . import sabr, svi
from .market_data import TENORS

METHODS = ["linear", "spline", "poly", "svi", "sabr"]

METHOD_LABELS = {
    "linear": "Linear por partes",
    "spline": "Spline cubico",
    "poly": "Polinomial (grau 2)",
    "svi": "SVI (Gatheral)",
    "sabr": "SABR (Hagan)",
}


def _vol_fn(k: np.ndarray, iv: np.ndarray, T: float, F: float, method: str, beta: float = 0.5):
    """Devolve (vol_fn(kq)->iv, params|None) para o metodo escolhido.

    vol_fn aceita escalares ou arrays de log-moneyness k.
    """
    k = np.asarray(k, dtype=float)
    iv = np.asarray(iv, dtype=float)

    if method == "linear":
        def fn(kq, k=k, iv=iv):
            return np.interp(np.asarray(kq, dtype=float), k, iv)
        return fn, None

    if method == "spline":
        cs = CubicSpline(k, iv, bc_type="natural")
        def fn(kq, cs=cs):
            return np.asarray(cs(np.asarray(kq, dtype=float)), dtype=float)
        return fn, None

    if method == "poly":
        c = np.polyfit(k, iv, 2)
        def fn(kq, c=c):
            return np.polyval(c, np.asarray(kq, dtype=float))
        return fn, {"c2": float(c[0]), "c1": float(c[1]), "c0": float(c[2])}

    if method == "svi":
        p, _ = svi.fit_slice(k, iv, T)
        def fn(kq, p=p, T=T):
            return svi.implied_vol(np.asarray(kq, dtype=float), T, p)
        params = {"a": p.a, "b": p.b, "rho": p.rho, "m": p.m, "sigma": p.sigma}
        return fn, params

    if method == "sabr":
        p, _ = sabr.fit_slice(F, F * np.exp(k), iv, T, beta=beta)
        def fn(kq, p=p, F=F, T=T):
            kq = np.asarray(kq, dtype=float)
            return sabr.sabr_vol(F, F * np.exp(kq), T, p)
        params = {"alpha": p.alpha, "beta": p.beta, "rho": p.rho, "nu": p.nu}
        return fn, params

    raise ValueError(f"metodo desconhecido: {method}")


def fit_slice_curve(k, iv, T, F, method, beta=0.5, n=160):
    """Ajusta um metodo a um slice e devolve curva fina + params + rmse(vol)."""
    k = np.asarray(k, dtype=float)
    iv = np.asarray(iv, dtype=float)
    fn, params = _vol_fn(k, iv, T, F, method, beta=beta)
    rmse = float(np.sqrt(np.mean((np.asarray(fn(k), dtype=float) - iv) ** 2)))
    k_fine = np.linspace(float(k.min()) - 0.02, float(k.max()) + 0.02, n)
    iv_fine = np.asarray(fn(k_fine), dtype=float)
    return {
        "curve": [{"k": float(a), "iv": float(b)} for a, b in zip(k_fine, iv_fine)],
        "params": params,
        "rmse": rmse,
    }


def fit_slice_all(k, iv, T, F, beta=0.5, n=160):
    """Ajusta os 5 metodos a um slice. Retorna {metodo: {curve, params, rmse}}."""
    return {m: fit_slice_curve(k, iv, T, F, method=m, beta=beta, n=n) for m in METHODS}


def _ordered_tenors(df) -> list[str]:
    return sorted(df["tenor"].unique(), key=lambda t: TENORS.get(t, 0))


def build_slice_vol_fns(df, method, beta=0.5):
    """Constroi funcoes de variancia total por slice para um metodo.

    Retorna (Ts, w_fns, tenors) ordenados por maturidade, onde cada w_fns[i]
    e uma funcao w(k) = iv(k)^2 * T_i (variancia total do slice).
    """
    tenors = _ordered_tenors(df)
    Ts, w_fns = [], []
    for t in tenors:
        g = df[df.tenor == t].sort_values("k")
        T = float(g["T"].iloc[0])
        F = float(g["F"].iloc[0])
        fn, _ = _vol_fn(g["k"].values, g["iv"].values, T, F, method, beta=beta)

        def w(k, fn=fn, T=T):
            iv = np.maximum(np.asarray(fn(k), dtype=float), 1e-8)
            return iv ** 2 * T

        Ts.append(T)
        w_fns.append(w)
    return Ts, w_fns, tenors


def surface(df, method, k_grid=None, beta=0.5):
    """Superficie de vol implicita (ks x Ts) pelo metodo escolhido."""
    if k_grid is None:
        k_grid = np.linspace(-0.25, 0.25, 50)
    Ts, w_fns, tenors = build_slice_vol_fns(df, method, beta=beta)
    z = [[float(np.sqrt(max(float(w(kk)), 1e-10) / T)) for kk in k_grid]
         for T, w in zip(Ts, w_fns)]
    return {
        "ks": [float(x) for x in k_grid],
        "Ts": [float(t) for t in Ts],
        "z": z,
        "tenors": tenors,
    }
