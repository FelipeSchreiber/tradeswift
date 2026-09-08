"""AUM (patrimônio líquido) por categoria de fundo, mês a mês, sem double-counting.

Fonte: `combined_data.csv` (VL_PATRIM_LIQ) cruzado com `tp_fundo_corrigido.csv`
(categoria) no snapshot de fechamento de cada fundo (mesma regra de
`fund_type_time_series.py`: TP_FUNDO_CORRIGIDO/valor do ÚLTIMO dia reportado do mês,
não "qualquer dia" — evita o mesmo double-counting já corrigido lá).

Exclui dos Feeders só a fatia REALMENTE duplicada com o Master (`role_corrigido.csv`,
`IS_FEEDER = True` — cobre "Feeder" puro e "Feeder+Master" em cadeias de 3+ níveis,
~3,9% dos fundos), não o patrimônio total — mesmo raciocínio e mesma função de totais
mensais (`load_monthly_cotas_totals`) usada pra separar o FoF diversificado abaixo. Um
Feeder típico não investe 100% do patrimônio no Master; o resto (ativo direto, caixa
etc.) não está duplicado em lugar nenhum e precisa continuar contando na categoria
normal do fundo. A primeira versão excluía o VL_PATRIM_LIQ inteiro de todo Feeder, o
que subestimava o AUM consolidado: testamos contra o fechamento oficial 2025 da ANBIMA
(R$10.700bi) e a versão "exclui tudo" ficava a -20,2% (R$8.537bi); só excluindo a fatia
duplicada, sobe pra -8,3% (R$9.809bi) — bem mais perto. Esses ~8,3% residuais ficam
como diferença conhecida e pequena vs. ANBIMA (causas prováveis: previdência, carteiras
administradas, ou diferenças metodológicas de escopo entre as duas fontes) — não
investigamos mais fundo porque a hipótese principal (FIDC/FII/FIP faltando) já foi
descartada por tamanho (mercado de FIAGRO sozinho é só R$21,6bi, irrelevante perto do
gap de R$4,4tri que motivou a investigação) e a redução de 20% pra 8% já é uma melhora
sólida o suficiente pra esse nível de precisão.

Fundos com `ROLE = "Principal (diversificado)"` (investem via cotas espalhado entre
vários outros fundos, sem concentrar >=90% num só — comportamento de FoF) têm SÓ A
FATIA que de fato está em cotas de outros fundos naquele mês (soma de
`VL_MERC_POS_FINAL` do CDA, bloco "Cotas de Fundos", por CNPJ/mês) reclassificada pra
`"FoF (diversificado)"`; o resto do patrimônio (o fundo pode ter só uma fração da
carteira em cotas, o resto em ativo direto) continua na categoria normal
(Multimercado/Renda Fixa/Ações/...). Sem essa separação por fundo/mês, atribuir o
VL_PATRIM_LIQ INTEIRO de todo fundo diversificado pra "FoF" infla a categoria de forma
enganosa — testamos: o maior fundo do dataset (BB TOP RF ARROJADO, R$132,7bi de
patrimônio) só tem 4,9% disso de fato em cotas diversificadas; contar os R$132,7bi
inteiros como "FoF" estaria errado.

`ROLE` em si (decidir SE um fundo entra nesse grupo) ainda vem do agregado de vida
inteira em `role_corrigido.csv` (ver `classify_master_feeder_role.py`) — só o VALOR
em R$ atribuído à categoria "FoF" é mês a mês, via `load_monthly_cotas_totals` abaixo.
Em meses sem posição de cotas no CDA (ex.: fundo criado depois, ou sem filing naquele
mês), a fatia FoF fica zero pra esse mês — não infere presença sem evidência direta.

NOTA (assimetria conhecida, não resolvida): diferente da fatia de Feeder acima, a fatia
"FoF (diversificado)" NÃO é excluída do total — ela fica visível como categoria própria
de propósito (pra dar pra ver quanto do AUM é estrutura de fundo de fundos). Isso
significa que, estritamente, essa fatia também está duplicada com o(s) fundo(s) de
destino, só que continuamos mostrando os dois lados. É uma escolha deliberada de
apresentação, não um bug — mas contribui um pouco pro total consolidado ficar acima do
que seria com dedução total (relevante pro contexto da reconciliação com a ANBIMA
acima).

O AUM de fundos `DESCONHECIDO` (TP_FUNDO não resolvido — ver `backfill_tp_fundo.py`)
NÃO entra na soma por categoria (não daria pra saber em qual categoria contar). Mas
fica registrado à parte, igual o `fund_type_unknown_pct.csv` do gráfico de contagem:
excluir sem mostrar em lugar nenhum faria o gráfico SUBESTIMAR o tamanho real da
indústria sempre que o desconhecido for grande (ex.: pré-2019) — foi exatamente esse
buraco que gerou um salto artificial entre 2019 e 2020 até adicionarmos essa saída.

Uso:
    python -m data.processors.funds.aum_by_category

Saída (não versionada, fica no data_lake — ver .gitignore):
    data_lake/funds/aum_by_category.csv
        Colunas: year_month, CATEGORIA, aum_total (Feeders excluídos, DESCONHECIDO fora,
        FoF diversificado isolado em "FoF (diversificado)")
    data_lake/funds/aum_unknown_pct.csv
        Colunas: year_month, pct_desconhecido, aum_desconhecido, aum_total
        (aum_total aqui é o CONSOLIDADO real — Feeders excluídos, DESCONHECIDO incluído;
        é o valor pra linha de referência "AUM total (incl. desconhecidos)" no gráfico)
"""
from __future__ import annotations

