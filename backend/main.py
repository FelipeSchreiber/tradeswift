"""API FastAPI do sandbox de opcoes USDBRL.

Endpoints (todos stateless: os parametros de mercado vao no corpo e a
superficie simulada e reconstruida deterministicamente pela seed):

    POST /api/surface             -> superficie de vol implicita simulada
    POST /api/interpolation       -> ajuste SVI + SABR de um slice + superficie
    POST /api/localvol/surface    -> superficie de vol local (Gatheral)
    POST /api/localvol/price      -> preco Monte Carlo (LV) vs Black-Scholes

Rodar (a partir da raiz do repo):
    uvicorn backend.main:app --reload --port 8001
"""
from __future__ import annotations

from typing import Optional

import numpy as np
from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field, ValidationError

from fastapi import HTTPException, Query

from backend import hedge_funds, ibov, other_data, setores, valuation_credito
from src import binance_data, binance_surface, cvm_funds, interpolation, portfolio_opt, sabr, strategy_eval, svi
from src.strategy_object import StrategyObject, json_schema as strategy_json_schema, to_table
from src.black_scholes import (
    forward,
    gk_delta,
    gk_gamma,
    gk_price,
    gk_rho,
    gk_theta,
    gk_vega,
    implied_vol,
)
from src.local_vol import LocalVolSurface
from src.market_data import MarketParams, TENORS, simulate_surface, vol_from_shape

app = FastAPI(title="USDBRL Options Sandbox API", version="0.1.0")

app.add_middleware(
    CORSMiddleware,
    allow_origins=["http://localhost:5173", "http://127.0.0.1:5173"],
    allow_methods=["*"],
    allow_headers=["*"],
)

app.include_router(hedge_funds.router)
app.include_router(setores.router)
app.include_router(valuation_credito.router)
app.include_router(ibov.router)
app.include_router(other_data.router)


# --------------------------------------------------------------------------- #
# Schemas
# --------------------------------------------------------------------------- #
class MarketIn(BaseModel):
    spot: float = 5.40
    rd: float = 0.1050
    rf: float = 0.0500
    seed: int = 42
    noise_bps: float = 15.0


class InterpIn(BaseModel):
    market: MarketIn = Field(default_factory=MarketIn)
    tenor: str = "3M"
    beta: float = 0.5
    method: str = "svi"


class SurfaceMethodIn(BaseModel):
    market: MarketIn = Field(default_factory=MarketIn)
    method: str = "svi"


class DecomposeIn(SurfaceMethodIn):
    k: float = 0.0
    T: float = 0.5


# Parametros do modelo de simulacao (aba 5). `model` seleciona a dinamica; os
# demais campos sao os parametros NAO estimados de cada modelo (None => default
# derivado da vol ATM no backend). v0/theta sao variancias (vol^2).
class SimModelParams(BaseModel):
    model: str = "local_vol"  # "local_vol" | "gbm" | "slv"
    sigma: Optional[float] = None  # GBM: vol constante
    v0: Optional[float] = None     # SLV: variancia inicial
    kappa: Optional[float] = None  # SLV: velocidade de reversao
    theta: Optional[float] = None  # SLV: variancia de longo prazo
    xi: Optional[float] = None     # SLV: vol-of-vol
    rho: Optional[float] = None    # SLV: correlacao spot x variancia


class SimulateIn(SimModelParams):
    market: MarketIn = Field(default_factory=MarketIn)
    method: str = "svi"
    T: float = 0.5
    n_paths: int = 20000
    n_keep: int = 80


class PriceIn(BaseModel):
    market: MarketIn = Field(default_factory=MarketIn)
    option: str = "call"
    style: str = "european"
    T: float = 0.5
    K: float = 5.40
    n_paths: int = 40000
    method: str = "svi"


class GreeksIn(BaseModel):
    market: MarketIn = Field(default_factory=MarketIn)
    option: str = "call"
    style: str = "european"
    T: float = 0.5
    K: float = 5.40
    method: str = "svi"


