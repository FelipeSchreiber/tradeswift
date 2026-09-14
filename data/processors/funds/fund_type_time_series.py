"""Série temporal do número de fundos por tipo (TP_FUNDO_CORRIGIDO), mês a mês.

Fonte: `tp_fundo_corrigido.csv` (saída de `backfill_tp_fundo.py`). "Número de fundos"
= contagem de CNPJ_FUNDO distintos por tipo, um fundo por mês (ver regra de fechamento
abaixo), por tipo.

Regra de fechamento (1 fundo = 1 categoria por mês, sempre): usamos o TP_FUNDO_CORRIGIDO
do ÚLTIMO dia reportado do mês pra cada fundo — snapshot de fechamento, padrão comum em
relatório financeiro. Isso corrige um bug de double-counting: a versão anterior deste
script agrupava por (fundo, mês, tipo) e mantinha uma linha por combinação distinta, o
que contava o MESMO fundo duas vezes num mês em que ele mudasse de tipo no meio do mês
(a CVM registra a mudança dia a dia, não no primeiro dia do mês). Isso já existia desde a
primeira versão deste script, não foi introduzido pela troca de Categoria CVM abaixo — só
ficou visível quando comparamos a soma das categorias empilhadas contra o total de fundos
ativos e viu-se que ultrapassava (checar `git log` deste arquivo pro antes/depois). Os dois
maiores focos do bug eram exatamente as duas ondas de migração em massa: set/2019 (legado
-> FI, 15.422 fundos afetados) e jun/2025 (FI -> CLASSES-FIF pós-RCVM175, 5.561 fundos).

Cada snapshot (fundo, mês) carrega também `is_inferido`: True se o TP_FUNDO_FONTE daquele
dia de fechamento era `"preenchido_proximo"` (inferência por vizinho ≤90 dias em
`backfill_tp_fundo.py`) em vez de dado real (`original` ou `cadastro_estrutural`). Isso
deixa o consumidor do CSV (o gráfico) livre para marcar visualmente o que é dado real vs
inferência nossa, em vez de misturar os dois na mesma série. Na prática, `is_inferido=True`
só aparece perto das bordas de cobertura da CVM (2005 e 2019-2020 — ver
`backfill_tp_fundo.py`), não espalhado pela série toda.

Substituição pós-RCVM175 ("CLASSES - FIF" / "CLASSE FIF/FAPI" -> Categoria CVM real):
pós-Resolução 175 (2023-2024), o `TP_FUNDO` do informe diário virou genérico pra maioria
dos fundos — quase tudo vira "CLASSES - FIF", perdendo a granularidade de o que o fundo
de fato faz (Renda Fixa, Ações, Cambial, Multimercado). Essa granularidade não sumiu, só
migrou pra outro campo do cadastro CVM: `Classificacao` (a "Categoria CVM"), disponível
com histórico por data em `cad_fi_hist_classe.csv` (ver `cvm_cad_fi_hist_data.py`).
Este script troca "CLASSES - FIF"/"CLASSE FIF/FAPI" pela Categoria CVM vigente naquele
mês (busca por CNPJ + intervalo de validade `DT_INI_CLASSE`/`DT_FIM_CLASSE`) sempre que
achar uma correspondência; o `TP_FUNDO_CORRIGIDO` original NÃO é alterado no arquivo
fonte — essa troca só acontece aqui, na agregação pro gráfico, igual a
`role_corrigido.csv` fica separado de `TP_FUNDO_CORRIGIDO`: são dimensões diferentes,
não misturamos uma dentro da outra na fonte.

`DESCONHECIDO` é tratado à parte: sai como uma série própria de percentual (fundos
desconhecidos / fundos totais do mês), pensada para virar nota/legenda no gráfico —
não entra empilhado junto com os tipos reais, pra não distorcer a leitura de "quantos
fundos existiam de cada categoria".

Uso:
    python -m data.processors.funds.fund_type_time_series

Saída (não versionada, fica no data_lake — ver .gitignore):
    data_lake/funds/fund_type_time_series.csv
        Colunas: year_month, CATEGORIA, is_inferido, num_fundos
        (CATEGORIA = TP_FUNDO_CORRIGIDO, exceto onde a Categoria CVM pós-2024 resolveu)
    data_lake/funds/fund_type_unknown_pct.csv
        Colunas: year_month, pct_desconhecido, num_desconhecido, num_total
"""
from __future__ import annotations

import sys
import time
from pathlib import Path

import pandas as pd

_PROJECT_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(_PROJECT_ROOT))
from config import settings  # noqa: E402

