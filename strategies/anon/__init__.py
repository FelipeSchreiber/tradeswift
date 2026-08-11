"""Orquestrador anon: roda todos os indicadores tecnicos e salva os objetos
`Strategy` (com `Portfolio` embutido) em `data_lake/objetos_portfolio/`.

Pode ser executado como modulo (`python -m strategies.anon`) ou como script
direto (`python strategies/anon/__init__.py`).
"""

from __future__ import annotations

import os
import sys

import pandas as pd

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
if REPO_ROOT not in sys.path:
    sys.path.insert(0, REPO_ROOT)

from lib.strategy_and_portfolio_obj import (  # noqa: E402
    Portfolio,
    Strategy,
    compute_returns_from_signal,
)
from strategies.indicators.technicals import (  # noqa: E402
    average_convergence_divergence as macd_mod,
    average_directional_index as adx_mod,
    bollinger_bands as bb_mod,
    commodity_channel_index as cci_mod,
    ichimoku_cloud as ichimoku_mod,
    moving_average_cross as ma_mod,
    parabolic_sar as psar_mod,
    rsi_signal as rsi_mod,
    stochastic_oscilator as stoch_mod,
)


INDICATORS: list[tuple[str, object, str]] = [
    ("macd",     macd_mod,     "_macd_signals.csv"),
    ("adx",      adx_mod,      "_adx_signals.csv"),
    ("bb",       bb_mod,       "_bb_signals.csv"),
    ("cci",      cci_mod,      "_cci_signals.csv"),
    ("ichimoku", ichimoku_mod, "_ichimoku_signals.csv"),
    ("ma_cross", ma_mod,       "_ma_slow_signals.csv"),
    ("psar",     psar_mod,     "_psar_signals.csv"),
    ("rsi",      rsi_mod,      "_rsi_signals.csv"),
    ("stoch",    stoch_mod,    "_stoch_signals.csv"),
]

DATA_LAKE = os.path.join(REPO_ROOT, "data_lake")
PRICES_DIR = os.path.join(DATA_LAKE, "data_extracted", "data_base", "equity_b3")
CONSUMABLE_DIR = os.path.join(DATA_LAKE, "consumable_objects")
PORTFOLIOS_DIR = os.path.join(DATA_LAKE, "objetos_portfolio")


def build_strategy(
    asset: str,
    ind_name: str,
    ind_module,
    signals_suffix: str,
) -> Strategy:
    """Roda o indicador, le o CSV de sinais resultante e monta a Strategy."""
    price_path = os.path.join(PRICES_DIR, f"prices_{asset}.csv")
    ind_module.process_price_data(asset, price_path)

    signals_path = os.path.join(CONSUMABLE_DIR, f"{asset}{signals_suffix}")
    sig_df = pd.read_csv(signals_path, parse_dates=["date"])

    ret_df = compute_returns_from_signal(sig_df)

    portfolio = Portfolio(
        name=f"{asset}_{ind_name}",
        data=ret_df,
        metadata={"asset": asset, "indicator": ind_name},
    )
    return Strategy(
        name=f"{asset}_{ind_name}",
        asset=asset,
        indicator=ind_name,
        portfolio=portfolio,
        signals_df=sig_df,
    )


def build_all(asset: str = "VBBR3") -> list[Strategy]:
    """Constroi e persiste uma Strategy por indicador para o ativo informado."""
    os.makedirs(PORTFOLIOS_DIR, exist_ok=True)

    strategies: list[Strategy] = []
    for ind_name, ind_module, suffix in INDICATORS:
        strat = build_strategy(asset, ind_name, ind_module, suffix)
        out_path = os.path.join(
            PORTFOLIOS_DIR, f"{asset}_{ind_name}_strategy.pkl"
        )
        strat.to_pickle(out_path)
        print(f"Salvo: {out_path}")
        strategies.append(strat)

    return strategies


if __name__ == "__main__":
    build_all("VBBR3")
