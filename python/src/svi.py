"""SVI (Stochastic Volatility Inspired) - parametrizacao 'raw' de Gatheral.

Variancia total implicita por slice (maturidade fixa):
    w(k) = a + b * ( rho*(k - m) + sqrt((k - m)^2 + sigma^2) )
onde k = ln(K/F) e w = sigma_BS^2 * T.

Vol implicita: sigma_BS(k) = sqrt(w(k) / T).
"""
from __future__ import annotations

from dataclasses import dataclass

import numpy as np
from scipy.optimize import least_squares


@dataclass
class SVIParams:
    a: float
    b: float
    rho: float
    m: float
    sigma: float

    def as_tuple(self):
        return (self.a, self.b, self.rho, self.m, self.sigma)


def total_variance(k, p: SVIParams) -> np.ndarray:
    k = np.asarray(k, dtype=float)
    return p.a + p.b * (p.rho * (k - p.m) + np.sqrt((k - p.m) ** 2 + p.sigma**2))


def implied_vol(k, T: float, p: SVIParams) -> np.ndarray:
    w = np.maximum(total_variance(k, p), 1e-10)
    return np.sqrt(w / T)


def fit_slice(k: np.ndarray, iv: np.ndarray, T: float) -> tuple[SVIParams, float]:
    """Ajusta SVI a um slice. Retorna (params, rmse_em_vol)."""
    k = np.asarray(k, dtype=float)
    w_mkt = (np.asarray(iv, dtype=float) ** 2) * T

    atm = float(np.interp(0.0, k, w_mkt))
    x0 = [max(atm * 0.5, 1e-4), 0.1, -0.3, 0.0, 0.1]
    #     a                     b    rho   m    sigma
    lb = [-1.0, 1e-6, -0.999, -1.0, 1e-4]
    ub = [1.0, 5.0, 0.999, 1.0, 2.0]

    def resid(x):
        p = SVIParams(*x)
        return total_variance(k, p) - w_mkt

    sol = least_squares(resid, x0, bounds=(lb, ub), method="trf", max_nfev=5000)
    p = SVIParams(*sol.x)
    model_iv = implied_vol(k, T, p)
    rmse = float(np.sqrt(np.mean((model_iv - iv) ** 2)))
    return p, rmse


def fit_surface(df) -> dict[str, SVIParams]:
    """Ajusta SVI slice a slice. Retorna {tenor: SVIParams}."""
    params = {}
    for tenor, g in df.groupby("tenor"):
        g = g.sort_values("k")
        T = float(g["T"].iloc[0])
        p, _ = fit_slice(g["k"].values, g["iv"].values, T)
        params[tenor] = p
    return params
