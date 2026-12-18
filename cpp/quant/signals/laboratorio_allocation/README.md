# Laboratório de Allocation

Projetos e experimentos de **alocação de portfólio**: dado um conjunto de N
estratégias/ativos, produzir um vetor de pesos que os combina num único
portfólio.

## Projetos

### `allocation/`
Alocadores **long-only** (peso ≥ 0, soma 1) sobre objetos `Strategy`:

- `equal_weight` — 1/N (diversificação ingênua)
- `markowitz` — mean-variance (máxima Sharpe long-only, SLSQP)
- `risk_parity` — equal risk contribution

Inclui `simulate.py`, que reusa o simulador de estratégias do dashboard de PnL
(`src.strategy_eval`) para gerar estratégias sintéticas de estudo.

**Demo:**
```bash
python -m quant.signals.laboratorio_allocation.allocation
```

## Como adicionar um novo projeto
Crie uma nova subpasta aqui (ex.: `hierarchical_risk_parity/`) com seu próprio
`__init__.py`. Reuse os objetos `Strategy`/`Portfolio` de
`lib.strategy_and_portfolio_obj`.
