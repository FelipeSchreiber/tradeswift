"""Camada CKAN do TradeSwift: padronização e ingestão de dados históricos.

Expõe o modelo de metadados (Frictionless/CKAN) e o pipe de ingestão que
materializa datasets no ``data_lake/ckan/``.
"""
from .schema import (
    Dataset,
    Field,
    Resource,
    fields_from_dataframe,
    frictionless_type,
    slugify,
    utcnow_iso,
)
from .pipe import CKANPipe, pipe

__all__ = [
    "Dataset",
    "Field",
    "Resource",
    "fields_from_dataframe",
    "frictionless_type",
    "slugify",
    "utcnow_iso",
    "CKANPipe",
    "pipe",
]
