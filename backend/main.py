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

import numpy as np
from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field

from backend import hedge_funds
from src import sabr, svi
from src.black_scholes import forward, gk_price
from src.local_vol import LocalVolSurface
from src.market_data import MarketParams, TENORS, simulate_surface

app = FastAPI(title="USDBRL Options Sandbox API", version="0.1.0")

app.add_middleware(
    CORSMiddleware,
    allow_origins=["http://localhost:5173", "http://127.0.0.1:5173"],
    allow_methods=["*"],
    allow_headers=["*"],
)

app.include_router(hedge_funds.router)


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


class PriceIn(BaseModel):
    market: MarketIn = Field(default_factory=MarketIn)
    option: str = "call"
    T: float = 0.5
    K: float = 5.40
    n_paths: int = 40000


# --------------------------------------------------------------------------- #
# Helpers
# --------------------------------------------------------------------------- #
def _params(m: MarketIn) -> MarketParams:
    return MarketParams(spot=m.spot, rd=m.rd, rf=m.rf, seed=m.seed, noise_bps=m.noise_bps)


def _tenor_T(surface, tenor: str) -> float:
    return float(surface[surface.tenor == tenor]["T"].iloc[0])


def _ordered_tenors(surface) -> list[str]:
    return sorted(surface["tenor"].unique(), key=lambda t: TENORS.get(t, 0))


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
def interpolation(inp: InterpIn):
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

    svi_p, svi_rmse = svi.fit_slice(k, iv, T)
    sabr_p, sabr_rmse = sabr.fit_slice(F, K, iv, T, beta=inp.beta)

    k_fine = np.linspace(float(k.min()) - 0.02, float(k.max()) + 0.02, 160)
    iv_svi = svi.implied_vol(k_fine, T, svi_p)
    iv_sabr = sabr.sabr_vol(F, F * np.exp(k_fine), T, sabr_p)

    # superficie SVI completa
    svi_all = svi.fit_surface(df)
    k_grid = np.linspace(-0.25, 0.25, 50)
    T_by = {t: _tenor_T(df, t) for t in tenors}
    z_svi = [[float(v) for v in svi.implied_vol(k_grid, T_by[t], svi_all[t])] for t in tenors]

    return {
        "tenor": tenor,
        "T": T,
        "F": F,
        "market": [{"k": float(a), "iv": float(b)} for a, b in zip(k, iv)],
        "svi": {
            "params": {
                "a": svi_p.a, "b": svi_p.b, "rho": svi_p.rho,
                "m": svi_p.m, "sigma": svi_p.sigma,
            },
            "rmse": svi_rmse,
            "curve": [{"k": float(a), "iv": float(b)} for a, b in zip(k_fine, iv_svi)],
        },
        "sabr": {
            "params": {
                "alpha": sabr_p.alpha, "beta": sabr_p.beta,
                "rho": sabr_p.rho, "nu": sabr_p.nu,
            },
            "rmse": sabr_rmse,
            "curve": [{"k": float(a), "iv": float(b)} for a, b in zip(k_fine, iv_sabr)],
        },
        "surface": {
            "ks": [float(x) for x in k_grid],
            "Ts": [T_by[t] for t in tenors],
            "z": z_svi,
        },
        "tenors": tenors,
    }


def _build_lv(m: MarketIn):
    p = _params(m)
    df = simulate_surface(p)
    svi_all = svi.fit_surface(df)
    tenor_to_T = {t: _tenor_T(df, t) for t in svi_all}
    lv = LocalVolSurface(svi_all, tenor_to_T, p.spot, p.rd, p.rf)
    return p, df, tenor_to_T, lv


@app.post("/api/localvol/surface")
def localvol_surface(m: MarketIn):
    _, _, tenor_to_T, lv = _build_lv(m)
    k_grid = np.linspace(-0.22, 0.22, 45)
    T_grid = np.linspace(min(tenor_to_T.values()), max(tenor_to_T.values()), 35)
    local = [[float(lv.local_vol(kk, TT)) for kk in k_grid] for TT in T_grid]
    implied = [[float(lv.implied_vol(kk, TT)) for kk in k_grid] for TT in T_grid]
    return {
        "ks": [float(x) for x in k_grid],
        "Ts": [float(x) for x in T_grid],
        "local": local,
        "implied": implied,
    }


@app.post("/api/localvol/price")
def localvol_price(inp: PriceIn):
    p, _, _, lv = _build_lv(inp.market)
    Fsel = forward(p.spot, p.rd, p.rf, inp.T)
    k_sel = float(np.log(inp.K / Fsel))
    iv_sel = float(lv.implied_vol(k_sel, inp.T))
    bs = float(gk_price(p.spot, inp.K, inp.T, p.rd, p.rf, iv_sel, inp.option))
    res = lv.mc_price(inp.K, inp.T, option=inp.option, n_paths=int(inp.n_paths))
    return {
        "price": res["price"],
        "stderr": res["stderr"],
        "bs": bs,
        "iv": iv_sel,
        "F": float(Fsel),
        "k": k_sel,
        "local_vol": float(lv.local_vol(k_sel, inp.T)),
        "diff": res["price"] - bs,
    }
