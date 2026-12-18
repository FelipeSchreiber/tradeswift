"""Dados de mercado SIMULADOS para USDBRL.

Gera uma superficie de volatilidade implicita realista (skew + sorriso +
estrutura a termo) a partir de uma forma parametrica simples em
log-moneyness k = ln(K / F). Serve de insumo para as paginas de
interpolacao (SVI/SABR) e local volatility.
"""
from __future__ import annotations

from dataclasses import dataclass, field

import numpy as np
import pandas as pd

from .black_scholes import forward

# Tenores padrao (em anos)
TENORS: dict[str, float] = {
    "1W": 1 / 52,
    "2W": 2 / 52,
    "1M": 1 / 12,
    "2M": 2 / 12,
    "3M": 3 / 12,
    "6M": 6 / 12,
    "9M": 9 / 12,
    "1Y": 1.0,
    # Extensao da estrutura a termo alem de 1 ano (10 vencimentos longos)
    "15M": 15 / 12,
    "18M": 18 / 12,
    "2Y": 2.0,
    "3Y": 3.0,
    "4Y": 4.0,
    "5Y": 5.0,
    "7Y": 7.0,
    "10Y": 10.0,
    "15Y": 15.0,
    "20Y": 20.0,
}


@dataclass
class MarketParams:
    spot: float = 5.40      # BRL por USD
    rd: float = 0.1050      # taxa BRL (CDI)
    rf: float = 0.0500      # taxa USD (SOFR)
    seed: int = 42
    noise_bps: float = 15.0  # ruido na vol, em bps de vol
    tenors: dict = field(default_factory=lambda: dict(TENORS))


def _atm_vol(T: np.ndarray) -> np.ndarray:
    """Estrutura a termo da vol ATM (sobe com o prazo)."""
    return 0.105 + 0.035 * np.sqrt(T)


def _skew(T: np.ndarray) -> np.ndarray:
    """Inclinacao do smile (positiva: calls de USD mais caras). Decai no tempo."""
    return 0.10 + 0.22 * np.exp(-1.5 * T)


def _curvature(T: np.ndarray) -> np.ndarray:
    """Curvatura do sorriso. Decai no tempo."""
    return 0.20 + 0.90 * np.exp(-2.0 * T)


def vol_from_shape(k: np.ndarray, T: float) -> np.ndarray:
    """Vol 'verdadeira' (sem ruido) em funcao de k e T."""
    return _atm_vol(T) + _skew(T) * k + _curvature(T) * k**2


def simulate_surface(params: MarketParams, n_strikes: int = 9) -> pd.DataFrame:
    """Gera a superficie simulada como DataFrame tidy.

    Colunas: tenor, T, F, k (log-moneyness), K (strike), iv.
    """
    rng = np.random.default_rng(params.seed)
    k_grid = np.linspace(-0.22, 0.22, n_strikes)
    rows = []
    for tenor, T in params.tenors.items():
        F = forward(params.spot, params.rd, params.rf, T)
        iv = vol_from_shape(k_grid, T)
        iv = iv + rng.normal(0.0, params.noise_bps / 1e4, size=iv.shape)
        iv = np.maximum(iv, 0.02)
        for k, v in zip(k_grid, iv):
            rows.append(
                {
                    "tenor": tenor,
                    "T": T,
                    "F": F,
                    "k": k,
                    "K": F * np.exp(k),
                    "iv": v,
                }
            )
    return pd.DataFrame(rows)


def surface_pivot(df: pd.DataFrame) -> pd.DataFrame:
    """Pivot tenor x k com a vol implicita (para visualizacao em tabela)."""
    piv = df.pivot_table(index="tenor", columns="k", values="iv")
    piv = piv.reindex(sorted(df["tenor"].unique(), key=lambda t: TENORS.get(t, 0)))
    return piv
