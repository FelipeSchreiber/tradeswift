"""Baixa o CDA (Composição e Diversificação das Aplicações) da CVM — só o bloco BLC_2.

O CDA descreve, mês a mês, os ativos que cada fundo carrega na carteira, em 8 blocos
(BLC_1..BLC_8 + PL). Só o BLC_2 ("Cotas de Fundos") interessa aqui: é onde aparece, por
fundo, em qual OUTRO fundo ele investe via cotas — `CNPJ_FUNDO_CLASSE` (quem investe) e
`CNPJ_FUNDO_CLASSE_COTA` (o fundo de destino). Um fundo que aparece como
`CNPJ_FUNDO_CLASSE_COTA` de algum Feeder confirmado (FACFIF/FIC-FITVM) é um Master
confirmado — dado regulatório direto, não inferência.

Os outros 7 blocos (títulos públicos, swap, ativos codificados etc.) são descartados
logo após a extração para não guardar dado que não usamos (cada zip mensal completo tem
~200MB descompactado; só o BLC_2 já é o suficiente e bem menor).

Fonte CVM:
    - 2005-2022: pacotes anuais em .../CDA/DADOS/HIST/cda_fi_AAAA.zip
    - 2023-hoje: pacotes mensais em .../CDA/DADOS/cda_fi_AAAAMM.zip
      (a pasta "atual" da CVM só mantém uma janela rolante de ~3 anos; anos mais
      antigos saem de lá e passam a existir só no pacote anual do HIST/ acima —
      por isso 2021 e 2022 NÃO estão em .../DADOS/cda_fi_202101.zip etc., mesmo
      sendo "recentes o bastante" pra parecer que deveriam estar no mensal)

Uso:
    python -m data.collectors.cvm.cvm_cda_data
"""
from __future__ import annotations

import os
import sys
import zipfile
from datetime import datetime
from pathlib import Path

import requests

_PROJECT_ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(_PROJECT_ROOT))
from config import settings  # noqa: E402

CDA_DIR = settings.DATA_LAKE_DIR / "cvm" / "cda_cotas_fundos"
BLOCK = "BLC_2"

HIST_URL = "https://dados.cvm.gov.br/dados/FI/DOC/CDA/DADOS/HIST/cda_fi_{year}.zip"
MONTHLY_URL = "https://dados.cvm.gov.br/dados/FI/DOC/CDA/DADOS/cda_fi_{year}{month:02d}.zip"

FIRST_YEAR = 2005
FIRST_HIST_YEAR, LAST_HIST_YEAR = 2005, 2022  # pacotes anuais
FIRST_MONTHLY_YEAR = 2023  # pacotes mensais a partir daqui (janela rolante da CVM)


def _extract_block(zip_path: Path, member_name: str, dest_path: Path) -> bool:
    """Extrai só `member_name` do zip para `dest_path`. Retorna True se achou o membro."""
    with zipfile.ZipFile(zip_path, "r") as zf:
        names = [n for n in zf.namelist() if BLOCK in n]
        if not names:
            return False
        with zf.open(names[0]) as src, open(dest_path, "wb") as dst:
            dst.write(src.read())
    return True


def _download_and_extract(url: str, dest_path: Path) -> bool:
    if dest_path.exists():
        print(f"  ja existe, pulando: {dest_path.name}")
        return True

    resp = requests.get(url)
    if resp.status_code != 200:
        print(f"  WARN: falhou {url} (HTTP {resp.status_code})")
        return False

    tmp_zip = dest_path.with_suffix(".zip.tmp")
    with open(tmp_zip, "wb") as f:
        f.write(resp.content)

    ok = _extract_block(tmp_zip, BLOCK, dest_path)
    os.remove(tmp_zip)
    if ok:
        print(f"  ok: {dest_path.name} ({dest_path.stat().st_size / 1e6:.1f} MB)")
    else:
        print(f"  WARN: bloco {BLOCK} nao encontrado em {url}")
    return ok


def download_all() -> None:
    os.makedirs(CDA_DIR, exist_ok=True)

    print(f"Baixando pacotes anuais (HIST) {FIRST_HIST_YEAR}-{LAST_HIST_YEAR} ...")
    for year in range(FIRST_HIST_YEAR, LAST_HIST_YEAR + 1):
        url = HIST_URL.format(year=year)
        dest = CDA_DIR / f"cda_fi_{BLOCK}_{year}.csv"
        print(f" {year}:")
        _download_and_extract(url, dest)

    print(f"\nBaixando pacotes mensais {FIRST_MONTHLY_YEAR}-hoje ...")
    cutoff = datetime.today()
    year, month = FIRST_MONTHLY_YEAR, 1
    while (year, month) <= (cutoff.year, cutoff.month):
        url = MONTHLY_URL.format(year=year, month=month)
        dest = CDA_DIR / f"cda_fi_{BLOCK}_{year}{month:02d}.csv"
        print(f" {year}-{month:02d}:")
        _download_and_extract(url, dest)
        if month == 12:
            year += 1
            month = 1
        else:
            month += 1

    print("\nDone.")


if __name__ == "__main__":
    download_all()