INPUT_PATH = settings.DATA_LAKE_DIR / "cvm" / "asset_nav_aum" / "tp_fundo_corrigido.csv"
CAD_FI_HIST_CLASSE_PATH = (
    settings.DATA_LAKE_DIR / "cvm" / "assets_industry_consolidated" / "cad_fi_hist_classe.csv"
)
COUNTS_OUTPUT_PATH = settings.DATA_LAKE_DIR / "funds" / "fund_type_time_series.csv"
UNKNOWN_OUTPUT_PATH = settings.DATA_LAKE_DIR / "funds" / "fund_type_unknown_pct.csv"

UNKNOWN = "DESCONHECIDO"
GENERIC_POST_REFORM_TYPES = {"CLASSES - FIF", "CLASSE FIF/FAPI"}
CHUNK_SIZE = 5_000_000


def collapse_to_fund_months(input_path: Path) -> pd.DataFrame:
    """Um snapshot por (CNPJ_FUNDO, year_month): TP_FUNDO_CORRIGIDO do ÚLTIMO dia
    reportado naquele mês pra aquele fundo (fechamento) — nunca mais de uma linha
    por fundo por mês, mesmo que o fundo tenha mudado de tipo no meio do mês.

    `is_inferido` reflete o TP_FUNDO_FONTE especificamente do dia de fechamento
    usado (não "algum dia do mês") — é a fonte do valor que de fato aparece no
    gráfico pra aquele mês.
    """
    print(f"Lendo {input_path} em chunks de {CHUNK_SIZE:,} ...")
    t0 = time.time()
    pieces: list[pd.DataFrame] = []
    for i, chunk in enumerate(
        pd.read_csv(
            input_path,
            usecols=["CNPJ_FUNDO", "DT_COMPTC", "TP_FUNDO_CORRIGIDO", "TP_FUNDO_FONTE"],
            chunksize=CHUNK_SIZE,
        )
    ):
        chunk["year_month"] = pd.to_datetime(chunk["DT_COMPTC"]).dt.to_period("M").astype(str)
        # DT_COMPTC e ISO (YYYY-MM-DD): ordenacao lexicografica de string == ordenacao de data.
        chunk = chunk.sort_values("DT_COMPTC")
        last_per_chunk = chunk.groupby(["CNPJ_FUNDO", "year_month"], observed=True).tail(1)
        pieces.append(last_per_chunk[["CNPJ_FUNDO", "year_month", "DT_COMPTC", "TP_FUNDO_CORRIGIDO", "TP_FUNDO_FONTE"]])
        if i % 5 == 0:
            print(f"  chunk {i}")

    combined = pd.concat(pieces, ignore_index=True)
    # o mes de um fundo pode ter ficado partido entre dois chunks (raro, na borda do
    # sort por CNPJ): repete o "pega o ultimo" nos candidatos combinados pra garantir
    # que sobra so o dia de fechamento de verdade, nao o ultimo dia visto em CADA chunk.
    combined = combined.sort_values("DT_COMPTC")
    fund_months = combined.groupby(["CNPJ_FUNDO", "year_month"], observed=True).tail(1).copy()
    fund_months["is_inferido"] = fund_months["TP_FUNDO_FONTE"].eq("preenchido_proximo")
    fund_months = fund_months[["CNPJ_FUNDO", "year_month", "TP_FUNDO_CORRIGIDO", "is_inferido"]]

    print(f"  {len(fund_months):,} snapshots (fundo, mês) em {time.time() - t0:.0f}s")
    return fund_months


def load_classe_history(path: Path) -> pd.DataFrame:
    """Histórico de Categoria CVM (`CLASSE`) por fundo, com intervalo de validade."""
    hist = pd.read_csv(
        path,
        delimiter=";",
        encoding="ISO-8859-1",
        usecols=["CNPJ_FUNDO", "CLASSE", "DT_INI_CLASSE", "DT_FIM_CLASSE"],
    )
    hist["DT_INI_CLASSE"] = pd.to_datetime(hist["DT_INI_CLASSE"], errors="coerce")
    hist["DT_FIM_CLASSE"] = pd.to_datetime(hist["DT_FIM_CLASSE"], errors="coerce")
    # merge_asof exige o lado direito ordenado globalmente pela coluna "on" (nao so
    # dentro de cada grupo do "by") - sort por DT_INI_CLASSE sozinho, nao por CNPJ primeiro.
    hist = hist.dropna(subset=["DT_INI_CLASSE"]).sort_values("DT_INI_CLASSE")
    return hist


