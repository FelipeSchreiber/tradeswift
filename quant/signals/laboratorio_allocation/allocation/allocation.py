"""Funcoes de alocacao (pesos) sobre objetos `Strategy`.

Todas as funcoes recebem uma lista de N objetos `Strategy` e retornam uma
`pd.Series` de pesos indexada pelo nome de cada estrategia. Restricoes comuns a
todos os alocadores (long-only):

    * nenhuma estrategia pode ser shorteada  ->  peso_i >= 0
    * carteira totalmente investida          ->  sum(peso_i) = 1

Os pesos sao derivados da matriz de retornos diarios extraida do `Portfolio`
embutido em cada `Strategy`.
"""

from __future__ import annotations

from typing import Sequence

import numpy as np
import pandas as pd
from scipy.optimize import minimize

from lib.strategy_and_portfolio_obj import Strategy

TRADING_DAYS = 252


def returns_matrix(strategies: Sequence[Strategy]) -> pd.DataFrame:
    """Empilha os retornos diarios das estrategias numa matriz alinhada por data.

    Cada coluna e uma estrategia (nomeada por `Strategy.name`) e cada linha uma
    data comum a todas. Datas sem observacao em alguma estrategia sao descartadas
    (inner join), garantindo uma matriz completa para os calculos de covariancia.
    """
    if not strategies:
        raise ValueError("Lista de estrategias vazia.")

    series: dict[str, pd.Series] = {}
    for strat in strategies:
        data = strat.portfolio.data
        s = pd.Series(data["returns"].to_numpy(), index=pd.to_datetime(data["date"]))
        # nomes duplicados sobrescreveriam colunas; desambigua se necessario.
        name = strat.name
        if name in series:
            name = f"{name}_{len(series)}"
        series[name] = s

    matrix = pd.concat(series, axis=1).dropna(how="any")
    if matrix.empty:
        raise ValueError(
            "Sem datas em comum entre as estrategias apos alinhamento."
        )
    return matrix


def _as_weights(w: np.ndarray, columns: pd.Index) -> pd.Series:
    """Normaliza, zera residuais negativos e devolve pesos como `pd.Series`."""
    w = np.clip(np.asarray(w, dtype=float), 0.0, None)
    total = w.sum()
    if total <= 0:
        # fallback degenerado: cai para 1/N.
        w = np.full_like(w, 1.0 / len(w))
    else:
        w = w / total
    return pd.Series(w, index=columns, name="weight")


def equal_weight(strategies: Sequence[Strategy]) -> pd.Series:
    """Alocacao 1/N: cada estrategia recebe o mesmo peso.

    Baseline ingenuo de diversificacao. Long-only por construcao.
    """
    matrix = returns_matrix(strategies)
    n = matrix.shape[1]
    return _as_weights(np.full(n, 1.0 / n), matrix.columns)


def markowitz(
    strategies: Sequence[Strategy],
    risk_free: float = 0.0,
    l2_reg: float = 0.0,
) -> pd.Series:
    """Alocacao de Markowitz (mean-variance) maximizando a Sharpe long-only.

    Resolve o problema de media-variancia buscando a carteira tangente (maxima
    razao de Sharpe) sujeito a pesos >= 0 e soma 1. Como o short e proibido, a
    solucao e obtida numericamente (SLSQP) em vez da forma fechada com inversa
    da covariancia.

    Parameters
    ----------
    risk_free:
        Taxa livre de risco diaria usada no excesso de retorno.
    l2_reg:
        Regularizacao L2 (ridge) opcional sobre os pesos, para conter carteiras
        excessivamente concentradas quando a covariancia e mal condicionada.
    """
    matrix = returns_matrix(strategies)
    mu = matrix.mean().to_numpy() - risk_free
    cov = matrix.cov().to_numpy()
    n = len(mu)

    def neg_sharpe(w: np.ndarray) -> float:
        port_ret = float(w @ mu)
        port_var = float(w @ cov @ w) + l2_reg * float(w @ w)
        port_vol = np.sqrt(port_var)
        if port_vol <= 1e-12:
            return 0.0
        return -port_ret / port_vol

    w0 = np.full(n, 1.0 / n)
    bounds = [(0.0, 1.0)] * n  # no shorting
    constraints = ({"type": "eq", "fun": lambda w: np.sum(w) - 1.0},)

    result = minimize(
        neg_sharpe,
        w0,
        method="SLSQP",
        bounds=bounds,
        constraints=constraints,
        options={"maxiter": 1000, "ftol": 1e-10},
    )
    weights = result.x if result.success else w0
    return _as_weights(weights, matrix.columns)


def risk_parity(strategies: Sequence[Strategy]) -> pd.Series:
    """Alocacao Risk Parity (equal risk contribution), long-only.

    Encontra os pesos em que cada estrategia contribui com a mesma parcela do
    risco total da carteira. Minimiza a dispersao das contribuicoes marginais de
    risco sujeito a pesos >= 0 e soma 1.
    """
    matrix = returns_matrix(strategies)
    cov = matrix.cov().to_numpy()
    n = cov.shape[0]

    def risk_contribution_dispersion(w: np.ndarray) -> float:
        port_var = float(w @ cov @ w)
        if port_var <= 1e-18:
            return 0.0
        marginal = cov @ w                     # d(sigma^2)/dw
        # contribuicao *fracionaria* de risco (soma 1); escala-invariante e
        # da ordem de 1/n, o que mantem o objetivo bem condicionado para o SLSQP.
        frac_contrib = (w * marginal) / port_var
        target = 1.0 / n                       # alvo: contribuicao igual
        return float(np.sum((frac_contrib - target) ** 2))

    w0 = np.full(n, 1.0 / n)
    bounds = [(1e-6, 1.0)] * n  # no shorting; >0 evita divisao degenerada
    constraints = ({"type": "eq", "fun": lambda w: np.sum(w) - 1.0},)

    result = minimize(
        risk_contribution_dispersion,
        w0,
        method="SLSQP",
        bounds=bounds,
        constraints=constraints,
        options={"maxiter": 1000, "ftol": 1e-14},
    )
    weights = result.x if result.success else w0
    return _as_weights(weights, matrix.columns)