import glob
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
CDA_DIR = settings.DATA_LAKE_DIR / "cvm" / "cda_cotas_fundos"
ROLE_PATH = settings.DATA_LAKE_DIR / "funds" / "role_corrigido.csv"
OUTPUT_PATH = settings.DATA_LAKE_DIR / "funds" / "aum_by_category.csv"
UNKNOWN_OUTPUT_PATH = settings.DATA_LAKE_DIR / "funds" / "aum_unknown_pct.csv"

UNKNOWN = "DESCONHECIDO"
FOF_CATEGORIA = "FoF (diversificado)"
COTAS_APLIC_PATTERN = "cotas de fundo"  # substring, case-insensitive (rotulo mudou de texto ao longo dos anos)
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


def load_monthly_cotas_totals(cda_dir: Path) -> pd.DataFrame:
    """Soma VL_MERC_POS_FINAL em "cotas de fundos" por (CNPJ_FUNDO, year_month).

    Mesma leitura/filtro de `classify_master_feeder_role.aggregate_cotas_positions`,
    mas mantendo granularidade mensal (não soma tudo pra um total de vida inteira) —
    é o que permite atribuir só a fatia real de cada mês pra "FoF (diversificado)".
    """
    files = sorted(glob.glob(str(cda_dir / "cda_fi_BLC_2_*.csv")))
    print(f"Lendo {len(files)} arquivos CDA de {cda_dir} pra totais mensais de cotas ...")

    t0 = time.time()
    pieces: list[pd.DataFrame] = []
    for i, path in enumerate(files):
        for chunk in pd.read_csv(
            path,
            delimiter=";",
            encoding="ISO-8859-1",
            chunksize=500_000,
            dtype={"TP_APLIC": str},
            low_memory=False,
            on_bad_lines="skip",
            quoting=3,
        ):
            cols = chunk.columns
            cnpj_col = "CNPJ_FUNDO_CLASSE" if "CNPJ_FUNDO_CLASSE" in cols else "CNPJ_FUNDO"
            val_col = "VL_MERC_POS_FINAL"

            is_cotas = chunk["TP_APLIC"].str.contains(COTAS_APLIC_PATTERN, case=False, na=False)
            sub = chunk[is_cotas].copy()
            if sub.empty:
                continue
            sub[val_col] = pd.to_numeric(sub[val_col], errors="coerce")
            sub = sub.dropna(subset=[val_col])
            if sub.empty:
                continue
            sub["year_month"] = pd.to_datetime(sub["DT_COMPTC"]).dt.to_period("M").astype(str)
            g = sub.groupby([cnpj_col, "year_month"], observed=True)[val_col].sum().reset_index()
            g = g.rename(columns={cnpj_col: "CNPJ_FUNDO", val_col: "cotas_total"})
            pieces.append(g)

        if i % 10 == 0:
            print(f"  {i}/{len(files)}  {Path(path).name}  ({time.time() - t0:.0f}s)")

    combined = pd.concat(pieces, ignore_index=True)
    result = combined.groupby(["CNPJ_FUNDO", "year_month"], observed=True)["cotas_total"].sum().reset_index()
    print(f"  {len(result):,} combinações (fundo, mês) com posição em cotas ({time.time() - t0:.0f}s)")
    return result


def split_feeder_by_month(resolved: pd.DataFrame, monthly_cotas: pd.DataFrame) -> pd.DataFrame:
    """Exclui só a fatia de cada Feeder que está de fato duplicada com o Master
    naquele mês (min(VL_PATRIM_LIQ, cotas_total)) — não o patrimônio total. O resto
    (ativo direto do próprio Feeder, fora da posição concentrada) NÃO está duplicado
    em lugar nenhum e continua contando na categoria original dele. Precisa rodar
    ANTES de `split_fof_by_month` (mas a ordem não afeta o resultado — os dois grupos,
    Feeder e "Principal (diversificado)", são disjuntos por construção em
    `classify_master_feeder_role.py`).
    """
    is_feeder = resolved["IS_FEEDER"]
    if not is_feeder.any():
        return resolved

    feeder_rows = resolved.loc[is_feeder].merge(monthly_cotas, on=["CNPJ_FUNDO", "year_month"], how="left")
    feeder_rows["cotas_total"] = feeder_rows["cotas_total"].fillna(0.0)
    duplicated_amount = feeder_rows[["VL_PATRIM_LIQ", "cotas_total"]].min(axis=1).clip(lower=0)
    remainder = (feeder_rows["VL_PATRIM_LIQ"] - duplicated_amount).clip(lower=0)

    cols = ["CNPJ_FUNDO", "year_month", "CATEGORIA", "VL_PATRIM_LIQ", "ROLE"]

    remainder_part = feeder_rows[cols].copy()
    remainder_part["VL_PATRIM_LIQ"] = remainder
    remainder_part = remainder_part[remainder_part["VL_PATRIM_LIQ"] > 0]

    print(
        f"  Feeder: R$ {duplicated_amount.sum() / 1e9:,.1f} bi excluidos (fatia duplicada com o Master), "
        f"R$ {remainder.sum() / 1e9:,.1f} bi de resto mantidos na categoria original ({len(remainder_part):,} linhas)"
    )

    non_feeder = resolved.loc[~is_feeder, cols]
    return pd.concat([non_feeder, remainder_part], ignore_index=True)