def resolve_categoria_cvm(fund_months: pd.DataFrame, hist: pd.DataFrame) -> pd.DataFrame:
    """Troca CLASSES-FIF / CLASSE FIF/FAPI pela Categoria CVM (`CLASSE`) vigente no mês.

    Usa o dia 15 do mês como data de referência pro `merge_asof` (intervalo de
    validade); onde não encontra correspondência (fundo sem histórico de classe),
    mantém o rótulo original sem alterar. Preserva qualquer coluna extra que
    `fund_months` já tiver (ex.: VL_PATRIM_LIQ em `aum_by_category.py`) — só mexe em
    CNPJ_FUNDO/year_month/TP_FUNDO_CORRIGIDO(->CATEGORIA), o resto passa direto.
    """
    fund_months = fund_months.copy()
    is_generic = fund_months["TP_FUNDO_CORRIGIDO"].isin(GENERIC_POST_REFORM_TYPES)
    if not is_generic.any():
        return fund_months.rename(columns={"TP_FUNDO_CORRIGIDO": "CATEGORIA"})

    extra_cols = [c for c in fund_months.columns if c not in ("CNPJ_FUNDO", "year_month", "TP_FUNDO_CORRIGIDO")]

    generic = fund_months.loc[is_generic].copy()
    generic["_asof_date"] = pd.PeriodIndex(generic["year_month"], freq="M").to_timestamp() + pd.Timedelta(days=14)
    generic = generic.sort_values("_asof_date")

    merged = pd.merge_asof(
        generic,
        hist,
        left_on="_asof_date",
        right_on="DT_INI_CLASSE",
        by="CNPJ_FUNDO",
        direction="backward",
    )
    ainda_vigente = merged["DT_FIM_CLASSE"].isna() | (merged["DT_FIM_CLASSE"] >= merged["_asof_date"])
    resolved = merged["CLASSE"].notna() & ainda_vigente

    merged["CATEGORIA"] = merged["TP_FUNDO_CORRIGIDO"]
    merged.loc[resolved, "CATEGORIA"] = "RCVM175: " + merged.loc[resolved, "CLASSE"]

    n_resolved = int(resolved.sum())
    print(f"  Categoria CVM resolvida para {n_resolved:,} de {len(generic):,} linhas genéricas pós-reforma")

    merged = merged[["CNPJ_FUNDO", "year_month", "CATEGORIA"] + extra_cols]

    fund_months = fund_months.rename(columns={"TP_FUNDO_CORRIGIDO": "CATEGORIA"})
    fund_months = fund_months.loc[~is_generic]
    fund_months = pd.concat([fund_months, merged], ignore_index=True)
    return fund_months


def build_time_series(fund_months: pd.DataFrame) -> tuple[pd.DataFrame, pd.DataFrame]:
    known = fund_months[fund_months["CATEGORIA"] != UNKNOWN]
    counts = (
        known.groupby(["year_month", "CATEGORIA", "is_inferido"])
        .size()
        .reset_index(name="num_fundos")
        .sort_values(["year_month", "CATEGORIA", "is_inferido"])
    )

    total_per_month = fund_months.groupby("year_month")["CNPJ_FUNDO"].nunique()
    unknown_per_month = (
        fund_months[fund_months["CATEGORIA"] == UNKNOWN]
        .groupby("year_month")["CNPJ_FUNDO"]
        .nunique()
    )
    unknown_pct = (
        pd.DataFrame({"num_total": total_per_month, "num_desconhecido": unknown_per_month})
        .fillna(0)
        .astype({"num_desconhecido": int})
    )
    unknown_pct["pct_desconhecido"] = (
        unknown_pct["num_desconhecido"] / unknown_pct["num_total"] * 100
    ).round(2)
    unknown_pct = unknown_pct.reset_index().sort_values("year_month")
    unknown_pct = unknown_pct[["year_month", "pct_desconhecido", "num_desconhecido", "num_total"]]

    return counts, unknown_pct


def main() -> None:
    fund_months = collapse_to_fund_months(INPUT_PATH)

    print(f"Resolvendo Categoria CVM pos-reforma via {CAD_FI_HIST_CLASSE_PATH} ...")
    hist = load_classe_history(CAD_FI_HIST_CLASSE_PATH)
    fund_months = resolve_categoria_cvm(fund_months, hist)

    print("Agregando série temporal ...")
    counts, unknown_pct = build_time_series(fund_months)

    COUNTS_OUTPUT_PATH.parent.mkdir(parents=True, exist_ok=True)
    counts.to_csv(COUNTS_OUTPUT_PATH, index=False)
    unknown_pct.to_csv(UNKNOWN_OUTPUT_PATH, index=False)
    print(f"Salvo {COUNTS_OUTPUT_PATH} ({len(counts):,} linhas)")
    print(f"Salvo {UNKNOWN_OUTPUT_PATH} ({len(unknown_pct):,} linhas)")


if __name__ == "__main__":
    main()
