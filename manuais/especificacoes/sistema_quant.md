# Sistema Quant — Especificação do Framework

> Especificação de **design** do framework quant que sustenta o pipe de estratégias,
> portfólios e ativos. Este documento formaliza uma abstração que **já existe de forma
> implícita** no código; a implementação (backend + frontend) é descrita como roadmap na
> seção 7. Nenhuma decisão aqui inventa peça nova sem reaproveitar o que já está pronto.

---

## 1. Contexto e objetivo

Estamos num sistema de finanças quantitativas. O objeto que **padroniza** é a **Estratégia**:
um objeto composto por componentes que o definem. O componente mais importante é uma **tabela de
retornos** (duas colunas: `date` e `return`) — a partir dela derivam-se todos os gráficos, tabelas
e métricas do pipe.

O framework padroniza o caminho de qualquer origem de retorno até a visualização:

1. **Fonte X** — pode ser fundo CVM, retorno de ativo, backtest de estratégia, retorno de
   portfólio, ou o retorno de qualquer coisa.
2. **Adaptador** (classe e objeto) — converte a fonte na tabela de retornos canônica / no objeto
   Estratégia.
3. **Componente de visualização de PnL** — gráficos e tabelas padronizados, com um seletor
   hierárquico de fonte.

O objetivo do design é que **adicionar uma nova fonte seja plug-and-play**: basta registrar um novo
adaptador, sem editar a lógica do seletor nem a engine de métricas.

---

## 2. Conceitos centrais

### 2.1 Tabela de retornos (componente canônico)

Duas colunas — `date` e `return` (retorno diário simples) — ordenadas por data. É a base de **todas**
as contas do pipe. A convenção já é usada em dois lugares:

- **Objeto Python:** `Portfolio.data` com colunas `["date", "returns"]`
  (`lib/strategy_and_portfolio_obj.py`).
- **Payload de API:** `returns: [{ "date": "YYYY-MM-DD", "return": <float> }, ...]`.

### 2.2 Objeto Estratégia

A Estratégia recebe componentes; o principal é a tabela de retornos. Mapeia diretamente para os
dataclasses existentes (`lib/strategy_and_portfolio_obj.py`):

- `Portfolio(name, data, metadata)` — carrega a tabela de retornos e valida a presença de
  `date`/`returns`; já expõe `cumulative_returns()`.
- `Strategy(name, asset, indicator, portfolio, params, signals_df)` — empacota o `Portfolio` com
  metadados e, quando houver, a tabela de sinais que originou os retornos.

### 2.3 Fonte (Source)

A origem dos retornos. Exemplos: **fundos CVM**, **dados simulados**, **retorno de ativo**,
**backtest de estratégia**, **retorno de portfólio**. Toda fonte é **hierárquica**:

- **Nível 1** = a própria fonte (ex.: "Fundos CVM", "Dados Simulados").
- **Níveis 2+** = navegação interna da fonte (ex.: o fundo CVM específico; o modelo do dado
  simulado — GBM/OU/Merton).

### 2.4 Adaptador (classe + objeto)

Contrato base que converte uma **seleção** dentro de uma fonte na tabela de retornos / objeto
Estratégia. Interface proposta (`SourceAdapter`):

```python
class SourceAdapter(Protocol):
    key: str      # identificador estável da fonte (nível 1). ex.: "cvm", "sim"
    label: str    # rótulo exibido no seletor. ex.: "Fundos CVM"

    def tree(self, path: list[str] | None = None, q: str = "") -> list[Node]:
        """Opções dos níveis 2+ para uma posição na hierarquia.
        `q` habilita busca lazy (ex.: dezenas/centenas de fundos CVM)."""

    def load(self, selection: list[str]) -> Strategy:
        """Resolve a seleção completa em um objeto Estratégia
        (Portfolio com a tabela de retornos canônica)."""
```

- `Node` = `{ id, label, is_leaf, has_children }` — descreve um item de um nível do seletor.
- Um **registry** central mantém o mapa `key -> SourceAdapter`. O seletor (nível 1) e os endpoints
  são alimentados por ele: **nova fonte = registrar um novo adaptador**, nada mais.

> Hoje `simulate_strategies` (`src/strategy_eval.py`) e `fund_strategy`/`list_funds`
> (`src/cvm_funds.py`) já são **adaptadores implícitos** — ambos emitem o mesmo shape
> `{id, name, model, description, params, returns:[{date, return}]}`. A formalização apenas extrai
> esse contrato comum para uma classe + registry.

---

## 3. Arquitetura (fluxo)

```
  ┌──────────┐    ┌────────────┐    ┌──────────────────┐    ┌─────────────┐    ┌───────────────────────┐
  │ Fonte X  │ →  │ Adaptador  │ →  │ Tabela de        │ →  │ Objeto      │ →  │ Componente de         │
  │ (CVM,    │    │ (classe +  │    │ retornos         │    │ Estratégia  │    │ Visualização de PnL   │
  │  Sim, …) │    │  objeto)   │    │ (date, return)   │    │ (Strategy)  │    │ (gráficos + tabelas)  │
  └──────────┘    └────────────┘    └──────────────────┘    └─────────────┘    └───────────────────────┘
        ▲                                                                                  │
        └──────────────── seletor em cascata (nível 1 = fonte; níveis 2+ = navegação) ─────┘
```

