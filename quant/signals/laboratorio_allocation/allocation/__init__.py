"""Bloco de alocacao: estuda dinamicas de pesos entre objetos `Strategy`.

Reusa o objeto `Strategy` (com `Portfolio` embutido) definido em
`lib.strategy_and_portfolio_obj`. A ideia e, dado um conjunto de N estrategias,
produzir um vetor de pesos (alocacao) que combina essas estrategias num unico
portfolio. Todas as funcoes de alocacao aqui sao *long-only*: nenhuma estrategia
pode ser shorteada (pesos >= 0) e os pesos somam 1.

Funcoes de alocacao disponiveis (todas recebem N objetos `Strategy`):

- `equal_weight`  -> 1/N (naive diversification)
- `markowitz`     -> mean-variance (maxima Sharpe long-only)
- `risk_parity`   -> equal risk contribution (long-only)

E util para simulacao:

- `simulate_strategies` -> reusa o simulador do dashboard de PnL
  (`src.strategy_eval`) e devolve objetos `Strategy` sinteticos para estudo.
"""

from __future__ import annotations

from .allocation import (
    equal_weight,
    markowitz,
    risk_parity,
    returns_matrix,
)
from .simulate import simulate_strategies

__all__ = [
    "equal_weight",
    "markowitz",
    "risk_parity",
    "returns_matrix",
    "simulate_strategies",
]
