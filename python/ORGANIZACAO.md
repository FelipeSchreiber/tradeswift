# Organização do Repositório TradeSwift

Este documento descreve **como o repositório está organizado** e, em especial, a
convenção de **laboratórios** dentro de `quant/signals/`. Para a arquitetura de
monorepo por domínio (os 6 pilares), veja [`ARCHITECTURE.md`](ARCHITECTURE.md).

## Visão geral das pastas

| Pasta | Papel |
|-------|-------|
| `quant/` | Modelos quantitativos, sinais e analytics |
| `quant/models/` | Modelos-base reutilizáveis (`options/`, `risk/`, `portfolio/`) |
| `quant/signals/` | **Sinais e estratégias, organizados por laboratórios** |
| `quant/analytics/` | Métricas, índices e visualização |
| `data/` | Coleta (`collectors/`) e processamento (`processors/`) de dados |
| `api/` | Aplicação FastAPI (`routers/`) |
| `frontend/` | App Vite + React |
| `lib/` | Objetos compartilhados (ex.: `Strategy`, `Portfolio`) |
| `research/`, `execution/`, `evaluation/` | Pilares de pesquisa, execução e avaliação |

## Convenção de laboratórios (`quant/signals/`)

Os projetos de sinais/estratégias são agrupados em **laboratórios** — pastas
temáticas, cada uma reunindo os projetos daquele assunto. Isso mantém cada
experimento isolado e fácil de achar.

```
quant/signals/
├── __init__.py
├── laboratorio_allocation/        # Alocação de portfólio
│   ├── __init__.py
│   ├── README.md
│   └── allocation/                # projeto: alocadores long-only
│       ├── allocation.py          #   equal_weight, markowitz, risk_parity
│       ├── simulate.py            #   estratégias sintéticas (reuso do PnL)
│       ├── __init__.py
│       └── __main__.py            #   demo: python -m quant.signals.laboratorio_allocation.allocation
│
└── laboratorio_opcoes/            # Estratégias e sinais de opções
    ├── __init__.py
    └── README.md                  # reusa modelos de quant/models/options/
```

### Regras
1. **Um laboratório = um tema.** Ex.: `laboratorio_allocation`,
   `laboratorio_opcoes`. Nomes em `snake_case`, prefixo `laboratorio_`.
2. **Um projeto = uma subpasta** dentro do laboratório, com seu próprio
   `__init__.py`. Ex.: `laboratorio_allocation/allocation/`.
3. **Precificação vs. estratégia.** Modelos-base (Black-Scholes, SVI, SABR,
   LocalVol) ficam em `quant/models/options/` porque são infra compartilhada
   (usados também pela API). O `laboratorio_opcoes/` contém apenas a **lógica de
   estratégia/sinal**, importando esses modelos.
4. **Cada laboratório tem um `README.md`** listando seus projetos e como rodá-los.

### Laboratórios atuais

- **`laboratorio_allocation/`** — combinação de N estratégias num portfólio via
  vetores de peso long-only. Ver
  [`quant/signals/laboratorio_allocation/README.md`](quant/signals/laboratorio_allocation/README.md).
- **`laboratorio_opcoes/`** — estratégias e sinais sobre opções, reusando os
  modelos de `quant/models/options/`. Ver
  [`quant/signals/laboratorio_opcoes/README.md`](quant/signals/laboratorio_opcoes/README.md).

### Adicionando um novo laboratório
1. Crie `quant/signals/laboratorio_<tema>/` com `__init__.py` e `README.md`.
2. Adicione os projetos como subpastas.
3. Registre o laboratório na tabela acima e no docstring de
   `quant/signals/__init__.py`.
