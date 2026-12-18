"""API FastAPI do TradeSwift - Sandbox de opções USDBRL.

Endpoints (todos stateless: os parâmetros de mercado vão no corpo e a
superfície simulada é reconstruída deterministicamente pela seed):

    POST /api/surface             → superfície de vol implícita simulada
    POST /api/interpolation       → ajuste SVI + SABR de um slice + superfície
    POST /api/localvol/surface    → superfície de vol local (Gatheral)
    POST /api/localvol/price      → preço Monte Carlo (LV) vs Black-Scholes
    GET  /api/hedge-funds/*       → dados de hedge funds

Rodar (a partir da raiz do repo):
    uvicorn api.main:app --reload --port 8001
"""
from __future__ import annotations

from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware

from api.routers import (
    data_catalog,
    execution,
    hedge_funds,
    intelligence,
    options,
    portfolio,
    research,
)

app = FastAPI(title="TradeSwift USDBRL Options API", version="0.1.0")

app.add_middleware(
    CORSMiddleware,
    allow_origins=["http://localhost:5173", "http://127.0.0.1:5173"],
    allow_methods=["*"],
    allow_headers=["*"],
)

app.include_router(data_catalog.router)
app.include_router(options.router)
app.include_router(hedge_funds.router)
app.include_router(intelligence.router)
app.include_router(research.router)
app.include_router(portfolio.router)
app.include_router(execution.router)


@app.get("/api/health")
def health():
    return {"status": "ok"}
