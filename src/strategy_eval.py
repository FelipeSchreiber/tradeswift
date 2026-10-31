"""Arquitetura genérica de avaliação de estratégias.

Uma *estratégia* é qualquer objeto com uma tabela de retornos (colunas
``date`` e ``return``). A função :func:`evaluate_strategy` é totalmente
genérica: recebe essa tabela e devolve curva de capital (equity), drawdown,
distribuição dos retornos e métricas de performance/risco.

:func:`simulate_strategies` gera objetos-estratégia simulados a partir de tres
modelos estocásticos (GBM, Ornstein-Uhlenbeck e difusão com saltos de Merton)
para servir de insumo de exemplo ao pipe. O formato do objeto-estratégia é o
contrato único definido em :mod:`src.strategy_object`.
"""
from __future__ import annotations

import numpy as np
import pandas as pd
from scipy.stats import kurtosis, skew

from src.strategy_object import make_strategy

TRADING_DAYS = 252


def _dates(n: int, end: str = "2025-12-31") -> pd.DatetimeIndex:
    # Ancorado no fim: amostras longas (ex.: 15 anos) não geram datas futuras
    return pd.bdate_range(end=end, periods=n)


def _obj(sid, name, model, desc, params, dates, returns) -> dict:
    """Objeto-estratégia validado pelo contrato único (:mod:`src.strategy_object`)."""
    return make_strategy(sid, name, model, desc, params, dates, returns).to_dict()


# Parâmetros centralizados dos modelos simulados (defaults da UI).
DEFAULT_N = 3780      # pontos (dias úteis) da amostra simulada — 15 anos
DEFAULT_MU = 0.12     # tendência anual (drift) do GBM
DEFAULT_SIGMA = 0.18  # volatilidade anual do GBM


def simulate_strategies(
    seed: int | None = None,
    n: int = DEFAULT_N,
    mu: float = DEFAULT_MU,
    sigma: float = DEFAULT_SIGMA,
) -> list[dict]:
    """Tres objetos-estratégia simulados (GBM, OU e Merton jump-diffusion).

    ``n`` (pontos), ``mu`` e ``sigma`` são centralizados e configuráveis pela UI:
    ``n`` define o tamanho da amostra dos tres modelos; ``mu``/``sigma`` são o
    drift e a volatilidade anuais aplicados aos tres (no GBM diretamente; na
    reversão à média como nível de longo prazo/vol; no Merton como difusão base).
    """
    rng = np.random.default_rng(seed)
    dates = _dates(n)
    dt = 1.0 / TRADING_DAYS
    out = []

    # 1) GBM — retornos i.i.d. lognormais (tendência + vol constantes)
    z = rng.standard_normal(n)
    r_gbm = (mu - 0.5 * sigma**2) * dt + sigma * np.sqrt(dt) * z
    out.append(_obj(
        "gbm", "Tendência (GBM)", "Movimento Browniano Geométrico",
        "Retornos i.i.d. gaussianos com tendência e volatilidade constantes.",
        {"mu": mu, "sigma": sigma}, dates, r_gbm,
    ))

    # 2) OU — retornos com reversão à média (mean-reverting)
    # mu (a.a.) vira nível diário de longo prazo; sigma (a.a.) é a vol do processo.
    theta, mu_ou, sigma_ou = 15.0, mu / TRADING_DAYS, sigma
    r_ou = np.empty(n)
    r_ou[0] = mu_ou
    for t in range(1, n):
        r_ou[t] = (
            r_ou[t - 1]
            + theta * (mu_ou - r_ou[t - 1]) * dt
            + sigma_ou * np.sqrt(dt) * rng.standard_normal()
        )
    out.append(_obj(
        "ou", "Reversão à média (OU)", "Ornstein-Uhlenbeck",
        "Retornos com reversão à média (processo mean-reverting).",
        {"theta": theta, "mu": mu_ou, "sigma": sigma_ou}, dates, r_ou,
    ))

    # 3) Merton — difusão gaussiana + saltos de Poisson (caudas pesadas)
    # Difusão base usa o mu/sigma centralizados; os saltos têm parâmetros próprios.
    mu_j, sigma_j = mu, sigma
    lam_year, jmu, jsig = 25.0, -0.010, 0.030
    z = rng.standard_normal(n)
    diff = (mu_j - 0.5 * sigma_j**2) * dt + sigma_j * np.sqrt(dt) * z
    njumps = rng.poisson(lam_year * dt, n)
    jumps = njumps * jmu + np.sqrt(njumps) * jsig * rng.standard_normal(n)
    r_j = diff + jumps
    out.append(_obj(
        "jump", "Difusão com saltos (Merton)", "Merton Jump-Diffusion",
        "Difusão gaussiana com saltos de Poisson — caudas pesadas e assimetria.",
        {"mu": mu_j, "sigma": sigma_j, "lambda": lam_year,
         "jump_mu": jmu, "jump_sigma": jsig}, dates, r_j,
    ))

    return out


