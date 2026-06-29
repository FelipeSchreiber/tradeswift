"""Arquitetura genérica de avaliação de estratégias.

Uma *estratégia* é qualquer objeto com uma tabela de retornos (colunas
``date`` e ``return``). A função :func:`evaluate_strategy` é totalmente
genérica: recebe essa tabela e devolve curva de capital (equity), drawdown,
distribuição dos retornos e métricas de performance/risco.

:func:`simulate_strategies` gera objetos-estratégia simulados a partir de tres
modelos estocásticos (GBM, Ornstein-Uhlenbeck e difusão com saltos de Merton)
para servir de insumo de exemplo ao pipe.
"""
from __future__ import annotations

import numpy as np
import pandas as pd
from scipy.stats import kurtosis, skew

TRADING_DAYS = 252


def _dates(n: int, start: str = "2021-01-01") -> pd.DatetimeIndex:
    return pd.bdate_range(start=start, periods=n)


def _obj(sid, name, model, desc, params, dates, returns) -> dict:
    """Monta um objeto-estratégia {id, name, model, ..., returns:[{date,return}]}."""
    return {
        "id": sid,
        "name": name,
        "model": model,
        "description": desc,
        "params": params,
        "returns": [
            {"date": d.strftime("%Y-%m-%d"), "return": float(r)}
            for d, r in zip(dates, returns)
        ],
    }


def simulate_strategies(seed: int = 7, n: int = 756) -> list[dict]:
    """Tres objetos-estratégia simulados (GBM, OU e Merton jump-diffusion)."""
    rng = np.random.default_rng(seed)
    dates = _dates(n)
    dt = 1.0 / TRADING_DAYS
    out = []

    # 1) GBM — retornos i.i.d. lognormais (tendência + vol constantes)
    mu, sigma = 0.12, 0.18
    z = rng.standard_normal(n)
    r_gbm = (mu - 0.5 * sigma**2) * dt + sigma * np.sqrt(dt) * z
    out.append(_obj(
        "gbm", "Tendência (GBM)", "Movimento Browniano Geométrico",
        "Retornos i.i.d. gaussianos com tendência e volatilidade constantes.",
        {"mu": mu, "sigma": sigma}, dates, r_gbm,
    ))

    # 2) OU — retornos com reversão à média (mean-reverting)
    theta, mu_ou, sigma_ou = 15.0, 0.0006, 0.020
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
    mu_j, sigma_j = 0.10, 0.15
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


def compute_metrics(returns, freq: int = TRADING_DAYS) -> dict | None:
    """Bloco de métricas de performance/risco para um vetor de retornos.

    Função genérica e reutilizável: a avaliação total, a por ano e qualquer
    recorte por período chamam esta mesma função sobre o subconjunto filtrado.
    """
    r = np.asarray(returns, dtype=float)
    n = len(r)
    if n == 0:
        return None

    equity = np.cumprod(1.0 + r)
    running_max = np.maximum.accumulate(equity)
    drawdown = equity / running_max - 1.0

    ann_return = float(equity[-1] ** (freq / n) - 1.0)
    ann_vol = float(r.std(ddof=1) * np.sqrt(freq)) if n > 1 else 0.0
    sharpe = float(ann_return / ann_vol) if ann_vol > 0 else 0.0
    downside = r[r < 0]
    dvol = float(downside.std(ddof=1) * np.sqrt(freq)) if downside.size > 1 else 0.0
    sortino = float(ann_return / dvol) if dvol > 0 else 0.0

    return {
        "n": int(n),
        "total_return": float(equity[-1] - 1.0),
        "ann_return": ann_return,
        "ann_vol": ann_vol,
        "sharpe": sharpe,
        "sortino": sortino,
        "max_drawdown": float(drawdown.min()),
        "hit_ratio": float((r > 0).mean()),
        "skew": float(skew(r)) if n > 2 else 0.0,
        "kurtosis": float(kurtosis(r)) if n > 3 else 0.0,
        "best": float(r.max()),
        "worst": float(r.min()),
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

    equity = np.cumprod(1.0 + r)
    running_max = np.maximum.accumulate(equity)
    drawdown = equity / running_max - 1.0

    counts, edges = np.histogram(r, bins=n_bins, density=True)
    centers = 0.5 * (edges[:-1] + edges[1:])

    return {
        "dates": dates,
        "equity": [float(x) for x in equity],
        "drawdown": [float(x) for x in drawdown],
        "returns": [float(x) for x in r],
        "hist": {
            "x": [float(c) for c in centers],
            "density": [float(c) for c in counts],
        },
        "metrics": compute_metrics(r, freq),
        "by_period": metrics_by_period(returns_table, freq=freq, by="year"),
    }
