"""SABR (Hagan et al. 2002) - aproximacao lognormal de vol implicita.

Parametros: alpha (nivel), beta (elasticidade, fixo), rho (correlacao),
nu (vol-of-vol). Ajuste slice a slice em funcao do strike K e do forward F.
"""
from __future__ import annotations

from dataclasses import dataclass

import numpy as np
from scipy.optimize import least_squares


@dataclass
class SABRParams:
    alpha: float
    beta: float
    rho: float
    nu: float


def sabr_vol(F: float, K, T: float, p: SABRParams) -> np.ndarray:
    """Vol implicita lognormal de Hagan."""
    K = np.asarray(K, dtype=float)
    alpha, beta, rho, nu = p.alpha, p.beta, p.rho, p.nu
    eps = 1e-12

    FK_beta = (F * K) ** ((1 - beta) / 2)
    log_FK = np.log(F / K)

    z = (nu / alpha) * FK_beta * log_FK
    # x(z) com tratamento do limite z -> 0
    sqrt_term = np.sqrt(1 - 2 * rho * z + z**2)
    xz = np.log((sqrt_term + z - rho) / (1 - rho))
    z_over_x = np.where(np.abs(z) < 1e-7, 1.0, z / np.where(xz == 0, eps, xz))

    A = alpha / (
        FK_beta
        * (
            1
            + ((1 - beta) ** 2 / 24) * log_FK**2
            + ((1 - beta) ** 4 / 1920) * log_FK**4
        )
    )
    B = 1 + (
        ((1 - beta) ** 2 / 24) * alpha**2 / (FK_beta**2)
        + (rho * beta * nu * alpha) / (4 * FK_beta)
        + ((2 - 3 * rho**2) / 24) * nu**2
    ) * T
    return A * z_over_x * B


def fit_slice(
    F: float, K: np.ndarray, iv: np.ndarray, T: float, beta: float = 0.5
) -> tuple[SABRParams, float]:
    """Ajusta alpha, rho, nu (beta fixo). Retorna (params, rmse_em_vol)."""
    K = np.asarray(K, dtype=float)
    iv = np.asarray(iv, dtype=float)
    atm = float(np.interp(F, K, iv)) if K[0] < F < K[-1] else float(np.median(iv))

    x0 = [atm * F ** (1 - beta), -0.3, 0.6]   # alpha, rho, nu
    lb = [1e-4, -0.999, 1e-4]
    ub = [5.0, 0.999, 5.0]

    def resid(x):
        p = SABRParams(alpha=x[0], beta=beta, rho=x[1], nu=x[2])
        return sabr_vol(F, K, T, p) - iv

    sol = least_squares(resid, x0, bounds=(lb, ub), method="trf", max_nfev=5000)
    p = SABRParams(alpha=sol.x[0], beta=beta, rho=sol.x[1], nu=sol.x[2])
    rmse = float(np.sqrt(np.mean((sabr_vol(F, K, T, p) - iv) ** 2)))
    return p, rmse
