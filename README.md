# tradeswift — Java 21 / Quarkus rewrite

> **Work in progress:** the original Python source has been removed from this
> branch, and the Java rewrite is not implemented yet. This branch is not
> runnable. The description below is historical; the working reference remains
> on the `main` branch.

## Original application reference

Ambiente de estudo/prototipagem para precificação de opções europeias de
câmbio **USDBRL** a partir de uma superfície de volatilidade **simulada**.

Arquitetura **front + back desacoplados**:
- **Backend** — FastAPI (Python), reaproveita os modelos de `src/` e expõe REST.
- **Frontend** — Vite + React, consome a API e renderiza com Plotly.

[WARN] Todos os dados são fictícios. Não é fonte de preços de mercado.

## Telas (abas do frontend)

1. **Insumos** — parâmetros de mercado (spot, juros BRL/USD) e a superfície de
   vol implícita simulada (superfície 3D + matriz tenor×k + term structure ATM).
2. **Interpolação (SVI / SABR)** — ajuste das duas parametrizações de smile,
   slice a slice, com erro de ajuste (RMSE) e comparação visual.
3. **Local Volatility (Gatheral)** — variância local de Dupire derivada da
   superfície SVI pela fórmula de Gatheral, e preço por Monte Carlo comparado
   ao Black-Scholes (Garman-Kohlhagen).

## Estrutura

```
backend/
  main.py                    # API FastAPI (endpoints /api/*)
src/
  black_scholes.py           # Garman-Kohlhagen (FX) + vol implícita
  market_data.py             # superfície SIMULADA
  svi.py                     # SVI raw (Gatheral)
  sabr.py                    # SABR (Hagan 2002)
  local_vol.py               # vol local de Gatheral + pricer Monte Carlo
frontend/
  index.html
  vite.config.js             # proxy /api -> http://127.0.0.1:8001
  src/
    App.jsx                  # layout + navegação por abas
    api.js                   # cliente REST
    components/              # Insumos / Interpolação / LocalVol / Plot / MarketControls
```

## Como rodar

**1) Backend** (a partir da raiz do repo):
```powershell
pip install -r requirements.txt
uvicorn backend.main:app --reload --port 8001
```
ou duplo clique em `run-api.bat`.

**2) Frontend** (em outra janela):
```powershell
cd frontend
npm install
npm run dev
```
ou duplo clique em `run-frontend.bat`. Abra **http://localhost:5173**.

A API tem docs interativas em **http://127.0.0.1:8001/docs**.

## Endpoints

| Método | Rota                     | Descrição                                     |
|--------|--------------------------|------------------------------------------------|
| POST   | `/api/surface`           | superfície de vol implícita simulada           |
| POST   | `/api/interpolation`     | ajuste SVI + SABR de um slice + superfície     |
| POST   | `/api/localvol/surface`  | superfície de vol local (Gatheral)              |
| POST   | `/api/localvol/price`    | preço Monte Carlo (LV) vs Black-Scholes        |
| GET    | `/api/defaults`          | parâmetros de mercado padrão e tenores          |

## Modelos

- **Garman-Kohlhagen**: forward `F = S·exp((rd−rf)·T)`; preço vanilla de FX.
- **SVI raw**: `w(k) = a + b(ρ(k−m) + √((k−m)²+σ²))`, com `w = σ²·T`, `k = ln(K/F)`.
- **SABR**: aproximação lognormal de Hagan (β fixo; ajusta α, ρ, ν).
- **Local Volatility (Gatheral)**: variância local de Dupire em log-moneyness
  derivada de `w(k,T)`, e simulação de Monte Carlo do log-spot sob `σ_LV(S,t)`:
```
σ_LV² = ∂T w / [ 1 − (k/w)∂k w + ¼(−¼ − 1/w + k²/w²)(∂k w)² + ½ ∂kk w ]
```