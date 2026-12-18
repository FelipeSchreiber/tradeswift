"""Infraestrutura de dados: coleta, processamento, armazenamento.

Módulos:
  - collectors/: ingestion bruta de dados
    - cvm: dados regulatórios de fundos
    - market: cotações e dados de mercado
    - macro: macro-economistas (BCB, IBGE, ANBIMA, CDI)
  - processors/: transformação e agregação
    - funds: pipeline de hedge funds
  - lake.py: interface unificada ao data_lake/
"""
