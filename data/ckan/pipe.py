"""Pipe de ingestão padronizado CKAN.

Recebe um ``DataFrame`` + metadados e o materializa no data lake seguindo a
arquitetura CKAN. Layout no disco::

    data_lake/ckan/
    ├── catalog.json                      # índice global de todos os datasets
    └── <owner_org>/
        └── <dataset_name>/
            ├── datapackage.json          # metadados do dataset (Frictionless)
            └── <resource_name>.csv       # dados físicos

O fluxo é idempotente por *resource*: reingerir o mesmo recurso reescreve o CSV
e atualiza o descritor (``last_modified``, ``hash``, ``bytes``, ``rowcount``),
sem duplicar entradas no datapackage nem no catálogo.

Uso típico::

    from data.ckan import CKANPipe, Dataset, Resource, fields_from_dataframe

    pipe = CKANPipe()
    ds = Dataset(name="binance-btcusdt-1d", title="...", owner_org="binance")
    res = Resource(name="btcusdt-1d", path="btcusdt-1d.csv",
                   fields=fields_from_dataframe(df), primary_key=["open_time"])
    pipe.ingest(df, ds, res)
"""
from __future__ import annotations

import hashlib
import json
from pathlib import Path
from typing import Any

import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))

import pandas as pd

from config import settings

from .schema import Dataset, Resource, utcnow_iso


class CKANPipe:
    """Ingestor que materializa datasets/recursos no data lake estilo CKAN."""

    def __init__(self, root: Path | None = None):
        self.root: Path = Path(root) if root else settings.CKAN_DIR
        self.root.mkdir(parents=True, exist_ok=True)
        self.catalog_path = self.root / "catalog.json"

    # ------------------------------------------------------------------ paths
    def dataset_dir(self, owner_org: str, name: str) -> Path:
        return self.root / owner_org / name

    # --------------------------------------------------------------- ingestão
    def ingest(
        self, df: pd.DataFrame, dataset: Dataset, resource: Resource
    ) -> Path:
        """Grava ``df`` como recurso de ``dataset`` e atualiza descritores.

        Retorna o caminho do ``datapackage.json`` do dataset.
        """
        ds_dir = self.dataset_dir(dataset.owner_org, dataset.name)
        ds_dir.mkdir(parents=True, exist_ok=True)

        # 1) escreve o arquivo físico do recurso
        data_path = ds_dir / resource.path
        if resource.format == "csv":
            df.to_csv(data_path, index=False, encoding=resource.encoding)
        elif resource.format == "parquet":
            df.to_parquet(data_path, index=False)
        elif resource.format in ("json", "ndjson"):
            df.to_json(data_path, orient="records", date_format="iso")
        else:
            raise ValueError(f"Formato de recurso não suportado: {resource.format}")

        # 2) preenche estatísticas físicas do recurso
        raw = data_path.read_bytes()
        resource.bytes = len(raw)
        resource.hash = "sha256:" + hashlib.sha256(raw).hexdigest()
        resource.rowcount = int(len(df))
        resource.last_modified = utcnow_iso()

        # 3) faz o merge do recurso no dataset (upsert por name)
        dataset.last_modified = utcnow_iso()
        dataset.resources = [r for r in dataset.resources if r.name != resource.name]
        dataset.resources.append(resource)

        # 4) grava o datapackage.json
        dp_path = ds_dir / "datapackage.json"
        dp_path.write_text(
            json.dumps(dataset.to_datapackage(), indent=2, ensure_ascii=False),
            encoding="utf-8",
        )

        # 5) atualiza o catálogo global
        self._register(dataset, ds_dir)
        return dp_path

    # ---------------------------------------------------------------- leitura
    def read_resource(
        self, owner_org: str, dataset_name: str, resource_name: str
    ) -> pd.DataFrame:
        """Carrega um recurso de volta como DataFrame a partir do descritor."""
        dp = self.load_datapackage(owner_org, dataset_name)
        res = next(
            (r for r in dp["resources"] if r["name"] == resource_name), None
        )
        if res is None:
            raise KeyError(
                f"Recurso '{resource_name}' não existe em "
                f"{owner_org}/{dataset_name}"
            )
        path = self.dataset_dir(owner_org, dataset_name) / res["path"]
        fmt = res.get("format", "csv")
        if fmt == "csv":
            return pd.read_csv(path)
        if fmt == "parquet":
            return pd.read_parquet(path)
        if fmt in ("json", "ndjson"):
            return pd.read_json(path)
        raise ValueError(f"Formato não suportado para leitura: {fmt}")

    def load_datapackage(self, owner_org: str, dataset_name: str) -> dict[str, Any]:
        dp_path = self.dataset_dir(owner_org, dataset_name) / "datapackage.json"
        if not dp_path.exists():
            raise FileNotFoundError(f"datapackage.json não encontrado: {dp_path}")
        return json.loads(dp_path.read_text(encoding="utf-8"))

    # --------------------------------------------------------------- catálogo
    def load_catalog(self) -> dict[str, Any]:
        if self.catalog_path.exists():
            return json.loads(self.catalog_path.read_text(encoding="utf-8"))
        return {"updated": None, "datasets": []}

    def _register(self, dataset: Dataset, ds_dir: Path) -> None:
        """Upsert do dataset no catalog.json (chave = owner_org/name)."""
        catalog = self.load_catalog()
        key = f"{dataset.owner_org}/{dataset.name}"
        entry = {
            "id": key,
            "name": dataset.name,
            "title": dataset.title,
            "owner_org": dataset.owner_org,
            "version": dataset.version,
            "keywords": list(dataset.keywords),
            "path": str(ds_dir.relative_to(self.root)).replace("\\", "/"),
            "resources": [r.name for r in dataset.resources],
            "last_modified": dataset.last_modified,
        }
        catalog["datasets"] = [
            d for d in catalog.get("datasets", []) if d.get("id") != key
        ]
        catalog["datasets"].append(entry)
        catalog["datasets"].sort(key=lambda d: d["id"])
        catalog["updated"] = utcnow_iso()
        self.catalog_path.write_text(
            json.dumps(catalog, indent=2, ensure_ascii=False), encoding="utf-8"
        )


# instância padrão de conveniência
pipe = CKANPipe()
