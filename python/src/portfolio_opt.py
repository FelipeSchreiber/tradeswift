"""Otimização de portfólio in-sample e comparação de algoritmos.

30 ativos simulados (cada um uma série de retornos diários, correlacionados por
um fator de mercado comum + ruído idiossincrático). Dado um vetor de pesos
``w`` long-only (``w ≥ 0``, ``Σw = 1``), o retorno do portfólio é ``r_p = R·w``.

Escolhe-se **uma** métrica da aba de avaliação de PnL (Sharpe, Sortino, Calmar,
volatilidade, Max Drawdown, CVaR, ...) e um **sentido** (maximizar/minimizar);
cada algoritmo procura os pesos ótimos *in-sample*. O dashboard compara os
algoritmos pelo valor atingido, número de avaliações da função-objetivo, tempo
de execução e curva de convergência.

Reuso: as métricas vêm inteiras de :mod:`src.strategy_eval` — este módulo só
compõe a função-objetivo e implementa os otimizadores.
"""
from __future__ import annotations

import time

import numpy as np
import pandas as pd
from scipy.optimize import differential_evolution, minimize

from src import strategy_eval as se

TRADING_DAYS = se.TRADING_DAYS


# --------------------------------------------------------------------------- #
# Registro de métricas — reaproveita as funções de strategy_eval.
# Cada entrada: (rótulo, função(r)->float, sentido "melhor")
#   "higher" → quanto maior melhor (retornos, ratios, hit; e também VaR/CVaR/
#              MaxDD/pior-retorno, que são ≤ 0 e "melhoram" ao se aproximar de 0)
#   "lower"  → quanto menor melhor (volatilidade, MoV)
# --------------------------------------------------------------------------- #
METRICS: dict[str, tuple[str, callable, str]] = {
    "sharpe":       ("Sharpe",         se.sharpe_ratio,       "higher"),
    "sortino":      ("Sortino",        se.sortino_ratio,      "higher"),
    "calmar":       ("Calmar",         se.calmar_ratio,       "higher"),
    "ann_return":   ("Retorno a.a.",   se.annualized_return,  "higher"),
    "total_return": ("Retorno total",  se.total_return,       "higher"),
    "hit_ratio":    ("Hit ratio",      se.hit_ratio,          "higher"),
    "ann_vol":      ("Vol a.a.",       se.annualized_vol,     "lower"),
    "max_drawdown": ("Max Drawdown",   se.max_drawdown,       "higher"),
    "mdd_vol":      ("MoV (DD/vol)",   se.mdd_vol_ratio,      "lower"),
    "var":          ("VaR 95%",        se.value_at_risk,      "higher"),
    "cvar":         ("CVaR 95%",       se.conditional_var,    "higher"),
    "worst":        ("Pior retorno",   se.worst_return,       "higher"),
}


def metrics_catalog() -> list[dict]:
    """Lista de métricas otimizáveis (para popular o seletor no frontend)."""
    return [
        {"id": k, "label": lbl, "default_direction": direc}
        for k, (lbl, _fn, direc) in METRICS.items()
    ]


# --------------------------------------------------------------------------- #
# Simulação dos 30 ativos
# --------------------------------------------------------------------------- #
def simulate_assets(seed: int = 7, n_assets: int = 30, n: int = 756) -> dict:
    """Gera ``n_assets`` ativos correlacionados (fator de mercado + idiossincrático).

    Devolve as datas, a matriz de retornos ``R`` (n×n_assets) e metadados por
    ativo (retorno a.a., vol a.a., Sharpe, beta ao mercado).
    """
    rng = np.random.default_rng(seed)
    dates = pd.bdate_range(start="2021-01-01", periods=n)
    dt = 1.0 / TRADING_DAYS

    # Fator de mercado comum (gera correlação entre os ativos).
    mkt_mu, mkt_sig = 0.08, 0.16
    market = (mkt_mu - 0.5 * mkt_sig**2) * dt + mkt_sig * np.sqrt(dt) * rng.standard_normal(n)

    betas = rng.uniform(0.2, 1.4, n_assets)
    mu = rng.uniform(-0.05, 0.28, n_assets)      # drift idiossincrático anual
    sig = rng.uniform(0.10, 0.45, n_assets)      # vol idiossincrática anual

    R = np.empty((n, n_assets))
    for j in range(n_assets):
        idio = (mu[j] - 0.5 * sig[j] ** 2) * dt + sig[j] * np.sqrt(dt) * rng.standard_normal(n)
        R[:, j] = betas[j] * market + idio

    assets = []
    for j in range(n_assets):
        rj = R[:, j]
        assets.append({
            "id": j,
            "name": f"A{j + 1:02d}",
            "ann_return": se.annualized_return(rj),
            "ann_vol": se.annualized_vol(rj),
            "sharpe": se.sharpe_ratio(rj),
            "beta": float(betas[j]),
        })

    return {
        "dates": dates.strftime("%Y-%m-%d").tolist(),
        "R": R,
        "assets": assets,
    }