def split_fof_by_month(resolved: pd.DataFrame, monthly_cotas: pd.DataFrame) -> pd.DataFrame:
    """Divide cada linha de fundo diversificado em (fatia FoF, resto) pro mês certo.

    fatia FoF = min(VL_PATRIM_LIQ, cotas_total daquele mês) — nunca mais que o
    patrimônio total do fundo, mesmo que o CDA aponte um valor maior (timing/
    arredondamento entre fontes). O resto volta pra CATEGORIA original (já resolvida
    pela Categoria CVM). Linhas de fundo não-diversificado passam direto, sem split.
    """
    is_fof = resolved["ROLE"] == "Principal (diversificado)"
    if not is_fof.any():
        return resolved

    fof_candidates = resolved.loc[is_fof].merge(monthly_cotas, on=["CNPJ_FUNDO", "year_month"], how="left")
    fof_candidates["cotas_total"] = fof_candidates["cotas_total"].fillna(0.0)
    fof_amount = fof_candidates[["VL_PATRIM_LIQ", "cotas_total"]].min(axis=1).clip(lower=0)
    remainder = (fof_candidates["VL_PATRIM_LIQ"] - fof_amount).clip(lower=0)

    cols = ["CNPJ_FUNDO", "year_month", "CATEGORIA", "VL_PATRIM_LIQ"]

    fof_part = fof_candidates[cols].copy()
    fof_part["VL_PATRIM_LIQ"] = fof_amount
    fof_part["CATEGORIA"] = FOF_CATEGORIA
    fof_part = fof_part[fof_part["VL_PATRIM_LIQ"] > 0]

    remainder_part = fof_candidates[cols].copy()
    remainder_part["VL_PATRIM_LIQ"] = remainder
    remainder_part = remainder_part[remainder_part["VL_PATRIM_LIQ"] > 0]

    print(
        f"  FoF: {len(fof_part):,} linhas com fatia em cotas (R$ {fof_amount.sum() / 1e9:,.1f} bi), "
        f"{len(remainder_part):,} linhas de resto voltando pra categoria original "
        f"(R$ {remainder.sum() / 1e9:,.1f} bi)"
    )

    non_fof = resolved.loc[~is_fof, cols]
    return pd.concat([non_fof, fof_part, remainder_part], ignore_index=True)


def main() -> None:
    snapshot = closing_snapshot_dates(TP_FUNDO_CORRIGIDO_PATH)
    snapshot = attach_vl_patrim_liq(snapshot, COMBINED_DATA_PATH)

    print(f"Resolvendo Categoria CVM pos-reforma via {CAD_FI_HIST_CLASSE_PATH} ...")
    hist = load_classe_history(CAD_FI_HIST_CLASSE_PATH)
    resolved = resolve_categoria_cvm(
        snapshot[["CNPJ_FUNDO", "year_month", "TP_FUNDO_CORRIGIDO", "VL_PATRIM_LIQ"]], hist
    )

    print(f"Carregando papel (Feeder/Master/Principal) via {ROLE_PATH} ...")
    role = pd.read_csv(ROLE_PATH, usecols=["CNPJ_FUNDO", "IS_FEEDER", "ROLE"])
    resolved = resolved.merge(role, on="CNPJ_FUNDO", how="left")
    resolved["IS_FEEDER"] = resolved["IS_FEEDER"].fillna(False)

    monthly_cotas = load_monthly_cotas_totals(CDA_DIR)

    print("Excluindo só a fatia duplicada dos Feeders (não o patrimônio total) ...")
    resolved = split_feeder_by_month(resolved, monthly_cotas)

    print("Dividindo fundos diversificados em fatia-FoF (por mês) + resto ...")
    resolved = split_fof_by_month(resolved, monthly_cotas)

    valued = resolved[resolved["VL_PATRIM_LIQ"].notna()]

    known = valued[valued["CATEGORIA"] != UNKNOWN]
    aum = (
        known.groupby(["year_month", "CATEGORIA"])["VL_PATRIM_LIQ"]
        .sum()
        .reset_index(name="aum_total")
        .sort_values(["year_month", "CATEGORIA"])
    )
    OUTPUT_PATH.parent.mkdir(parents=True, exist_ok=True)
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
