"""Modelo de metadados padrão CKAN / Frictionless Data Package.

A arquitetura CKAN organiza dados em três níveis:

    Organization  →  Dataset (package)  →  Resource

Cada *dataset* descreve um conjunto lógico de dados (ex.: "Binance BTCUSDT 1d")
e agrupa um ou mais *resources* (os arquivos físicos, ex.: o CSV de candles).
Os metadados são serializados como ``datapackage.json`` no padrão Frictionless
Data — que o CKAN consome nativamente (ckanext-datapackager / DCAT).

Este módulo só define o *modelo* (dataclasses + serialização). A gravação no
data lake e o registro no catálogo ficam em :mod:`data.ckan.pipe`.
"""
from __future__ import annotations

import re
from dataclasses import dataclass, field
from datetime import datetime, timezone
from typing import Any

# Mapeamento dtype do pandas -> tipo Frictionless Table Schema.
# (chave = str(dtype).lower() ou prefixo).
_FRICTIONLESS_TYPES: list[tuple[str, str]] = [
    ("datetime", "datetime"),
    ("timedelta", "duration"),
    ("bool", "boolean"),
    ("int", "integer"),
    ("uint", "integer"),
    ("float", "number"),
    ("object", "string"),
    ("string", "string"),
    ("category", "string"),
]


def slugify(text: str) -> str:
    """Normaliza um texto para um *name* CKAN: minúsculo, ascii, hífens.

    CKAN exige names compostos só de ``[a-z0-9-_]`` (2..100 chars).
    """
    text = text.strip().lower()
    text = re.sub(r"[^a-z0-9]+", "-", text)
    text = re.sub(r"-{2,}", "-", text).strip("-")
    return text or "dataset"


def utcnow_iso() -> str:
    """Timestamp UTC ISO-8601 (precisão de segundos), usado em created/modified."""
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat()


def frictionless_type(pandas_dtype: Any) -> str:
    """Converte um dtype do pandas no tipo correspondente do Table Schema."""
    name = str(pandas_dtype).lower()
    for prefix, ftype in _FRICTIONLESS_TYPES:
        if name.startswith(prefix):
            return ftype
    return "string"


@dataclass
class Field:
    """Uma coluna do recurso tabular (Table Schema)."""

    name: str
    type: str = "string"
    description: str = ""
    format: str | None = None

    def to_dict(self) -> dict[str, Any]:
        d: dict[str, Any] = {"name": self.name, "type": self.type}
        if self.format:
            d["format"] = self.format
        if self.description:
            d["description"] = self.description
        return d


@dataclass
class Resource:
    """Um arquivo físico dentro do dataset (Tabular Data Resource).

    ``path`` é relativo ao diretório do dataset. Campos como ``bytes``, ``hash``
    e ``rowcount`` são preenchidos pelo pipe no momento da gravação.
    """

    name: str
    path: str
    format: str = "csv"
    fields: list[Field] = field(default_factory=list)
    primary_key: list[str] = field(default_factory=list)
    description: str = ""
    mediatype: str = "text/csv"
    encoding: str = "utf-8"
    bytes: int | None = None
    hash: str | None = None
    rowcount: int | None = None
    created: str = field(default_factory=utcnow_iso)
    last_modified: str = field(default_factory=utcnow_iso)

    def to_dict(self) -> dict[str, Any]:
        d: dict[str, Any] = {
            "name": self.name,
            "path": self.path,
            "format": self.format,
            "mediatype": self.mediatype,
            "encoding": self.encoding,
            "created": self.created,
            "last_modified": self.last_modified,
        }
        if self.description:
            d["description"] = self.description
        if self.bytes is not None:
            d["bytes"] = self.bytes
        if self.hash is not None:
            d["hash"] = self.hash
        if self.rowcount is not None:
            d["rowcount"] = self.rowcount
        if self.fields:
            schema: dict[str, Any] = {"fields": [f.to_dict() for f in self.fields]}
            if self.primary_key:
                schema["primaryKey"] = self.primary_key
            d["schema"] = schema
        return d


@dataclass
class Dataset:
    """Um dataset CKAN (package): metadados + lista de resources.

    ``name`` é o slug único (dentro da organização). ``owner_org`` é o slug da
    organização publicadora. ``extras`` mapeia os *extras* livres do CKAN.
    """

    name: str
    title: str
    owner_org: str
    description: str = ""
    keywords: list[str] = field(default_factory=list)
    licenses: list[dict[str, str]] = field(default_factory=list)
    sources: list[dict[str, str]] = field(default_factory=list)
    version: str = "1.0.0"
    homepage: str = ""
    extras: dict[str, Any] = field(default_factory=dict)
    resources: list[Resource] = field(default_factory=list)
    created: str = field(default_factory=utcnow_iso)
    last_modified: str = field(default_factory=utcnow_iso)

    def __post_init__(self) -> None:
        self.name = slugify(self.name)
        self.owner_org = slugify(self.owner_org)

    def to_datapackage(self) -> dict[str, Any]:
        """Serializa no formato ``datapackage.json`` (Frictionless/CKAN)."""
        d: dict[str, Any] = {
            "name": self.name,
            "title": self.title,
            "description": self.description,
            "owner_org": self.owner_org,
            "version": self.version,
            "keywords": list(self.keywords),
            "created": self.created,
            "last_modified": self.last_modified,
            "resources": [r.to_dict() for r in self.resources],
        }
        if self.homepage:
            d["homepage"] = self.homepage
        if self.licenses:
            d["licenses"] = self.licenses
        if self.sources:
            d["sources"] = self.sources
        if self.extras:
            d["extras"] = self.extras
        return d


def fields_from_dataframe(df, descriptions: dict[str, str] | None = None) -> list[Field]:
    """Infere a lista de :class:`Field` a partir dos dtypes de um DataFrame."""
    descriptions = descriptions or {}
    out: list[Field] = []
    for col in df.columns:
        out.append(
            Field(
                name=str(col),
                type=frictionless_type(df[col].dtype),
                description=descriptions.get(str(col), ""),
            )
        )
    return out
