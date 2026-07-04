"""Router FastAPI para o catálogo CKAN do data lake (Get Data → pipe de dados).

Expõe o catálogo padronizado materializado por :mod:`data.ckan` para o
dashboard do front:

    GET  /api/data/catalog                              → índice global (orgs/datasets)
    GET  /api/data/dataset/{org}/{name}                 → datapackage.json completo
    GET  /api/data/dataset/{org}/{name}/resource/{res}/preview → primeiras linhas
    POST /api/data/ingest/binance                       → roda o pipe Binance → CKAN

Tudo lê do mesmo ``data_lake/ckan/`` que o pipe escreve; a ingestão chama o
adaptador real (sem mock).
"""
from __future__ import annotations

from pathlib import Path

import pandas as pd
from fastapi import APIRouter, HTTPException, Query
from pydantic import BaseModel

from data.ckan import CKANPipe

router = APIRouter(prefix="/api/data", tags=["data_catalog"])

_pipe = CKANPipe()


def _resource_summary(res: dict) -> dict:
    """Achata um resource do datapackage para o que o front consome."""
    schema = res.get("schema", {})
    return {
        "name": res.get("name"),
        "path": res.get("path"),
        "format": res.get("format"),
        "bytes": res.get("bytes"),
        "rowcount": res.get("rowcount"),
        "hash": res.get("hash"),
        "last_modified": res.get("last_modified"),
        "n_fields": len(schema.get("fields", [])),
        "primary_key": schema.get("primaryKey", []),
    }


@router.get("/catalog")
def catalog() -> dict:
    """Catálogo global: estatísticas agregadas + datasets agrupados por org."""
    cat = _pipe.load_catalog()
    datasets = cat.get("datasets", [])

    n_resources = 0
    total_bytes = 0
    total_rows = 0
    orgs: dict[str, int] = {}

    enriched: list[dict] = []
    for d in datasets:
        org = d.get("owner_org", "—")
        orgs[org] = orgs.get(org, 0) + 1
        ds_bytes = 0
        ds_rows = 0
        resources: list[dict] = []
        try:
            dp = _pipe.load_datapackage(org, d["name"])
            for res in dp.get("resources", []):
                summary = _resource_summary(res)
                ds_bytes += summary.get("bytes") or 0
                ds_rows += summary.get("rowcount") or 0
                resources.append(summary)
        except FileNotFoundError:
            resources = [{"name": r} for r in d.get("resources", [])]

        n_resources += len(resources)
        total_bytes += ds_bytes
        total_rows += ds_rows
        enriched.append({
            "id": d.get("id"),
            "name": d.get("name"),
            "title": d.get("title"),
            "owner_org": org,
            "version": d.get("version"),
            "keywords": d.get("keywords", []),
            "last_modified": d.get("last_modified"),
            "bytes": ds_bytes,
            "rowcount": ds_rows,
            "resources": resources,
        })

    return {
        "updated": cat.get("updated"),
        "stats": {
            "n_datasets": len(datasets),
            "n_resources": n_resources,
            "n_orgs": len(orgs),
            "total_bytes": total_bytes,
            "total_rows": total_rows,
            "by_org": orgs,
        },
        "datasets": enriched,
    }


@router.get("/dataset/{owner_org}/{name}")
def dataset(owner_org: str, name: str) -> dict:
    """datapackage.json completo de um dataset (schema, licença, extras)."""
    try:
        return _pipe.load_datapackage(owner_org, name)
    except FileNotFoundError as exc:
        raise HTTPException(status_code=404, detail=str(exc)) from exc


@router.get("/dataset/{owner_org}/{name}/resource/{resource}/preview")
def resource_preview(
    owner_org: str,
    name: str,
    resource: str,
    limit: int = Query(20, ge=1, le=500),
) -> dict:
    """Primeiras ``limit`` linhas de um recurso (preview tabular)."""
    try:
        dp = _pipe.load_datapackage(owner_org, name)
    except FileNotFoundError as exc:
        raise HTTPException(status_code=404, detail=str(exc)) from exc

    res = next((r for r in dp.get("resources", []) if r["name"] == resource), None)
    if res is None:
        raise HTTPException(status_code=404, detail=f"Recurso '{resource}' não existe.")

    path = _pipe.dataset_dir(owner_org, name) / res["path"]
    if not path.exists():
        raise HTTPException(status_code=404, detail=f"Arquivo não encontrado: {path}")

    fmt = res.get("format", "csv")
    try:
        if fmt == "csv":
            df = pd.read_csv(path, nrows=limit)
        elif fmt == "parquet":
            df = pd.read_parquet(path).head(limit)
        elif fmt in ("json", "ndjson"):
            df = pd.read_json(path).head(limit)
        else:
            raise HTTPException(status_code=400, detail=f"Formato não suportado: {fmt}")
    except Exception as exc:  # leitura corrompida / formato inesperado
        raise HTTPException(status_code=500, detail=f"Falha ao ler recurso: {exc}") from exc

    df = df.where(pd.notnull(df), None)
    return {
        "columns": [str(c) for c in df.columns],
        "rows": df.astype(object).values.tolist(),
        "rowcount": res.get("rowcount"),
        "preview_rows": int(len(df)),
    }


class BinanceIngestRequest(BaseModel):
    symbol: str = "BTCUSDT"
    interval: str = "1d"
    start: str | None = None
    end: str | None = None
    limit: int | None = 1000


@router.post("/ingest/binance")
def ingest_binance(req: BinanceIngestRequest) -> dict:
    """Dispara o pipe Binance → CKAN e devolve o dataset resultante."""
    # importado aqui para não pagar o custo (urllib/rede) no boot da API
    from data.collectors.market.binance_ckan import ingest_binance_history

    limit = None if req.start else req.limit
    try:
        df, dp_path = ingest_binance_history(
            symbol=req.symbol,
            interval=req.interval,
            start=req.start,
            end=req.end,
            limit=limit,
        )
    except Exception as exc:
        raise HTTPException(status_code=502, detail=f"Falha na ingestão: {exc}") from exc

    sym, ival = req.symbol.lower(), req.interval.lower()
    return {
        "ok": True,
        "dataset_id": f"binance/binance-{sym}-{ival}",
        "rows": int(len(df)),
        "coverage_start": str(df["open_time"].min()),
        "coverage_end": str(df["open_time"].max()),
        "datapackage": str(Path(dp_path)),
    }
