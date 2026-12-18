"""Demo do bloco de alocacao.

Gera as estrategias simuladas (reusando o simulador do dashboard de PnL) e
compara as tres funcoes de alocacao (`equal_weight`, `markowitz`,
`risk_parity`), imprimindo os pesos resultantes e as metricas anualizadas de
cada carteira combinada.

Uso:
    python -m quant.signals.laboratorio_allocation.allocation
"""

from __future__ import annotations

import numpy as np
import pandas as pd

from .allocation import equal_weight, markowitz, returns_matrix, risk_parity
from .simulate import simulate_strategies

TRADING_DAYS = 252


def _portfolio_metrics(matrix: pd.DataFrame, weights: pd.Series) -> dict[str, float]:
    port_ret = matrix @ weights.reindex(matrix.columns).to_numpy()
    ann_ret = port_ret.mean() * TRADING_DAYS
    ann_vol = port_ret.std(ddof=1) * np.sqrt(TRADING_DAYS)
    sharpe = ann_ret / ann_vol if ann_vol > 0 else float("nan")
    return {"ret_anual": ann_ret, "vol_anual": ann_vol, "sharpe": sharpe}


def main() -> None:
    strategies = simulate_strategies()
    matrix = returns_matrix(strategies)

    allocators = {
        "equal_weight (1/N)": equal_weight,
        "markowitz": markowitz,
        "risk_parity": risk_parity,
    }

    weights_table = pd.DataFrame(
        {name: fn(strategies) for name, fn in allocators.items()}
    )

    pd.set_option("display.float_format", lambda x: f"{x:.4f}")
    print("Pesos por estrategia (colunas = alocadores):\n")
    print(weights_table)
    print("\nSoma dos pesos (deve ser 1):")
    print(weights_table.sum().to_string())
    print("\nMinimo peso (deve ser >= 0, sem short):")
    print(weights_table.min().to_string())

    print("\nMetricas anualizadas da carteira combinada:\n")
    metrics = pd.DataFrame(
        {name: _portfolio_metrics(matrix, weights_table[name]) for name in allocators}
    ).T
    print(metrics)


if __name__ == "__main__":
    main()
