"""Gera objetos `Strategy` sinteticos para estudar dinamicas de alocacao.

Em vez de reimplementar a simulacao, este modulo *reusa* a funcao
`simulate_strategies` do dashboard de PnL (`src.strategy_eval`), que gera tres
estrategias a partir de modelos estocasticos distintos (GBM, Ornstein-Uhlenbeck
e difusao com saltos de Merton). Cada estrategia-dicionario devolvida por la e
empacotada aqui num objeto `Strategy` com `Portfolio` embutido, no formato
consumido pelos alocadores (`equal_weight`, `markowitz`, `risk_parity`).

Assim existe uma unica fonte de verdade para "estrategias simuladas": a do
dashboard de PnL.
"""

from __future__ import annotations

import os
import sys

import numpy as np
import pandas as pd

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
if REPO_ROOT not in sys.path:
    sys.path.insert(0, REPO_ROOT)

from lib.strategy_and_portfolio_obj import Portfolio, Strategy  # noqa: E402
from src.strategy_eval import (  # noqa: E402
    simulate_strategies as _simulate_dashboard_strategies,
)


def simulate_strategies(seed: int = 7, periods: int = 756) -> list[Strategy]:
    """Cria estrategias sinteticas reusando o simulador do dashboard de PnL.

    Delega a geracao dos retornos diarios a
    :func:`src.strategy_eval.simulate_strategies` (GBM, OU e Merton) e empacota
    cada objeto-estrategia (dicionario) num `Strategy` com `Portfolio` embutido.

    Parameters
    ----------
    seed:
        Semente do gerador aleatorio (reprodutibilidade), repassada ao simulador.
    periods:
        Numero de dias uteis de historico (756 ~= 3 anos).

    Returns
    -------
    list[Strategy]
        Uma `Strategy` por modelo simulado, cada uma com um `Portfolio`
        contendo as colunas `date` e `returns`.
    """
    dict_strategies = _simulate_dashboard_strategies(seed=seed, n=periods)

    strategies: list[Strategy] = []
    for spec in dict_strategies:
        table = spec["returns"]
        data = pd.DataFrame(
            {
                "date": pd.to_datetime([pt["date"] for pt in table]),
                "returns": [pt["return"] for pt in table],
            }
        )
        portfolio = Portfolio(
            name=spec["name"],
            data=data,
            metadata={"model": spec["model"], **spec["params"]},
        )
        strategies.append(
            Strategy(
                name=spec["name"],
                asset="SIMULATED",
                indicator=spec["model"],
                portfolio=portfolio,
                params={"id": spec["id"], "seed": seed, **spec["params"]},
            )
        )

    return strategies


if __name__ == "__main__":
    strats = simulate_strategies()
    print(f"Geradas {len(strats)} estrategias simuladas (reuso do dashboard de PnL):")
    for s in strats:
        r = s.portfolio.data["returns"]
        ann_ret = r.mean() * 252
        ann_vol = r.std(ddof=1) * np.sqrt(252)
        sharpe = ann_ret / ann_vol if ann_vol > 0 else float("nan")
        print(
            f"  {s.name}: ret_anual={ann_ret:+.2%}  "
            f"vol_anual={ann_vol:.2%}  sharpe={sharpe:+.2f}"
        )