# --------------------------------------------------------------------------- #
# Métricas individuais — uma função por métrica, reutilizáveis isoladamente.
#
# Cada função recebe o vetor de retornos ``r`` (np.ndarray de float) já limpo e,
# quando anualiza, a frequência ``freq``. :func:`compute_metrics` apenas compõe
# estas funções; qualquer código externo pode importar e chamar cada uma sozinha.
# --------------------------------------------------------------------------- #
def equity_curve(r: np.ndarray) -> np.ndarray:
    """Capital acumulado por capitalização composta a partir de base 1.0."""
    return np.cumprod(1.0 + r)


def drawdown_series(r: np.ndarray) -> np.ndarray:
    """Série de drawdown (queda relativa ao pico histórico do capital, ≤ 0)."""
    equity = equity_curve(r)
    running_max = np.maximum.accumulate(equity)
    return equity / running_max - 1.0


def total_return(r: np.ndarray) -> float:
    """Retorno total composto no período (Eₙ − 1)."""
    return float(equity_curve(r)[-1] - 1.0)


def annualized_return(r: np.ndarray, freq: int = TRADING_DAYS) -> float:
    """Retorno anualizado por capitalização composta (Eₙ^(freq/n) − 1)."""
    return float(equity_curve(r)[-1] ** (freq / len(r)) - 1.0)


def annualized_vol(r: np.ndarray, freq: int = TRADING_DAYS) -> float:
    """Volatilidade anualizada (desvio-padrão amostral × √freq)."""
    return float(r.std(ddof=1) * np.sqrt(freq)) if len(r) > 1 else 0.0


def downside_vol(r: np.ndarray, freq: int = TRADING_DAYS) -> float:
    """Volatilidade anualizada apenas dos retornos negativos (downside)."""
    downside = r[r < 0]
    return float(downside.std(ddof=1) * np.sqrt(freq)) if downside.size > 1 else 0.0


def sharpe_ratio(r: np.ndarray, freq: int = TRADING_DAYS) -> float:
    """Índice de Sharpe (rf = 0): retorno a.a. / volatilidade a.a."""
    vol = annualized_vol(r, freq)
    return float(annualized_return(r, freq) / vol) if vol > 0 else 0.0


def sortino_ratio(r: np.ndarray, freq: int = TRADING_DAYS) -> float:
    """Índice de Sortino (rf = 0): retorno a.a. / volatilidade de downside a.a."""
    dvol = downside_vol(r, freq)
    return float(annualized_return(r, freq) / dvol) if dvol > 0 else 0.0


def max_drawdown(r: np.ndarray) -> float:
    """Máximo drawdown do período (mínimo da série de drawdown)."""
    return float(drawdown_series(r).min())


def calmar_ratio(r: np.ndarray, freq: int = TRADING_DAYS) -> float:
    """Índice de Calmar: retorno a.a. / |máximo drawdown|."""
    mdd = abs(max_drawdown(r))
    return float(annualized_return(r, freq) / mdd) if mdd > 0 else 0.0