A engine de cálculo (`src/strategy_eval.py`) é **totalmente genérica**: recebe a tabela de retornos
e devolve equity, drawdown, distribuição e métricas — independente de qual adaptador a produziu.

---

## 4. Componente de visualização de PnL

### 4.1 Seletor em cascata (data-driven)

- **Nível 1:** lista de fontes vinda do registry (`GET /api/quant/sources`).
- **Níveis 2+:** navegação específica da fonte (`.../tree`), renderizada dinamicamente — sem
  `if/else` por fonte. Substitui o atual `slot.source === 'sim' ? … : cvm` de `Avaliacao.jsx`.
- Suporta busca lazy nos níveis com muitos itens (ex.: fundos CVM).

Exemplos de caminho de seleção: `["cvm", "<CNPJ>"]`, `["sim", "gbm"]`.

### 4.2 Visualizações canônicas (padrão do spec, extensíveis)

Conjunto **canônico** que todo relatório de PnL exibe:

| # | Item | Definição | Fonte de cálculo (reuso) |
|---|------|-----------|--------------------------|
| Gráfico 1 | **Retorno Acumulado (base 100)** | `100 · ∏(1 + rᵢ)` | `equity_curve` × 100 (`src/strategy_eval.py`) |
| Gráfico 2 | **Drawdown** | `Eₜ / max(E≤ₜ) − 1` | `drawdown_series` |
| Tabela 1 | **Sharpe por ano + coluna Total** | Sharpe (rf=0) por recorte anual e da amostra inteira | `metrics_by_period(by="year")` (já traz a linha `Total`) |

**Extensões opcionais** (mesma engine, colunas/painéis adicionais): Sortino, Calmar, VaR/CVaR, Max
Drawdown, distribuição dos retornos — todas já disponíveis em `compute_metrics` /
`evaluate_strategy`.

> Observação: o `Avaliacao.jsx` atual plota o equity em **base 1.0**; o padrão do framework é
> **base 100** (multiplicar a série por 100 e rotular o eixo de acordo).

---

## 5. Contrato de dados / API (proposto)

**Shape do objeto-estratégia** (já em uso):

```json
{
  "id": "cvm:09.412.694/0001-49",
  "name": "Fundo Exemplo FIM",
  "model": "Fundo CVM",
  "description": "Retornos diários da cota reportada à CVM.",
  "params": {},
  "returns": [ { "date": "2022-09-22", "return": 0.00123 } ]
}
```

**Endpoints genéricos** que generalizam os `/api/evaluation/*` atuais:

| Método | Rota | Papel |
|--------|------|-------|
| `GET`  | `/api/quant/sources` | Fontes (nível 1) + metadados de hierarquia. Alimenta o nível 1 do seletor. |
| `GET`  | `/api/quant/sources/{key}/tree?path=…&q=…` | Opções dos níveis 2+ (lazy/buscável). |
| `POST` | `/api/quant/pnl` | Recebe a tabela de retornos (ou um `selection`) e devolve `equity` (base 100), `drawdown` e `sharpe` por ano/total. Reusa `evaluate_strategy`. |

Compatibilidade: os endpoints `/api/evaluation/{strategies,cvm-funds,cvm-fund,evaluate}` continuam
válidos e podem ser reescritos como casos particulares dos genéricos acima.

---

## 6. Mapeamento sobre o código atual (o que reusar)

| Peça do spec | Código existente (reusar) |
|---|---|
| Tabela de retornos canônica | `lib/strategy_and_portfolio_obj.py` (`Portfolio.data`) |
| Objeto Estratégia | `Strategy` / `Portfolio` (mesmo arquivo) |
| Retorno acumulado / drawdown / Sharpe por ano | `src/strategy_eval.py` (`equity_curve`, `drawdown_series`, `metrics_by_period`, `evaluate_strategy`) |
| Adaptador CVM (implícito) | `src/cvm_funds.py` (`list_funds`, `fund_strategy`) |
| Adaptador Simulação (implícito) | `src/strategy_eval.py` (`simulate_strategies`) |
| Endpoints atuais | `backend/main.py` — `/api/evaluation/{strategies,cvm-funds,cvm-fund,evaluate}` |
| Componente de viz + seletor em cascata | `frontend/src/components/Avaliacao.jsx` (+ `Plot.jsx`) |

---

## 7. Roadmap de implementação (follow-up)

Fora do escopo deste documento (que é só o design). Sequência sugerida:

1. **Backend — abstração:** definir `SourceAdapter` (ABC/Protocol) + `registry`; reembrulhar
   `cvm_funds` e `simulate_strategies` como adaptadores concretos que implementam `tree()`/`load()`.
2. **Backend — API genérica:** expor `/api/quant/sources`, `/api/quant/sources/{key}/tree` e
   `/api/quant/pnl` (reusando `evaluate_strategy`); manter os `/api/evaluation/*` como casos
   particulares.
3. **Frontend — seletor data-driven:** refatorar `Avaliacao.jsx` para montar o seletor em cascata a
   partir do registry (nível 1) e de `tree()` (níveis 2+), removendo o `if sim/cvm` hardcoded.
4. **Frontend — viz canônica:** Retorno Acumulado em **base 100**; Drawdown; tabela de Sharpe por
   ano + Total; métricas extras como colunas/painéis opcionais.
5. **Novas fontes:** retorno de ativo, backtest de estratégia, retorno de portfólio — cada uma é
   apenas **um novo adaptador registrado**, sem tocar em seletor, API genérica ou engine de métricas.
