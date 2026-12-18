"""Laboratorio de Opcoes.

Espaco para projetos e experimentos com *opcoes*: estrategias, sinais e estudos
que consomem os modelos de precificacao/superficie de volatilidade.

Os modelos-base (Black-Scholes, GK, SVI, SABR, LocalVol) vivem em
`quant/models/options/` (infra usada tambem pela API) e sao importados aqui:

    from quant.models.options.black_scholes import gk_price
    from quant.models.options import sabr, svi

Novos projetos de opcoes devem entrar como subpastas aqui.
"""
