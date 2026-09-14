"""Baixa o histórico cadastral de classes da CVM (`cad_fi_hist.zip`) — só o arquivo de CLASSE.

Pós-Resolução CVM 175 (2023-2024), o `TP_FUNDO` do informe diário virou genérico
("CLASSES - FIF") para a maioria dos fundos — a granularidade real (o que o fundo de
fato faz: Renda Fixa, Ações, Cambial, Multimercado) migrou pra um campo separado,
"Categoria CVM" (`Classificacao` no cadastro consolidado), que o `TP_FUNDO` não carrega.

O `cad_fi_hist.zip` tem 19 arquivos de histórico cadastral; só `cad_fi_hist_classe.csv`
interessa aqui — tem, por fundo/classe, a `CLASSE` (Multimercado/Renda Fixa/Ações/
Cambial/...) com intervalo de validade (`DT_INI_CLASSE`/`DT_FIM_CLASSE`, o segundo nulo
= ainda vigente). Cobre desde 2004, não só o período pós-2024.

Uso:
    python -m data.collectors.cvm.cvm_cad_fi_hist_data
"""
from __future__ import annotations

import os
import sys
import zipfile
from pathlib import Path

import requests

_PROJECT_ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(_PROJECT_ROOT))
from config import settings  # noqa: E402

DEST_DIR = settings.DATA_LAKE_DIR / "cvm" / "assets_industry_consolidated"
DEST_PATH = DEST_DIR / "cad_fi_hist_classe.csv"
MEMBER = "cad_fi_hist_classe.csv"
URL = "https://dados.cvm.gov.br/dados/FI/CAD/DADOS/cad_fi_hist.zip"


def download() -> None:
    os.makedirs(DEST_DIR, exist_ok=True)

    resp = requests.get(URL)
    if resp.status_code != 200:
        print(f"WARN: falhou {URL} (HTTP {resp.status_code})")
        return

    tmp_zip = DEST_DIR / "cad_fi_hist.zip.tmp"
    with open(tmp_zip, "wb") as f:
        f.write(resp.content)

    with zipfile.ZipFile(tmp_zip, "r") as zf:
        with zf.open(MEMBER) as src, open(DEST_PATH, "wb") as dst:
            dst.write(src.read())
    os.remove(tmp_zip)

    print(f"ok: {DEST_PATH} ({DEST_PATH.stat().st_size / 1e6:.1f} MB)")


if __name__ == "__main__":
    download()