# --------------------------------------------------------------------------- #
# Função-objetivo e helpers de simplex
# --------------------------------------------------------------------------- #
def _softmax(x: np.ndarray) -> np.ndarray:
    """Mapeia logits livres → simplex (w ≥ 0, Σw = 1). Usado pela DE."""
    z = x - np.max(x)
    e = np.exp(z)
    return e / e.sum()


def project_simplex(v: np.ndarray) -> np.ndarray:
    """Projeção euclidiana no simplex {w ≥ 0, Σw = 1} (Duchi et al., 2008)."""
    v = np.asarray(v, dtype=float)
    n = v.size
    u = np.sort(v)[::-1]
    css = np.cumsum(u) - 1.0
    rho = np.nonzero(u - css / (np.arange(n) + 1) > 0)[0][-1]
    theta = css[rho] / (rho + 1.0)
    return np.maximum(v - theta, 0.0)


class Objective:
    """Função-objetivo instrumentada: conta avaliações e registra a convergência.

    ``minimize(w)`` recebe pesos JÁ no simplex, avalia a métrica verdadeira e
    devolve o valor a ser MINIMIZADO (com sinal ajustado ao sentido desejado).
    Guarda o melhor peso/valor e o histórico (nº de avaliações → melhor métrica).
    """

    def __init__(self, R: np.ndarray, fn: callable, direction: str):
        self.R = R
        self.fn = fn
        self.direction = direction                 # "higher" | "lower"
        self.sign = -1.0 if direction == "higher" else 1.0
        self.n = 0
        self.best_val: float | None = None
        self.best_w: np.ndarray | None = None
        self.history: list[dict] = []

    def value(self, w: np.ndarray) -> float:
        return float(self.fn(self.R @ w))

    def _improved(self, v: float) -> bool:
        if self.best_val is None:
            return True
        return v > self.best_val if self.direction == "higher" else v < self.best_val

    def minimize(self, w) -> float:
        w = np.asarray(w, dtype=float)
        self.n += 1
        v = self.value(w)
        if self._improved(v):
            self.best_val = v
            self.best_w = w.copy()
            self.history.append({"n": self.n, "value": v})
        return self.sign * v


# --------------------------------------------------------------------------- #
# Otimizadores — cada um explora o simplex e chama obj.minimize(w).
# --------------------------------------------------------------------------- #
def _opt_equal_weight(R, obj, rng):
    n = R.shape[1]
    obj.minimize(np.full(n, 1.0 / n))


def _opt_random_search(R, obj, rng, n_iter: int = 4000):
    n = R.shape[1]
    for _ in range(n_iter):
        obj.minimize(rng.dirichlet(np.ones(n)))


def _normalize_clip(x, n):
    w = np.clip(np.asarray(x, dtype=float), 0.0, None)
    s = w.sum()
    return w / s if s > 0 else np.full(n, 1.0 / n)


def _opt_slsqp(R, obj, rng, restarts: int = 6, maxiter: int = 200):
    n = R.shape[1]
    bounds = [(0.0, 1.0)] * n
    cons = ({"type": "eq", "fun": lambda w: float(np.sum(w) - 1.0)},)

    def f(x):
        return obj.minimize(_normalize_clip(x, n))

    for _ in range(restarts):
        x0 = rng.dirichlet(np.ones(n))
        minimize(f, x0, method="SLSQP", bounds=bounds, constraints=cons,
                 options={"maxiter": maxiter, "ftol": 1e-10})


def _opt_differential_evolution(R, obj, rng, maxiter: int = 80, popsize: int = 15):
    n = R.shape[1]

    def f(x):
        return obj.minimize(_softmax(x))

    bounds = [(-4.0, 4.0)] * n
    differential_evolution(
        f, bounds, maxiter=maxiter, popsize=popsize, tol=1e-8,
        seed=int(rng.integers(1_000_000_000)), init="sobol", polish=True,
        updating="deferred",
    )


def _opt_min_variance(R, obj, rng):
    """Carteira de mínima variância (forma fechada) projetada no simplex long-only."""
    n = R.shape[1]
    cov = np.cov(R, rowvar=False)
    ones = np.ones(n)
    inv = np.linalg.pinv(cov)
    w = inv @ ones
    s = w.sum()
    w = w / s if abs(s) > 1e-12 else np.full(n, 1.0 / n)
    obj.minimize(project_simplex(w))