# --------------------------------------------------------------------------- #
# Helpers
# --------------------------------------------------------------------------- #
def _params(m: MarketIn) -> MarketParams:
    return MarketParams(spot=m.spot, rd=m.rd, rf=m.rf, seed=m.seed, noise_bps=m.noise_bps)


def _tenor_T(surface, tenor: str) -> float:
    return float(surface[surface.tenor == tenor]["T"].iloc[0])


def _ordered_tenors(surface) -> list[str]:
    return sorted(surface["tenor"].unique(), key=lambda t: TENORS.get(t, 0))


# Pivôs da tabela de smile na convenção FX, em call-delta:
# 0.95/0.90/0.75/0.50/0.25/0.10/0.05 ≡ 5Δp/10Δp/25Δp/ATM/25Δc/10Δc/5Δc.
SMILE_DELTAS = {
    "c5": 0.05, "c10": 0.10, "c25": 0.25, "atm": 0.50,
    "p25": 0.75, "p10": 0.90, "p5": 0.95,
}
DU_PER_YEAR = 252   # dias úteis por ano (convenção brasileira)
DC_PER_YEAR = 365   # dias corridos por ano (ACT/365 — convenção cripto)


def _smile_pivots(spot: float, rd: float, rf: float, T: float, ks, ivs) -> dict:
    """IV nos pivôs de delta de um slice (k, iv) do smile.

    Interpola a IV numa grade densa de k, calcula o call-delta ao longo dela e
    inverte por interpolação para achar a IV em cada delta-alvo. Pivô fora do
    range de strikes observado vira None.
    """
    F = forward(spot, rd, rf, T)
    k_dense = np.linspace(float(np.min(ks)), float(np.max(ks)), 201)
    iv_dense = np.interp(k_dense, ks, ivs)
    delta = np.array([
        float(gk_delta(spot, F * np.exp(kk), T, rd, rf, vv, "call"))
        for kk, vv in zip(k_dense, iv_dense)
    ])
    order = np.argsort(delta)
    d_sorted, iv_sorted = delta[order], iv_dense[order]
    out = {}
    for name, d in SMILE_DELTAS.items():
        if d < d_sorted[0] or d > d_sorted[-1]:
            out[name] = None
        else:
            out[name] = round(float(np.interp(d, d_sorted, iv_sorted)), 6)
    return out


def _smile_table(spot: float, rd: float, rf: float, tenors, Ts, ks, z) -> list[dict]:
    """Tabela de smile por tenor: prazo em DU × IV nos pivôs de delta."""
    return [
        {
            "tenor": tenor,
            "T": float(T),
            "du": int(round(float(T) * DU_PER_YEAR)),
            **_smile_pivots(spot, rd, rf, float(T), ks, zrow),
        }
        for tenor, T, zrow in zip(tenors, Ts, z)
    ]


# --------------------------------------------------------------------------- #
# Endpoints
# --------------------------------------------------------------------------- #
@app.get("/api/health")
def health():
    return {"status": "ok"}


@app.get("/api/defaults")
def defaults():
    return {"market": MarketIn().model_dump(), "tenors": list(TENORS.keys())}


@app.post("/api/surface")
def surface(m: MarketIn):
    p = _params(m)
    df = simulate_surface(p)
    tenors = _ordered_tenors(df)
    piv = df.pivot_table(index="T", columns="k", values="iv")

    atm = (
        df.assign(absk=lambda d: d["k"].abs())
        .sort_values("absk")
        .groupby("tenor", as_index=False)
        .first()
        .sort_values("T")
    )
    return {
        "params": m.model_dump(),
        "ks": [round(float(k), 4) for k in piv.columns],
        "Ts": [float(t) for t in piv.index],
        "z": [[float(v) for v in row] for row in piv.values],
        "points": df.assign(
            k=df.k.round(4), K=df.K.round(4), F=df.F.round(4), iv=df.iv.round(6)
        ).to_dict(orient="records"),
        "atm": [
            {"tenor": r.tenor, "T": float(r.T), "iv": float(r.iv)}
            for r in atm.itertuples()
        ],
        "tenors": tenors,
    }


