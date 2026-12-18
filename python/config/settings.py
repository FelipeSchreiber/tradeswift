"""Configuração centralizada de paths e variáveis do TradeSwift."""
from __future__ import annotations

import os
from pathlib import Path

# Root do projeto
PROJECT_ROOT = Path(__file__).parent.parent

# Pilares da arquitetura
QUANT_DIR = PROJECT_ROOT / "quant"
DATA_DIR = PROJECT_ROOT / "data"
RESEARCH_DIR = PROJECT_ROOT / "research"
EXECUTION_DIR = PROJECT_ROOT / "execution"
EVALUATION_DIR = PROJECT_ROOT / "evaluation"
API_DIR = PROJECT_ROOT / "api"

# Data lake (fora do git)
DATA_LAKE_DIR = PROJECT_ROOT / "data_lake"
DATA_LAKE_DIR.mkdir(exist_ok=True)

# Catálogo CKAN dentro do data lake: organizações → datasets → recursos.
# Cada dataset carrega um datapackage.json (padrão Frictionless/CKAN) e um
# catalog.json global indexa todos os datasets ingeridos.
CKAN_DIR = DATA_LAKE_DIR / "ckan"

# Composição do Ibovespa: snapshots em composition/ibov_decomposition_AAAA_MM_DD.csv
# e o mapa ticker → companhia CVM em processed/.
IBOV_DIR = DATA_LAKE_DIR / "b3" / "ibov"

# Dependências externas (com defaults)
MACROSWIFT_PATH = Path(
    os.getenv(
        "MACROSWIFT_PATH",
        PROJECT_ROOT.parent.parent / "macroswift" / "PROJETOS" / "one_repo" / "macroswift_dev"
    )
)

# Validação
if not QUANT_DIR.exists():
    raise FileNotFoundError(f"quant/ não encontrado em {QUANT_DIR}")
if not DATA_DIR.exists():
    raise FileNotFoundError(f"data/ não encontrado em {DATA_DIR}")

__all__ = [
    "PROJECT_ROOT",
    "QUANT_DIR",
    "DATA_DIR",
    "RESEARCH_DIR",
    "EXECUTION_DIR",
    "EVALUATION_DIR",
    "API_DIR",
    "DATA_LAKE_DIR",
    "CKAN_DIR",
    "IBOV_DIR",
    "MACROSWIFT_PATH",
]