def value_at_risk(r: np.ndarray, alpha: float = 0.05) -> float:
    """VaR histórico ao nível ``alpha``: quantil-α dos retornos (≤ 0, perda)."""
    return float(np.quantile(r, alpha)) if len(r) > 0 else 0.0


def conditional_var(r: np.ndarray, alpha: float = 0.05) -> float:
    """CVaR/Expected Shortfall: média dos retornos no pior ``alpha`` da cauda."""
    if len(r) == 0:
        return 0.0
    var = np.quantile(r, alpha)
    tail = r[r <= var]
    return float(tail.mean()) if tail.size > 0 else float(var)


def worst_return(r: np.ndarray) -> float:
    """Pior retorno observado no período (mínimo do vetor)."""
    return float(r.min()) if len(r) > 0 else 0.0


def mdd_vol_ratio(r: np.ndarray, freq: int = TRADING_DAYS) -> float:
    """MoV: |máximo drawdown| / volatilidade a.a. (drawdown por unidade de vol)."""
    vol = annualized_vol(r, freq)
    return float(abs(max_drawdown(r)) / vol) if vol > 0 else 0.0


def hit_ratio(r: np.ndarray) -> float:
    """Taxa de acerto: fração de observações com retorno positivo."""
    return float((r > 0).mean())


def omega_ratio(r: np.ndarray, threshold: float = 0.0) -> float:
    """Omega Ratio (Shadwick & Keating, 2002) com threshold L.

    Ω(L) = ∑(rᵢ − L | rᵢ > L) / ∑(L − rᵢ | rᵢ < L)
    """
    gains = np.sum(r[r > threshold] - threshold)
    losses = np.sum(threshold - r[r < threshold])
    return float(gains / losses) if losses > 0 else float("inf")


def skewness(r: np.ndarray) -> float:
    """Assimetria (skewness) da distribuição dos retornos."""
    return float(skew(r)) if len(r) > 2 else 0.0


def excess_kurtosis(r: np.ndarray) -> float:
    """Curtose em excesso (kurt − 3) da distribuição dos retornos."""
    return float(kurtosis(r)) if len(r) > 3 else 0.0


def compute_metrics(returns, freq: int = TRADING_DAYS) -> dict | None:
    """Bloco de métricas de performance/risco para um vetor de retornos.

    Função genérica e reutilizável: a avaliação total, a por ano e qualquer
    recorte por período chamam esta mesma função sobre o subconjunto filtrado.
    Aqui apenas compõe as métricas individuais definidas acima.
    """
    r = np.asarray(returns, dtype=float)
    n = len(r)
    if n == 0:
        return None

    return {
        "n": int(n),
        "total_return": total_return(r),
        "ann_return": annualized_return(r, freq),
        "ann_vol": annualized_vol(r, freq),
        "sharpe": sharpe_ratio(r, freq),
        "sortino": sortino_ratio(r, freq),
        "calmar": calmar_ratio(r, freq),
        "max_drawdown": max_drawdown(r),
        "mdd_vol": mdd_vol_ratio(r, freq),
        "var": value_at_risk(r),
        "cvar": conditional_var(r),
        "hit_ratio": hit_ratio(r),
        "omega": omega_ratio(r),
        "skew": skewness(r),
        "kurtosis": excess_kurtosis(r),
        "best": float(r.max()),
        "worst": worst_return(r),
        "mean_daily": float(r.mean()),
        "vol_daily": float(r.std(ddof=1)) if n > 1 else 0.0,
    }


def _to_frame(returns_table) -> pd.DataFrame:
    df = pd.DataFrame(returns_table)
    if df.empty:
        raise ValueError("tabela de retornos vazia")
    df = df.sort_values("date").reset_index(drop=True)
    df["date"] = pd.to_datetime(df["date"])
    return df


