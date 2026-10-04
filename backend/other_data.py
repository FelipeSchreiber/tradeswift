"""Router FastAPI do bloco "Other Data" (Get Data → Other Data).

Dispara a coleta INCREMENTAL dos balanços CVM das companhias abertas (DFP + ITR) em
background, via ``data.collectors.cvm.cvm_balancos_data --mode smart`` (só baixa anos
novos, alterados na CVM ou recentes), e em seguida reprocessa a série temporal
(``data.processors.cvm_balancos.balance_sheet_timeseries``) usada pelo bloco
"Valuation e Crédito", a DRE/DVA (``income_statement_timeseries``) e o mapa
ticker → companhia do bloco "IBOV" (FCA + ``data.processors.ibov.ticker_map``) — só se
algum pacote foi baixado.

    GET  /api/other-data/cvm-balancos/status   estado do job + espaço em disco + data lake
    GET  /api/other-data/cvm-balancos/plan     o que a coleta vai baixar (dry-run, via HEAD)
    POST /api/other-data/cvm-balancos/pull     inicia a coleta dos últimos N anos (padrão 5)
"""
from __future__ import annotations

import os
import re
import shutil
import subprocess
import sys
import threading
from collections import deque
from datetime import datetime
from pathlib import Path

from fastapi import APIRouter, HTTPException, Query
from pydantic import BaseModel, Field

from backend import ibov, valuation_credito
from data.collectors.cvm import cvm_balancos_data as collector

router = APIRouter(prefix="/api/other-data", tags=["other-data"])

PROJECT_ROOT = Path(__file__).resolve().parent.parent
RAW_DIR = PROJECT_ROOT / "data_lake" / "cvm" / "balancos_cia_aberta"

_LOCK = threading.Lock()
_JOB: dict = {
    "state": "idle",  # idle | running | done | error
    "step": None,
    "started_at": None,
    "finished_at": None,
    "start_year": None,
    "end_year": None,
    "returncode": None,
    "downloaded": None,
}
_LOG: deque[str] = deque(maxlen=400)
_DOWNLOADED_RE = re.compile(r"^DOWNLOADED_PACKAGES=(\d+)$")


class PullRequest(BaseModel):
    years: int = Field(5, ge=1, le=20)


def _dir_stats(path: Path) -> dict:
    files = [p for p in path.glob("*.csv")] if path.exists() else []
    return {"files": len(files), "bytes": sum(p.stat().st_size for p in files)}


def _run_step(name: str, args: list[str]) -> int:
    _JOB["step"] = name
    _LOG.append(f"$ python -m {' '.join(args)}")
    proc = subprocess.Popen(
        [sys.executable, "-u", "-m", *args],
        cwd=PROJECT_ROOT,
        env={**os.environ, "PYTHONIOENCODING": "utf-8"},
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        encoding="utf-8",
        errors="replace",
    )
    assert proc.stdout is not None
    for line in proc.stdout:
        line = line.rstrip()
        m = _DOWNLOADED_RE.match(line)
        if m:
            _JOB["downloaded"] = int(m.group(1))
        elif line:
            _LOG.append(line)
    return proc.wait()


def _worker(start_year: int, end_year: int) -> None:
    try:
        rc = _run_step(
            "coleta",
            [
                "data.collectors.cvm.cvm_balancos_data",
                "--doc", "both",
                "--mode", "smart",
                "--start-year", str(start_year),
                "--end-year", str(end_year),
                "--refresh-years", str(collector.REFRESH_YEARS),
            ],
        )
        if rc == 0 and _JOB["downloaded"]:
            steps = [
                ("processamento", ["data.processors.cvm_balancos.balance_sheet_timeseries"]),
                ("dre", ["data.processors.cvm_balancos.income_statement_timeseries"]),
                ("fca", ["data.collectors.cvm.cvm_fca_data"]),
                ("ticker_map", ["data.processors.ibov.ticker_map"]),
            ]
            for name, args in steps:
                rc = _run_step(name, args)
                if rc != 0:
                    break
            # Força o Valuation e Crédito e o IBOV a relerem os CSVs processados.
            valuation_credito._CACHE.clear()
            ibov._CACHE.clear()
        elif rc == 0:
            _LOG.append("Nada novo baixado; reprocessamento pulado.")
        _JOB["returncode"] = rc
        _JOB["state"] = "done" if rc == 0 else "error"
    except Exception as exc:  # pragma: no cover - falha ao lançar o subprocesso
        _LOG.append(f"ERRO: {exc}")
        _JOB["state"] = "error"
    finally:
        _JOB["step"] = None
        _JOB["finished_at"] = datetime.now().isoformat(timespec="seconds")


def _window(years: int) -> tuple[int, int]:
    end_year = datetime.today().year
    return end_year - years + 1, end_year


def _last_sync() -> str | None:
    dates = [
        e.get("downloaded_at")
        for per_doc in collector.load_manifest().values()
        for e in per_doc.values()
        if e.get("downloaded_at")
    ]
    return max(dates) if dates else None


@router.get("/cvm-balancos/status")
def cvm_balancos_status():
    usage = shutil.disk_usage(PROJECT_ROOT)
    return {
        **_JOB,
        "log": list(_LOG)[-80:],
        "disk_free_bytes": usage.free,
        "last_sync": _last_sync(),
        "data_lake": {doc: _dir_stats(RAW_DIR / doc) for doc in ("DFP", "ITR")},
    }


@router.get("/cvm-balancos/plan")
def cvm_balancos_plan(years: int = Query(5, ge=1, le=20)):
    start_year, end_year = _window(years)
    rows = collector.plan(["DFP", "ITR"], start_year, end_year)
    todo = [r for r in rows if r["download"]]
    return {
        "start_year": start_year,
        "end_year": end_year,
        "refresh_years": collector.REFRESH_YEARS,
        "rows": [{k: r[k] for k in ("doc", "year", "decision", "download", "reason", "zip_bytes")} for r in rows],
        "n_download": len(todo),
        "n_up_to_date": len(rows) - len(todo),
        "download_bytes": sum(r["zip_bytes"] or 0 for r in todo),
        "disk_free_bytes": shutil.disk_usage(PROJECT_ROOT).free,
    }


@router.post("/cvm-balancos/pull")
def cvm_balancos_pull(req: PullRequest):
    with _LOCK:
        if _JOB["state"] == "running":
            raise HTTPException(409, "Já existe uma coleta em andamento.")
        start_year, end_year = _window(req.years)
        _LOG.clear()
        _JOB.update(
            state="running",
            step="coleta",
            started_at=datetime.now().isoformat(timespec="seconds"),
            finished_at=None,
            start_year=start_year,
            end_year=end_year,
            returncode=None,
            downloaded=None,
        )
        threading.Thread(target=_worker, args=(start_year, end_year), daemon=True).start()
    return cvm_balancos_status()