def _opt_max_sharpe(R, obj, rng):
    """Carteira tangência (forma fechada) w ∝ Σ⁻¹·μ, projetada no simplex."""
    n = R.shape[1]
    cov = np.cov(R, rowvar=False)
    mu = R.mean(axis=0)
    inv = np.linalg.pinv(cov)
    w = inv @ mu
    s = w.sum()
    w = w / s if abs(s) > 1e-12 else np.full(n, 1.0 / n)
    obj.minimize(project_simplex(w))


ALGORITHMS: dict[str, tuple[str, callable]] = {
    "equal_weight":           ("Pesos iguais (1/N, baseline)",        _opt_equal_weight),
    "min_variance":           ("Mín. Variância (analítico)",          _opt_min_variance),
    "max_sharpe":             ("Máx. Sharpe / tangência (analítico)", _opt_max_sharpe),
    "slsqp":                  ("SLSQP (SQP, gradiente + restrição)",  _opt_slsqp),
    "differential_evolution": ("Evolução Diferencial (global)",       _opt_differential_evolution),
    "random_search":          ("Busca aleatória (Monte Carlo)",       _opt_random_search),
}


def algorithms_catalog() -> list[dict]:
    """Lista de algoritmos disponíveis (para os checkboxes do frontend)."""
    return [{"id": k, "label": lbl} for k, (lbl, _fn) in ALGORITHMS.items()]


# --------------------------------------------------------------------------- #
# Orquestração
# --------------------------------------------------------------------------- #
def _weights_summary(w: np.ndarray, assets: list[dict], top: int = 8) -> list[dict]:
    order = np.argsort(w)[::-1]
    return [
        {"id": int(i), "name": assets[int(i)]["name"], "weight": float(w[i])}
        for i in order[:top] if w[i] > 1e-4
    ]


def run_optimization(
    metric: str,
    direction: str | None = None,
    algorithms: list[str] | None = None,
    seed: int = 7,
    n_assets: int = 30,
    n: int = 756,
) -> dict:
    """Roda cada algoritmo selecionado para uma métrica e devolve a comparação.

    Retorna metadados dos ativos, e por algoritmo: pesos, valor da métrica
    atingido, bloco completo de métricas, curva de capital, drawdown, histórico
    de convergência, nº de avaliações e tempo. Inclui também um ranking.
    """
    if metric not in METRICS:
        raise ValueError(f"métrica desconhecida: {metric}")
    label, fn, default_dir = METRICS[metric]
    direction = direction or default_dir
    if direction not in ("higher", "lower"):
        raise ValueError(f"sentido inválido: {direction}")

    algorithms = algorithms or list(ALGORITHMS.keys())
    unknown = [a for a in algorithms if a not in ALGORITHMS]
    if unknown:
        raise ValueError(f"algoritmo(s) desconhecido(s): {unknown}")

    sim = simulate_assets(seed=seed, n_assets=n_assets, n=n)
    R, dates, assets = sim["R"], sim["dates"], sim["assets"]

    results = []
    for algo_id in algorithms:
        algo_label, algo_fn = ALGORITHMS[algo_id]
        obj = Objective(R, fn, direction)
        rng = np.random.default_rng(seed + 101)   # RNG próprio, reprodutível
        t0 = time.perf_counter()
        algo_fn(R, obj, rng)
        secs = time.perf_counter() - t0

        w = obj.best_w if obj.best_w is not None else np.full(n_assets, 1.0 / n_assets)
        rp = R @ w
        results.append({
            "id": algo_id,
            "name": algo_label,
            "weights": [float(x) for x in w],
            "top_weights": _weights_summary(w, assets),
            "objective": float(obj.best_val),
            "metrics": se.compute_metrics(rp),
            "equity": [float(x) for x in se.equity_curve(rp)],
            "drawdown": [float(x) for x in se.drawdown_series(rp)],
            "history": obj.history,
            "n_eval": obj.n,
            "seconds": secs,
        })

    # Ranking pelo valor da métrica no sentido escolhido.
    reverse = direction == "higher"
    order = sorted(range(len(results)), key=lambda i: results[i]["objective"], reverse=reverse)
    for rank, idx in enumerate(order, start=1):
        results[idx]["rank"] = rank

    return {
        "metric": metric,
        "metric_label": label,
        "direction": direction,
        "dates": dates,
        "assets": assets,
        "n_assets": n_assets,
        "n_days": n,
        "results": results,
    }
