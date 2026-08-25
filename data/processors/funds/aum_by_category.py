"""AUM (patrimônio líquido) por categoria de fundo, mês a mês, sem double-counting.

Fonte: `combined_data.csv` (VL_PATRIM_LIQ) cruzado com `tp_fundo_corrigido.csv`
(categoria) no snapshot de fechamento de cada fundo (mesma regra de
`fund_type_time_series.py`: TP_FUNDO_CORRIGIDO/valor do ÚLTIMO dia reportado do mês,
não "qualquer dia" — evita o mesmo double-counting já corrigido lá).

Exclui Feeders da soma (`role_corrigido.csv`, `IS_FEEDER = True` — cobre tanto "Feeder"
puro quanto "Feeder+Master" em cadeias de 3+ níveis, ~3,9% dos fundos). Um Feeder só
repassa dinheiro pro fundo em que investe; contar o AUM dele JUNTO com o do Master pra
onde esse dinheiro vai é contar o mesmo real duas vezes. Mantém só Master + Principal
(diversificado ou sem posição em cotas) na soma — é o padrão de "AUM consolidado" da
indústria.

O AUM de fundos `DESCONHECIDO` (TP_FUNDO não resolvido — ver `backfill_tp_fundo.py`)
NÃO entra na soma por categoria (não daria pra saber em qual categoria contar). Mas
fica registrado à parte, igual o `fund_type_unknown_pct.csv` do gráfico de contagem:
excluir sem mostrar em lugar nenhum faria o gráfico SUBESTIMAR o tamanho real da
indústria sempre que o desconhecido for grande (ex.: pré-2019) — foi exatamente esse
buraco que gerou um salto artificial entre 2019 e 2020 até adicionarmos essa saída.

Uso:
    python -m data.processors.funds.aum_by_category

Saída (versionada — CSVs pequenos, mesmo padrão de fund_type_time_series.csv):
    data/processors/funds/aum_by_category.csv
        Colunas: year_month, CATEGORIA, aum_total (Feeders excluídos, DESCONHECIDO fora)
    data/processors/funds/aum_unknown_pct.csv
        Colunas: year_month, pct_desconhecido, aum_desconhecido, aum_total
        (aum_total aqui é o CONSOLIDADO real — Feeders excluídos, DESCONHECIDO incluído;
        é o valor pra linha de referência "AUM total (incl. desconhecidos)" no gráfico)
"""
from __future__ import annotations

import sys
import time
from pathlib import Path

import pandas as pd

_PROJECT_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(_PROJECT_ROOT))
from config import settings  # noqa: E402
from data.processors.funds.fund_type_time_series import (  # noqa: E402
    CAD_FI_HIST_CLASSE_PATH,
    load_classe_history,
    resolve_categoria_cvm,
)

TP_FUNDO_CORRIGIDO_PATH = settings.DATA_LAKE_DIR / "cvm" / "asset_nav_aum" / "tp_fundo_corrigido.csv"
COMBINED_DATA_PATH = settings.DATA_LAKE_DIR / "cvm" / "asset_nav_aum" / "extracted_files" / "combined_data.csv"
CURRENT_DIR = Path(__file__).resolve().parent
ROLE_PATH = CURRENT_DIR / "role_corrigido.csv"
OUTPUT_PATH = CURRENT_DIR / "aum_by_category.csv"
UNKNOWN_OUTPUT_PATH = CURRENT_DIR / "aum_unknown_pct.csv"

UNKNOWN = "DESCONHECIDO"
CHUNK_SIZE = 5_000_000


def closing_snapshot_dates(input_path: Path) -> pd.DataFrame:
    """Um snapshot por (CNPJ_FUNDO, year_month): TP_FUNDO_CORRIGIDO + DT_COMPTC do
    ÚLTIMO dia reportado do mês (mesma regra de `fund_type_time_series.py`), mas
    mantendo DT_COMPTC no resultado — precisamos da data exata pra buscar o
    VL_PATRIM_LIQ correspondente em `combined_data.csv`.
    """
    print(f"Lendo {input_path} em chunks de {CHUNK_SIZE:,} ...")
    t0 = time.time()
    pieces: list[pd.DataFrame] = []
    for i, chunk in enumerate(
        pd.read_csv(
            input_path,
            usecols=["CNPJ_FUNDO", "DT_COMPTC", "TP_FUNDO_CORRIGIDO"],
            chunksize=CHUNK_SIZE,
        )
    ):
        chunk["year_month"] = pd.to_datetime(chunk["DT_COMPTC"]).dt.to_period("M").astype(str)
        chunk = chunk.sort_values("DT_COMPTC")
        last_per_chunk = chunk.groupby(["CNPJ_FUNDO", "year_month"], observed=True).tail(1)
        pieces.append(last_per_chunk)
        if i % 5 == 0:
            print(f"  chunk {i}")

    combined = pd.concat(pieces, ignore_index=True).sort_values("DT_COMPTC")
    snapshot = combined.groupby(["CNPJ_FUNDO", "year_month"], observed=True).tail(1).copy()
    print(f"  {len(snapshot):,} snapshots (fundo, mês) em {time.time() - t0:.0f}s")
    return snapshot[["CNPJ_FUNDO", "DT_COMPTC", "year_month", "TP_FUNDO_CORRIGIDO"]]


