# TradeSwift - Arquitetura de Monorepo por Dominio

## [BUILD] Estrutura (Fase 1)

```
tradeswift/
├── config/
│   ├── __init__.py
│   └── settings.py            # Configuração centralizada (paths, env vars)
│
├── quant/                      # Pillar 2: Quantitative Models
│   ├── models/
│   │   ├── options/            ← src/ (Black-Scholes, GK, SVI, SABR, LocalVol)
│   │   ├── risk/               (VaR, CVaR, drawdown) [STUB]
│   │   └── portfolio/          (Risk budgeting, allocation) [STUB]
│   ├── signals/                (Trend, momentum, indicators) [STUB]
│   └── analytics/              (Metrics, indices, viz) [STUB]
│
├── data/                       # Pillar 1-2: Data Infrastructure
│   ├── collectors/
│   │   ├── cvm/                (CVM: fundos NAV/AUM + cadastro; balanços de cia. abertas DFP/ITR)
│   │   ├── market/             (Market quotes) [STUB]
│   │   └── macro/              (CDI, IBGE, etc) [STUB]
│   ├── processors/
│   │   └── funds/              ← hedge_fund_industry/
│   ├── lake.py                 Interface ao data_lake/ (fora do git)
│   └── __init__.py
│
├── research/                   # Pillar 4: Backtesting & Research [STUB]
│   └── __init__.py
│
├── execution/                  # Pillar 5: Trading & Execution [STUB]
│   └── __init__.py
│
├── evaluation/                 # Pillar 6: Performance & Evaluation [STUB]
│   └── __init__.py
│
├── api/                        # FastAPI Application
│   ├── main.py                 Entry point (configurado)
│   └── routers/
│       ├── options.py          ← backend/main.py (endpoints de vol)
│       ├── hedge_funds.py      ← backend/hedge_funds.py
│       ├── intelligence.py     [STUB]
│       ├── research.py         [STUB]
│       ├── portfolio.py        [STUB]
│       └── execution.py        [STUB]
│
├── tests/                      Unit + integration tests [STUB]
│
├── data_lake/                  (Fora do git, criado por dados/)
├── frontend/                   Vite + React [STUB com abas dos 6 pilares]
│
├── src/ (LEGADO — será deletado na Fase 2)
├── backend/ (LEGADO — será deletado na Fase 2)
├── get_data/ (LEGADO — será deletado na Fase 2)
└── hedge_fund_industry/ (LEGADO — será deletado na Fase 2)
```

## [GEAR] Configuracao (config/settings.py)

Todos os paths são centralizados em `config/settings.py`:

```python
from pathlib import Path
from config import settings

# Uso
quant_path = settings.QUANT_DIR
data_lake_path = settings.DATA_LAKE_DIR
macroswift_path = settings.MACROSWIFT_PATH  # Configurável via env var
```

**Variáveis de ambiente:**
```bash
export MACROSWIFT_PATH=/path/to/macroswift_dev
```

## [NOTES] Regras da Arquitetura

1. **Fluxo unidirecional**
   - `quant/` nunca importa de `api/`, `data/`, `execution/`
   - `data/` nunca importa de `api/`, `execution/`
   - `api/` pode importar de tudo

2. **Separação coleta ↔ processamento**
   - `data/collectors/` = ingestion bruta apenas
   - `data/processors/` = transformação + agregação
   - Nunca misturar lógica de coleta e processamento

3. **Sem paths hardcoded**
   - Sempre usar `config.settings.PATH_NAME`
   - Facilita testes e deploys

## 🚀 Rodar a API

```bash
cd C:\Users\55219\Documents\tradeswift\PROJETOS\tradeswift

# (1) Criar venv
python -m venv venv
venv\Scripts\activate

# (2) Instalar deps
pip install -r requirements.txt

# (3) Rodar API
uvicorn api.main:app --reload --port 8001
```

## 📌 Próximas Etapas (Fase 2)

- Deletar legados: `src/`, `backend/`, `get_data/`, `hedge_fund_industry/`
- Expandir `data/collectors/macro/` para integração BCB-CDI direta
- Implementar stubs: `research/`, `execution/`, `evaluation/`
- Atualizar frontend com abas dos 6 pilares
- Adicionar testes unitários + integração