@app.post("/api/interpolation")
def interpolation_route(inp: InterpIn):
    p = _params(inp.market)
    df = simulate_surface(p)
    tenors = _ordered_tenors(df)
    tenor = inp.tenor if inp.tenor in tenors else tenors[len(tenors) // 2]

    g = df[df.tenor == tenor].sort_values("k")
    T = float(g["T"].iloc[0])
    F = float(g["F"].iloc[0])
    k = g["k"].values
    iv = g["iv"].values
    K = g["K"].values

    # ajusta os 5 metodos ao slice selecionado
    methods = interpolation.fit_slice_all(k, iv, T, F, beta=inp.beta)

    # superficie completa do metodo escolhido
    method = inp.method if inp.method in interpolation.METHODS else "svi"
    surf = interpolation.surface(df, method)

    return {
        "tenor": tenor,
        "T": T,
        "F": F,
        "method": method,
        "labels": interpolation.METHOD_LABELS,
        "market": [{"k": float(a), "iv": float(b)} for a, b in zip(k, iv)],
        "methods": methods,
        "surface": {
            "ks": surf["ks"],
            "Ts": surf["Ts"],
            "z": surf["z"],
        },
        "tenors": tenors,
    }


def _build_lv(m: MarketIn, method: str = "svi"):
    p = _params(m)
    df = simulate_surface(p)
    lv = LocalVolSurface.from_surface(df, method, p.spot, p.rd, p.rf)
    tenor_to_T = {t: _tenor_T(df, t) for t in _ordered_tenors(df)}
    return p, df, tenor_to_T, lv


@app.post("/api/observed-vol")
def observed_vol(m: MarketIn):
    """Aba 2 — superficie de vol 'observada' a partir de precos de opcoes.

    Gera precos de opcoes OTM sob a vol verdadeira simulada (+ ruido no preco) e
    inverte com Black-Scholes/Garman-Kohlhagen para recuperar a IV observada.
    """
    p = _params(m)
    rng = np.random.default_rng(p.seed + 1)
    k_grid = np.linspace(-0.22, 0.22, 9)
    rows, tenors, Ts = [], [], []
    z = []
    for tenor, T in TENORS.items():
        F = forward(p.spot, p.rd, p.rf, T)
        zrow = []
        for k in k_grid:
            K = F * np.exp(k)
            opt = "put" if k < 0 else "call"
            true_iv = float(vol_from_shape(np.array([k]), T)[0])
            price = float(gk_price(p.spot, K, T, p.rd, p.rf, true_iv, opt))
            price *= 1.0 + rng.normal(0.0, p.noise_bps / 1e4)
            iv = float(implied_vol(price, p.spot, K, T, p.rd, p.rf, opt))
            if not np.isfinite(iv):
                iv = true_iv
            zrow.append(iv)
            rows.append({
                "tenor": tenor, "T": float(T), "k": round(float(k), 4),
                "K": round(float(K), 4), "option": opt,
                "price": round(price, 5), "iv": round(iv, 6),
            })
        tenors.append(tenor)
        Ts.append(float(T))
        z.append(zrow)
    return {
        "ks": [round(float(k), 4) for k in k_grid],
        "Ts": Ts,
        "z": z,
        "tenors": tenors,
        "points": rows,
        "smile": _smile_table(p.spot, p.rd, p.rf, tenors, Ts, k_grid, z),
    }


@app.post("/api/localvol/surface")
def localvol_surface(inp: SurfaceMethodIn):
    method = inp.method if inp.method in interpolation.METHODS else "svi"
    _, _, tenor_to_T, lv = _build_lv(inp.market, method=method)
    k_grid = np.linspace(-0.22, 0.22, 45)
    T_grid = np.linspace(min(tenor_to_T.values()), max(tenor_to_T.values()), 35)
    local = [[float(lv.local_vol(kk, TT)) for kk in k_grid] for TT in T_grid]
    implied = [[float(lv.implied_vol(kk, TT)) for kk in k_grid] for TT in T_grid]
    return {
        "method": method,
        "ks": [float(x) for x in k_grid],
        "Ts": [float(x) for x in T_grid],
        "local": local,
        "implied": implied,
    }


@app.post("/api/localvol/decompose")
def localvol_decompose(inp: DecomposeIn):
    """Decomposição dos termos da fórmula de Gatheral num ponto (k, T) — debug."""
    method = inp.method if inp.method in interpolation.METHODS else "svi"
    _, _, tenor_to_T, lv = _build_lv(inp.market, method=method)
    T_min, T_max = min(tenor_to_T.values()), max(tenor_to_T.values())
    T = float(np.clip(inp.T, T_min, T_max))
    return {
        "method": method,
        "T_min": float(T_min), "T_max": float(T_max),
        **lv.local_variance_decomp(inp.k, T),
    }


def _run_sim_model(lv, inp: SimModelParams, T: float) -> dict:
    """Roda o modelo de simulacao escolhido (inp.model) sobre a superficie `lv`.

    Fonte unica do dispatch para os dois endpoints (simulado e Binance). Campos
    None caem no default de cada metodo (derivado da vol ATM / valores tipicos).
    """
    n_paths = int(inp.n_paths)
    n_keep = int(inp.n_keep)
    if inp.model == "gbm":
        res = lv.gbm_paths(T, sigma=inp.sigma, n_paths=n_paths, n_keep=n_keep)
    elif inp.model == "slv":
        res = lv.slv_paths(
            T, v0=inp.v0, theta=inp.theta,
            kappa=inp.kappa if inp.kappa is not None else 2.0,
            xi=inp.xi if inp.xi is not None else 0.5,
            rho=inp.rho if inp.rho is not None else -0.5,
            n_paths=n_paths, n_keep=n_keep,
        )
    else:
        res = lv.mc_paths(T, n_paths=n_paths, n_keep=n_keep)
    res["model"] = inp.model
    return res


@app.post("/api/simulate")
def simulate(inp: SimulateIn):
    """Aba 5 — paths de Monte Carlo + densidade no vencimento."""
    method = inp.method if inp.method in interpolation.METHODS else "svi"
    _, _, _, lv = _build_lv(inp.market, method=method)
    res = _run_sim_model(lv, inp, float(inp.T))
    res["method"] = method
    res["T"] = float(inp.T)
    return res


@app.post("/api/price")
def price(inp: PriceIn):
    """Aba 6 — preco europeu (MC LV) ou americano (LSM), com referencia BS."""
    method = inp.method if inp.method in interpolation.METHODS else "svi"
    p, _, _, lv = _build_lv(inp.market, method=method)
    Fsel = forward(p.spot, p.rd, p.rf, inp.T)
    k_sel = float(np.log(inp.K / Fsel))
    iv_sel = float(lv.implied_vol(k_sel, inp.T))
    bs = float(gk_price(p.spot, inp.K, inp.T, p.rd, p.rf, iv_sel, inp.option))
    euro = lv.mc_price(inp.K, inp.T, option=inp.option, n_paths=int(inp.n_paths))

    if inp.style == "american":
        amer = lv.lsm_price(inp.K, inp.T, option=inp.option, n_paths=int(inp.n_paths))
        res = amer
        early = amer["price"] - euro["price"]
    else:
        res = euro
        early = 0.0

    return {
        "style": inp.style,
        "method": method,
        "price": res["price"],
        "stderr": res["stderr"],
        "european_mc": euro["price"],
        "early_exercise": early,
        "bs": bs,
        "iv": iv_sel,
        "F": float(Fsel),
        "k": k_sel,
        "local_vol": float(lv.local_vol(k_sel, inp.T)),
        "diff": res["price"] - bs,
    }


@app.post("/api/greeks")
def greeks(inp: GreeksIn):
    """Aba 7 — gregas (analiticas GK na IV da superficie) ao longo do spot."""
    method = inp.method if inp.method in interpolation.METHODS else "svi"
    p, _, _, lv = _build_lv(inp.market, method=method)
    spots = np.linspace(0.8 * p.spot, 1.2 * p.spot, 60)
    out = {"spots": [], "iv": [], "delta": [], "gamma": [], "vega": [], "theta": [], "rho": []}
    for S in spots:
        F_s = forward(S, p.rd, p.rf, inp.T)
        k = float(np.log(inp.K / F_s))
        iv = float(lv.implied_vol(k, inp.T))
        out["spots"].append(float(S))
        out["iv"].append(iv)
        out["delta"].append(float(gk_delta(S, inp.K, inp.T, p.rd, p.rf, iv, inp.option)))
        out["gamma"].append(float(gk_gamma(S, inp.K, inp.T, p.rd, p.rf, iv)))
        out["vega"].append(float(gk_vega(S, inp.K, inp.T, p.rd, p.rf, iv)) / 100.0)
        out["theta"].append(float(gk_theta(S, inp.K, inp.T, p.rd, p.rf, iv, inp.option)) / 365.0)
        out["rho"].append(float(gk_rho(S, inp.K, inp.T, p.rd, p.rf, iv, inp.option)) / 100.0)
    out["method"] = method
    out["style"] = inp.style
    out["spot"] = float(p.spot)
    out["K"] = float(inp.K)
    out["T"] = float(inp.T)
    return out


# --------------------------------------------------------------------------- #
# Avaliação genérica de estratégias
# --------------------------------------------------------------------------- #
@app.get("/api/evaluation/strategies")
def evaluation_strategies(
    pontos: int = Query(default=strategy_eval.DEFAULT_N, ge=60, le=5040),
    mu: float = Query(default=strategy_eval.DEFAULT_MU, ge=-2.0, le=2.0),
    sigma: float = Query(default=strategy_eval.DEFAULT_SIGMA, gt=0.0, le=5.0),
):
    """Objetos-estratégia simulados (GBM, OU, Merton) com parâmetros centralizados.

    ``pontos``/``mu``/``sigma`` são configuráveis pela UI (com defaults); ``defaults``
    devolve os valores-padrão para o frontend poder oferecer "restaurar padrão".
    """
    return {
        "strategies": strategy_eval.simulate_strategies(n=pontos, mu=mu, sigma=sigma),
        "params": {"pontos": pontos, "mu": mu, "sigma": sigma},
        "defaults": {
            "pontos": strategy_eval.DEFAULT_N,
            "mu": strategy_eval.DEFAULT_MU,
            "sigma": strategy_eval.DEFAULT_SIGMA,
        },
    }


@app.get("/api/evaluation/cvm-funds")
def evaluation_cvm_funds(q: str = "", limit: int = Query(default=200, ge=1, le=1000)):
    """Fundos CVM disponíveis para busca/seleção (nova dimensão de estratégia)."""
    return {"funds": cvm_funds.list_funds(q, limit)}


@app.get("/api/evaluation/cvm-fund")
def evaluation_cvm_fund(cnpj: str):
    """Objeto-estratégia de um fundo CVM (retornos = variação % da cota)."""
    try:
        obj = cvm_funds.fund_strategy(cnpj)
    except ValidationError as e:
        # série da CVM fora do contrato do objeto-estratégia (ex.: retorno <= -100%)
        raise HTTPException(status_code=422, detail=f"fundo CVM fora do contrato: {e.errors()[0]['msg']}")
    if obj is None:
        raise HTTPException(status_code=404, detail="fundo CVM não encontrado")
    return obj


@app.get("/api/evaluation/schema")
def evaluation_schema():
    """JSON Schema do objeto-estratégia — contrato único de entrada da avaliação."""
    return strategy_json_schema()


@app.post("/api/evaluation/evaluate")
def evaluation_evaluate(obj: StrategyObject):
    """Avalia um objeto-estratégia padronizado (ver ``src/strategy_object.py``)."""
    res = strategy_eval.evaluate_strategy(to_table(obj))
    res["id"] = obj.id
    res["name"] = obj.name
    res["model"] = obj.model
    return res


# --------------------------------------------------------------------------- #
# Otimização de portfólio — comparação de algoritmos in-sample
# --------------------------------------------------------------------------- #
class OptimizeIn(BaseModel):
    metric: str = "sharpe"
    direction: str | None = None                 # None -> default da métrica
    algorithms: list[str] | None = None          # None -> todos
    seed: int = 7
    n_assets: int = Field(default=30, ge=2, le=100)
    n: int = Field(default=756, ge=60, le=2520)


@app.get("/api/portfolio-opt/catalog")
def portfolio_opt_catalog():
    """Métricas otimizáveis e algoritmos disponíveis (para popular a UI)."""
    return {
        "metrics": portfolio_opt.metrics_catalog(),
        "algorithms": portfolio_opt.algorithms_catalog(),
    }


@app.get("/api/portfolio-opt/assets")
def portfolio_opt_assets(seed: int = 7, n_assets: int = 30, n: int = 756):
    """Metadados dos ativos simulados (sem a matriz de retornos)."""
    sim = portfolio_opt.simulate_assets(seed=seed, n_assets=n_assets, n=n)
    return {"dates": sim["dates"], "assets": sim["assets"]}


@app.post("/api/portfolio-opt/optimize")
def portfolio_opt_optimize(inp: OptimizeIn):
    """Roda os algoritmos selecionados para uma métrica e compara os resultados."""
    try:
        return portfolio_opt.run_optimization(
            metric=inp.metric,
            direction=inp.direction,
            algorithms=inp.algorithms,
            seed=inp.seed,
            n_assets=inp.n_assets,
            n=inp.n,
        )
    except ValueError as e:
        raise HTTPException(status_code=400, detail=str(e))


# --------------------------------------------------------------------------- #
# Proxy de opções da Binance (market data público, sem autenticação)
# --------------------------------------------------------------------------- #
@app.get("/api/binance/options/chain")
def binance_options_chain(underlying: str = "BTCUSDT", n_expiries: int = 14, n_strikes: int = 16):
    """Cadeia de opções: por vencimento, n_strikes abaixo/acima do spot (bid/ask/mid).

    Coleta ampla por padrão (14 vencimentos × 16 strikes/lado) — o ticker da
    Binance vem inteiro numa chamada, então coletar mais opções é ~grátis.
    Ajustável via query params (?n_expiries=&n_strikes=).
    """
    try:
        return binance_data.options_chain(underlying, n_expiries, n_strikes)
    except Exception as e:  # noqa: BLE001 — repassa falha da Binance como 502
        raise HTTPException(status_code=502, detail=f"Binance EAPI: {e}")


@app.get("/api/binance/status")
def binance_status():
    """Status dos serviços da Binance (Spot, Options, System)."""
    return binance_data.service_status()


# --------------------------------------------------------------------------- #
# Pipe da Calculadora alimentado por dados REAIS da Binance (etapas 1–5)
# --------------------------------------------------------------------------- #
class BinanceSurfaceIn(BaseModel):
    underlying: str = "BTCUSDT"
    method: str = "poly"


class BinanceSimulateIn(BinanceSurfaceIn, SimModelParams):
    T: float = 0.25
    n_paths: int = 20000
    n_keep: int = 80


class BinanceDecomposeIn(BinanceSurfaceIn):
    k: float = 0.0
    T: float = 0.25


def _binance_surface(underlying: str):
    surf = binance_surface.observed_surface(underlying)
    if surf["df"].empty:
        raise HTTPException(status_code=502, detail="Binance: sem cotações de opções válidas")
    return surf


def _build_lv_binance(underlying: str, method: str):
    surf = _binance_surface(underlying)
    method = method if method in interpolation.METHODS else "poly"
    lv = LocalVolSurface.from_surface(surf["df"], method, surf["spot"], 0.0, 0.0)
    return surf, method, lv


@app.get("/api/binance/options/surface")
def binance_options_surface(underlying: str = "BTCUSDT"):
    """Etapa 2 — superfície de IV observada (inversão BS dos mids reais)."""
    try:
        surf = _binance_surface(underlying)
    except HTTPException:
        raise
    except Exception as e:  # noqa: BLE001
        raise HTTPException(status_code=502, detail=f"Binance EAPI: {e}")
    return {
        "underlying": surf["underlying"], "spot": surf["spot"],
        "ks": surf["ks"], "Ts": surf["Ts"], "z": surf["z"],
        "tenors": surf["tenors"], "points": surf["points"],
        "smile": _smile_table(
            surf["spot"], 0.0, 0.0, surf["tenors"], surf["Ts"], surf["ks"], surf["z"]
        ),
    }


@app.get("/api/binance/options/fit")
def binance_options_fit(underlying: str = "BTCUSDT", method: str = "poly"):
    """Etapa 3 — ajuste do smile + pontos de delta 10/25/50/75/90 por vencimento."""
    try:
        surf = _binance_surface(underlying)
    except HTTPException:
        raise
    except Exception as e:  # noqa: BLE001
        raise HTTPException(status_code=502, detail=f"Binance EAPI: {e}")
    method = method if method in interpolation.METHODS else "poly"
    return binance_surface.delta_grid_fit(surf, method=method)


@app.post("/api/binance/localvol/surface")
def binance_localvol_surface(inp: BinanceSurfaceIn):
    """Etapa 4 — vol local de Dupire sobre a superfície observada real."""
    try:
        surf, method, lv = _build_lv_binance(inp.underlying, inp.method)
    except HTTPException:
        raise
    except Exception as e:  # noqa: BLE001
        raise HTTPException(status_code=502, detail=f"Binance EAPI: {e}")
    kmin = min(surf["ks"]); kmax = max(surf["ks"])
    Ts = surf["Ts"]
    k_grid = np.linspace(kmin, kmax, 41)
    T_grid = np.linspace(min(Ts), max(Ts), 30)
    local = [[float(lv.local_vol(kk, TT)) for kk in k_grid] for TT in T_grid]
    implied = [[float(lv.implied_vol(kk, TT)) for kk in k_grid] for TT in T_grid]
    return {
        "method": method,
        "ks": [float(x) for x in k_grid],
        "Ts": [float(x) for x in T_grid],
        "local": local, "implied": implied,
    }


@app.post("/api/binance/localvol/decompose")
def binance_localvol_decompose(inp: BinanceDecomposeIn):
    """Etapa 4 — decomposição de Gatheral num ponto (k, T) sobre dados reais."""
    try:
        surf, method, lv = _build_lv_binance(inp.underlying, inp.method)
    except HTTPException:
        raise
    except Exception as e:  # noqa: BLE001
        raise HTTPException(status_code=502, detail=f"Binance EAPI: {e}")
    Ts = surf["Ts"]
    T_min, T_max = min(Ts), max(Ts)
    T = float(np.clip(inp.T, T_min, T_max))
    return {
        "method": method,
        "T_min": float(T_min), "T_max": float(T_max),
        **lv.local_variance_decomp(inp.k, T),
    }


@app.post("/api/binance/simulate")
def binance_simulate(inp: BinanceSimulateIn):
    """Etapa 5 — Monte Carlo sob vol local derivada dos dados reais."""
    try:
        _, method, lv = _build_lv_binance(inp.underlying, inp.method)
    except HTTPException:
        raise
    except Exception as e:  # noqa: BLE001
        raise HTTPException(status_code=502, detail=f"Binance EAPI: {e}")
    res = _run_sim_model(lv, inp, float(inp.T))
    res["method"] = method
    res["T"] = float(inp.T)
    return res