def attach_vl_patrim_liq(snapshot: pd.DataFrame, combined_data_path: Path) -> pd.DataFrame:
    """Busca VL_PATRIM_LIQ em `combined_data.csv` pras datas exatas do snapshot.

    Filtra `combined_data.csv` num único passe (merge por CNPJ_FUNDO+DT_COMPTC em
    cada chunk) em vez de carregar o arquivo de 6.8GB inteiro — só as ~3,9M linhas
    de fechamento interessam aqui.
    """
    print(f"Buscando VL_PATRIM_LIQ em {combined_data_path} ...")
    t0 = time.time()
    keys = snapshot[["CNPJ_FUNDO", "DT_COMPTC"]]
    found: list[pd.DataFrame] = []
    n_found = 0
    for i, chunk in enumerate(
        pd.read_csv(
            combined_data_path,
            usecols=["CNPJ_FUNDO", "DT_COMPTC", "VL_PATRIM_LIQ"],
            chunksize=CHUNK_SIZE,
            low_memory=False,
        )
    ):
        merged = keys.merge(chunk, on=["CNPJ_FUNDO", "DT_COMPTC"], how="inner")
        if not merged.empty:
            found.append(merged)
            n_found += len(merged)
        if i % 10 == 0:
            print(f"  chunk {i}  encontrados ate agora: {n_found:,}  ({time.time() - t0:.0f}s)")

    vl = pd.concat(found, ignore_index=True) if found else pd.DataFrame(columns=["CNPJ_FUNDO", "DT_COMPTC", "VL_PATRIM_LIQ"])
    vl = vl.drop_duplicates(subset=["CNPJ_FUNDO", "DT_COMPTC"])
    print(f"  {len(vl):,} valores encontrados de {len(snapshot):,} snapshots ({time.time() - t0:.0f}s)")

    result = snapshot.merge(vl, on=["CNPJ_FUNDO", "DT_COMPTC"], how="left")
    return result


def main() -> None:
    snapshot = closing_snapshot_dates(TP_FUNDO_CORRIGIDO_PATH)
    snapshot = attach_vl_patrim_liq(snapshot, COMBINED_DATA_PATH)

    print(f"Resolvendo Categoria CVM pos-reforma via {CAD_FI_HIST_CLASSE_PATH} ...")
    hist = load_classe_history(CAD_FI_HIST_CLASSE_PATH)
    resolved = resolve_categoria_cvm(
        snapshot[["CNPJ_FUNDO", "year_month", "TP_FUNDO_CORRIGIDO", "VL_PATRIM_LIQ"]], hist
    )

    print(f"Excluindo Feeders via {ROLE_PATH} ...")
    role = pd.read_csv(ROLE_PATH, usecols=["CNPJ_FUNDO", "IS_FEEDER"])
    resolved = resolved.merge(role, on="CNPJ_FUNDO", how="left")
    resolved["IS_FEEDER"] = resolved["IS_FEEDER"].fillna(False)
    n_before = len(resolved)
    resolved = resolved[~resolved["IS_FEEDER"]]
    print(f"  {n_before - len(resolved):,} linhas de Feeder excluidas ({len(resolved):,} restantes)")

    valued = resolved[resolved["VL_PATRIM_LIQ"].notna()]

    known = valued[valued["CATEGORIA"] != UNKNOWN]
    aum = (
        known.groupby(["year_month", "CATEGORIA"])["VL_PATRIM_LIQ"]
        .sum()
        .reset_index(name="aum_total")
        .sort_values(["year_month", "CATEGORIA"])
    )
    aum.to_csv(OUTPUT_PATH, index=False)
    print(f"Salvo {OUTPUT_PATH} ({len(aum):,} linhas)")

    total_per_month = valued.groupby("year_month")["VL_PATRIM_LIQ"].sum()
    unknown_per_month = (
        valued[valued["CATEGORIA"] == UNKNOWN].groupby("year_month")["VL_PATRIM_LIQ"].sum()
    )
    unknown_pct = pd.DataFrame({"aum_total": total_per_month, "aum_desconhecido": unknown_per_month}).fillna(0)
    unknown_pct["pct_desconhecido"] = (
        unknown_pct["aum_desconhecido"] / unknown_pct["aum_total"] * 100
    ).round(2)
    unknown_pct = unknown_pct.reset_index().sort_values("year_month")
    unknown_pct = unknown_pct[["year_month", "pct_desconhecido", "aum_desconhecido", "aum_total"]]
    unknown_pct.to_csv(UNKNOWN_OUTPUT_PATH, index=False)
    print(f"Salvo {UNKNOWN_OUTPUT_PATH} ({len(unknown_pct):,} linhas)")


if __name__ == "__main__":
    main()
