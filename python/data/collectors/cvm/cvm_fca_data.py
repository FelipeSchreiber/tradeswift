"""Baixa o FCA (Formulário Cadastral) das companhias abertas da CVM.

O FCA é o cadastro das companhias: é dele que sai a ponte **ticker → companhia** que os
balanços (DFP/ITR, indexados por CNPJ/CD_CVM) não têm. De cada pacote anual
(`fca_cia_aberta_AAAA.zip`) guardamos só dois membros:

    fca_cia_aberta_valor_mobiliario_AAAA.csv  CNPJ_Companhia → Codigo_Negociacao (ticker),
                                              tipo do valor mobiliário, mercado, segmento
    fca_cia_aberta_geral_AAAA.csv             CNPJ_Companhia → Codigo_CVM, Setor_Atividade,
                                              situação do registro

Os pacotes são pequenos (~2 MB) e a CVM os regera toda semana, então os anos da janela
são sempre rebaixados (sem manifesto/HEAD como no coletor de balanços).

    data_lake/cvm/fca_cia_aberta/fca_cia_aberta_valor_mobiliario_AAAA.csv
    data_lake/cvm/fca_cia_aberta/fca_cia_aberta_geral_AAAA.csv

Fonte CVM (dados abertos):
    https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC/FCA/DADOS/

Uso:
    python -m data.collectors.cvm.cvm_fca_data             # ano corrente e anterior
    python -m data.collectors.cvm.cvm_fca_data --years 5
"""
from __future__ import annotations

import argparse
import io
import os
import sys
import zipfile
from datetime import datetime
from pathlib import Path

# Usa o trust store do Windows para o TLS interceptado pelo proxy corporativo
# (o certifi embutido no requests não tem a CA corporativa). No-op se indisponível.
try:
    import truststore

    truststore.inject_into_ssl()
except Exception:  # pragma: no cover - ambiente sem truststore
    pass

import requests

_PROJECT_ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(_PROJECT_ROOT))
from config import settings  # noqa: E402

DEST_DIR = settings.DATA_LAKE_DIR / "cvm" / "fca_cia_aberta"
BASE_URL = "https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC/FCA/DADOS/"
MEMBERS = ("valor_mobiliario", "geral")

_TIMEOUT = 180


def _zip_url(year: int) -> str:
    return f"{BASE_URL}fca_cia_aberta_{year}.zip"


def download_year(year: int) -> list[str]:
    """Baixa o FCA de um ano e grava (atomicamente) os membros de MEMBERS."""
    url = _zip_url(year)
    try:
        resp = requests.get(url, timeout=_TIMEOUT)
    except Exception as exc:
        print(f"  WARN: erro de rede em {url} ({exc})")
        return []
    if resp.status_code != 200:
        print(f"  WARN: falhou {url} (HTTP {resp.status_code})")
        return []

    DEST_DIR.mkdir(parents=True, exist_ok=True)
    wanted = {f"fca_cia_aberta_{m}_{year}.csv" for m in MEMBERS}
    written = []
    with zipfile.ZipFile(io.BytesIO(resp.content)) as zf:
        for member in zf.namelist():
            base = os.path.basename(member)
            if base not in wanted:
                continue
            dest = DEST_DIR / base
            tmp = dest.with_name(dest.name + ".tmp")
            with zf.open(member) as src, open(tmp, "wb") as dst:
                dst.write(src.read())
            os.replace(tmp, dest)
            written.append(base)
    print(f"  FCA {year}: {len(written)} arquivo(s) gravados")
    return written


def download(years: int = 2) -> int:
    end_year = datetime.today().year
    n = 0
    for year in range(end_year - years + 1, end_year + 1):
        n += bool(download_year(year))
    print(f"\nDone. {n} pacote(s) baixado(s). Data lake: {DEST_DIR}")
    return n


def main(argv: list[str] | None = None) -> None:
    p = argparse.ArgumentParser(description="Baixa o FCA (cadastro) das companhias abertas da CVM.")
    p.add_argument("--years", type=int, default=2, help="quantos anos (até o corrente) baixar (padrao: 2)")
    args = p.parse_args(argv)
    download(args.years)


if __name__ == "__main__":
    main()
