"""Sinais quantitativos, organizados por laboratorios.

Cada laboratorio e uma area tematica que agrupa projetos/experimentos:

- `laboratorio_allocation/` -> alocacao de portfolio (equal_weight, markowitz,
  risk_parity) sobre objetos `Strategy`.
- `laboratorio_opcoes/`     -> estrategias e sinais de opcoes, reusando os
  modelos de precificacao de `quant/models/options/`.

Ver `ORGANIZACAO.md` na raiz do repo para a convencao completa.
"""
