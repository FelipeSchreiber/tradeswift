"""Black-Scholes / Garman-Kohlhagen para opcoes de cambio (FX).

Convencao USDBRL: spot S em BRL por USD.
  rd = taxa domestica (BRL, ex.: CDI)
  rf = taxa estrangeira (USD, ex.: SOFR)
  forward F = S * exp((rd - rf) * T)
"""
from __future__ import annotations

import numpy as np
from scipy.optimize import brentq
from scipy.stats import norm


def forward(S: float, rd: float, rf: float, T: float) -> float:
    """Forward de cambio (Garman-Kohlhagen)."""
    return S * np.exp((rd - rf) * T)


def gk_price(S, K, T, rd, rf, sigma, option: str = "call"):
    """Preco de opcao europeia de FX (Garman-Kohlhagen).

    Aceita escalares ou arrays numpy para K/sigma.
    """
    S, K, T, sigma = map(np.asarray, (S, K, T, sigma))
    F = forward(S, rd, rf, T)
    df = np.exp(-rd * T)
    sqrtT = np.sqrt(np.maximum(T, 1e-12))
    vol = np.maximum(sigma, 1e-8)
    d1 = (np.log(F / K) + 0.5 * vol**2 * T) / (vol * sqrtT)
    d2 = d1 - vol * sqrtT
    if option == "call":
        price = df * (F * norm.cdf(d1) - K * norm.cdf(d2))
    else:
        price = df * (K * norm.cdf(-d2) - F * norm.cdf(-d1))
    return price


def gk_delta(S, K, T, rd, rf, sigma, option: str = "call"):
    """Spot delta (em USD notional)."""
    F = forward(S, rd, rf, T)
    sqrtT = np.sqrt(max(T, 1e-12))
    d1 = (np.log(F / K) + 0.5 * sigma**2 * T) / (sigma * sqrtT)
    if option == "call":
        return np.exp(-rf * T) * norm.cdf(d1)
    return -np.exp(-rf * T) * norm.cdf(-d1)


def gk_vega(S, K, T, rd, rf, sigma):
    """Vega (por 1.0 de vol; divida por 100 para 'por 1%')."""
    F = forward(S, rd, rf, T)
    sqrtT = np.sqrt(max(T, 1e-12))
    d1 = (np.log(F / K) + 0.5 * sigma**2 * T) / (sigma * sqrtT)
    return S * np.exp(-rf * T) * norm.pdf(d1) * sqrtT


def _d1_d2(S, K, T, rd, rf, sigma):
    F = forward(S, rd, rf, T)
    sqrtT = np.sqrt(np.maximum(T, 1e-12))
    vol = np.maximum(sigma, 1e-8)
    d1 = (np.log(F / K) + 0.5 * vol**2 * T) / (vol * sqrtT)
    d2 = d1 - vol * sqrtT
    return F, d1, d2, sqrtT, vol


def gk_gamma(S, K, T, rd, rf, sigma):
    """Gamma spot (mesma para call e put)."""
    S, K, T, sigma = map(np.asarray, (S, K, T, sigma))
    _, d1, _, sqrtT, vol = _d1_d2(S, K, T, rd, rf, sigma)
    return np.exp(-rf * T) * norm.pdf(d1) / (S * vol * sqrtT)


def gk_theta(S, K, T, rd, rf, sigma, option: str = "call"):
    """Theta (variacao por ano; divida por 365 para 'por dia')."""
    S, K, T, sigma = map(np.asarray, (S, K, T, sigma))
    F, d1, d2, sqrtT, vol = _d1_d2(S, K, T, rd, rf, sigma)
    term = -S * np.exp(-rf * T) * norm.pdf(d1) * vol / (2 * sqrtT)
    if option == "call":
        return (
            term
            + rf * S * np.exp(-rf * T) * norm.cdf(d1)
            - rd * K * np.exp(-rd * T) * norm.cdf(d2)
        )
    return (
        term
        - rf * S * np.exp(-rf * T) * norm.cdf(-d1)
        + rd * K * np.exp(-rd * T) * norm.cdf(-d2)
    )


def gk_rho(S, K, T, rd, rf, sigma, option: str = "call"):
    """Rho domestico (sensibilidade a rd, por 1.0 de taxa)."""
    S, K, T, sigma = map(np.asarray, (S, K, T, sigma))
    _, _, d2, _, _ = _d1_d2(S, K, T, rd, rf, sigma)
    if option == "call":
        return K * T * np.exp(-rd * T) * norm.cdf(d2)
    return -K * T * np.exp(-rd * T) * norm.cdf(-d2)


def implied_vol(price, S, K, T, rd, rf, option: str = "call"):
    """Vol implicita por Brent. Retorna np.nan se nao convergir."""
    intrinsic = gk_price(S, K, T, rd, rf, 1e-6, option)
    if price <= intrinsic + 1e-12:
        return np.nan
    try:
        return brentq(
            lambda v: float(gk_price(S, K, T, rd, rf, v, option)) - price,
            1e-4,
            5.0,
            maxiter=200,
            xtol=1e-8,
        )
    except (ValueError, RuntimeError):
        return np.nan