def metrics_by_period(returns_table, freq: int = TRADING_DAYS, by: str = "year") -> list[dict]:
    """Métricas por período (default: por ano) + linha final 'Total'.

    Cada período é um recorte filtrado da amostra e reusa :func:`compute_metrics`.
    """
    df = _to_frame(returns_table)
    key = df["date"].dt.year if by == "year" else df["date"].dt.to_period(by).astype(str)
    rows = []
    for period, g in df.groupby(key):
        m = compute_metrics(g["return"].to_numpy(dtype=float), freq)
        rows.append({"period": str(int(period)) if by == "year" else str(period), "metrics": m})
    rows.append({"period": "Total", "metrics": compute_metrics(df["return"].to_numpy(float), freq)})
    return rows


def drawdown_episodes(equity: np.ndarray, dates: list, top_n: int = 10) -> tuple[list, list]:
    """Identifica episódios discretos de drawdown e retorna os piores por profundidade e duração.

    Um episódio começa no primeiro dia abaixo do pico histórico e termina no dia em que
    o capital recupera esse pico (ou no último dia da série, se ainda submerso).

    Retorna (por_profundidade, por_duracao): cada lista tem até top_n entradas com
    {start, depth_pct, duration_days, recovered}.
    """
    n = len(equity)
    peak = equity[0]
    episodes: list[dict] = []
    start_idx: int | None = None

    for i in range(n):
        if equity[i] >= peak:
            if start_idx is not None:
                seg = equity[start_idx:i]
                depth = float(np.min(seg) / peak - 1.0)
                episodes.append({
                    "start": dates[start_idx],
                    "depth_pct": round(depth * 100, 4),
                    "duration_days": i - start_idx,
                    "recovered": True,
                })
                start_idx = None
            peak = equity[i]
        elif start_idx is None:
            start_idx = i

    if start_idx is not None:
        seg = equity[start_idx:]
        depth = float(np.min(seg) / peak - 1.0)
        episodes.append({
            "start": dates[start_idx],
            "depth_pct": round(depth * 100, 4),
            "duration_days": n - start_idx,
            "recovered": False,
        })

    by_depth = sorted(episodes, key=lambda e: e["depth_pct"])[:top_n]
    by_duration = sorted(episodes, key=lambda e: e["duration_days"], reverse=True)[:top_n]
    return by_depth, by_duration


def metrics_for_range(returns_table, start=None, end=None, freq: int = TRADING_DAYS) -> dict | None:
    """Métricas de um recorte por intervalo de datas [start, end], reusando compute_metrics."""
    df = _to_frame(returns_table)
    if start is not None:
        df = df[df["date"] >= pd.to_datetime(start)]
    if end is not None:
        df = df[df["date"] <= pd.to_datetime(end)]
    return compute_metrics(df["return"].to_numpy(dtype=float), freq)


def evaluate_strategy(returns_table, freq: int = TRADING_DAYS, n_bins: int = 50) -> dict:
    """Avalia uma tabela genérica de retornos (lista de {date, return}).

    Retorna séries (equity, drawdown, retornos), o histograma da distribuição,
    o bloco de métricas da amostra inteira e a tabela de métricas por ano (+ total).
    """
    df = _to_frame(returns_table)
    dates = df["date"].dt.strftime("%Y-%m-%d").tolist()
    r = df["return"].to_numpy(dtype=float)

    equity = equity_curve(r)
    drawdown = drawdown_series(r)
    worst_dd, worst_uw = drawdown_episodes(equity, dates, top_n=10)

    counts, edges = np.histogram(r, bins=n_bins, density=True)
    centers = 0.5 * (edges[:-1] + edges[1:])

    return {
        "dates": dates,
        "equity": [float(x) for x in equity],
        "drawdown": [float(x) for x in drawdown],
        "returns": [float(x) for x in r],
        "worst_drawdowns": worst_dd,
        "worst_underwater": worst_uw,
        "hist": {
            "x": [float(c) for c in centers],
            "density": [float(c) for c in counts],
        },
        "metrics": compute_metrics(r, freq),
        "by_period": metrics_by_period(returns_table, freq=freq, by="year"),
    }
