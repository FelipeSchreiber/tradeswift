# tradeswift — Sandbox de Opcoes USDBRL

Ambiente de estudo/prototipagem para precificacao de opcoes europeias de
cambio **USDBRL** a partir de uma superficie de volatilidade **simulada**.

Arquitetura **front + back desacoplados**:
- **Backend** — FastAPI (Python), reaproveita os modelos de `src/` e expoe REST.
- **Frontend** — Vite + React, consome a API e renderiza com Plotly.

[WARN] Todos os dados sao ficticios. Nao e fonte de precos de mercado.

## Telas (abas do frontend)

1. **Insumos** — parametros de mercado (spot, juros BRL/USD) e a superficie de
   vol implicita simulada (superficie 3D + matriz tenor×k + term structure ATM).
2. **Interpolacao (SVI / SABR)** — ajuste das duas parametrizacoes de smile,
   slice a slice, com erro de ajuste (RMSE) e comparacao visual.
3. **Local Volatility (Gatheral)** — variancia local de Dupire derivada da
   superficie SVI pela formula de Gatheral, e preco por Monte Carlo comparado
   ao Black-Scholes (Garman-Kohlhagen).

## Estrutura

```
backend/
  main.py                    # API FastAPI (endpoints /api/*)
src/
  black_scholes.py           # Garman-Kohlhagen (FX) + vol implicita
  market_data.py             # superficie SIMULADA
  svi.py                     # SVI raw (Gatheral)
  sabr.py                    # SABR (Hagan 2002)
  local_vol.py               # vol local de Gatheral + pricer Monte Carlo
frontend/
  index.html
  vite.config.js             # proxy /api -> http://127.0.0.1:8001
  src/
    App.jsx                  # layout + navegacao por abas
    api.js                   # cliente REST
    components/              # Insumos / Interpolacao / LocalVol / Plot / MarketControls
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

| Metodo | Rota                     | Descricao                                    |
|--------|--------------------------|----------------------------------------------|
| POST   | `/api/surface`           | superficie de vol implicita simulada         |
| POST   | `/api/interpolation`     | ajuste SVI + SABR de um slice + superficie   |
| POST   | `/api/localvol/surface`  | superficie de vol local (Gatheral)           |
| POST   | `/api/localvol/price`    | preco Monte Carlo (LV) vs Black-Scholes      |
| GET    | `/api/defaults`          | parametros de mercado padrao e tenores       |

## Modelos

- **Garman-Kohlhagen**: forward `F = S·exp((rd−rf)·T)`; preco vanilla de FX.
- **SVI raw**: `w(k) = a + b(ρ(k−m) + √((k−m)²+σ²))`, com `w = σ²·T`, `k = ln(K/F)`.
- **SABR**: aproximacao lognormal de Hagan (β fixo; ajusta α, ρ, ν).
- **Local Volatility (Gatheral)**: variancia local de Dupire em log-moneyness
  derivada de `w(k,T)`, e simulacao de Monte Carlo do log-spot sob `σ_LV(S,t)`:
```
σ_LV² = ∂T w / [ 1 − (k/w)∂k w + ¼(−¼ − 1/w + k²/w²)(∂k w)² + ½ ∂kk w ]
```
