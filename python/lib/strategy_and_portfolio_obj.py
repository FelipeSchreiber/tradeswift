"""Objetos auxiliares de estrategia e portfolio.

`Portfolio` carrega o DataFrame minimo `date, returns` que alimenta a engine
de dashboard. `Strategy` empacota um `Portfolio` com metadados (ativo,
indicador, parametros) e a tabela de sinais original quando disponivel.
"""

from __future__ import annotations

import os
import pickle
from dataclasses import dataclass, field
from typing import Any

import numpy as np
import pandas as pd


def compute_returns_from_signal(
    df: pd.DataFrame,
    price_col: str = "C",
    signal_col: str = "signal",
) -> pd.DataFrame:
    """Converte sinais discretos em posicao continua e calcula retornos diarios.

    O `signal_col` tipicamente contem 1 (buy), -1 (sell) e 0 (sem evento). O
    metodo substitui 0 por NaN, faz forward-fill (a posicao se mantem entre
    eventos), preenche o inicio com 0 e multiplica pelo retorno diario do
    `price_col`.

    Returns
    -------
    pd.DataFrame
        DataFrame com colunas `date` e `returns`.
    """
    work = df[["date", price_col, signal_col]].copy()
    work[signal_col] = work[signal_col].replace(0, np.nan).ffill().fillna(0)
    daily_ret = work[price_col].pct_change().fillna(0)
    work["returns"] = work[signal_col] * daily_ret
    return work[["date", "returns"]].reset_index(drop=True)


@dataclass
class Portfolio:
    """Container minimo de retornos de uma estrategia.

    `data` deve conter pelo menos as colunas `date` e `returns`.
    """

    name: str
    data: pd.DataFrame
    metadata: dict[str, Any] = field(default_factory=dict)

    def __post_init__(self) -> None:
        missing = {"date", "returns"} - set(self.data.columns)
        if missing:
            raise ValueError(
                f"Portfolio.data faltando colunas obrigatorias: {sorted(missing)}"
            )

    def cumulative_returns(self) -> pd.Series:
        return (1.0 + self.data["returns"]).cumprod() - 1.0


@dataclass
class Strategy:
    """Objeto estrategia consumido pela engine de dashboard."""

    name: str
    asset: str
    indicator: str
    portfolio: Portfolio
    params: dict[str, Any] = field(default_factory=dict)
    signals_df: pd.DataFrame | None = None

    def to_pickle(self, path: str) -> str:
        target_dir = os.path.dirname(os.path.abspath(path))
        if target_dir:
            os.makedirs(target_dir, exist_ok=True)
        with open(path, "wb") as f:
            pickle.dump(self, f)
        return path

    @staticmethod
    def from_pickle(path: str) -> "Strategy":
        with open(path, "rb") as f:
            return pickle.load(f)


if __name__ == "__main__":
    import tempfile

    # Serie de precos sintetica e sinais discretos (1 = buy, -1 = sell, 0 = sem evento)
    rng = np.random.default_rng(42)
    n = 10
    df = pd.DataFrame(
        {
            "date": pd.bdate_range("2026-01-02", periods=n),
            "C": 100 * np.cumprod(1 + rng.normal(0, 0.01, n)),
            "signal": [0, 1, 0, 0, 0, -1, 0, 0, 1, 0],
        }
    )

    ret_df = compute_returns_from_signal(df)

    portfolio = Portfolio(
        name="EXEMPLO_dummy",
        data=ret_df,
        metadata={"asset": "EXEMPLO", "indicator": "dummy"},
    )
    print(portfolio.data)
    print("\nRetorno acumulado:")
    print(portfolio.cumulative_returns().round(4).to_string())

    strategy = Strategy(
        name="EXEMPLO_dummy",
        asset="EXEMPLO",
        indicator="dummy",
        portfolio=portfolio,
        params={"janela": 20},
        signals_df=df,
    )

    path = os.path.join(tempfile.gettempdir(), "exemplo_strategy.pkl")
    strategy.to_pickle(path)
    loaded = Strategy.from_pickle(path)
    print(f"\nStrategy salva e recarregada de {path}: {loaded.name} ({loaded.indicator})")
