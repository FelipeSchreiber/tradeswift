"""Corrige o buraco de classificação (`TP_FUNDO`) no informe diário da CVM.

Contexto: a coluna `TP_FUNDO` (FIF/FACFIF/FITVM/FI/...) vem 100% nula no informe
diário (`combined_data.csv`) de 2005 a 2018 inteiro. Em 2019-2020 o padrão mês a mês
não é gradual nem um corte único — é um zigue-zague (confirmado direto em
`TP_FUNDO_ORIGINAL` por `year_month`): 100% nulo jan-nov/2019, cai pra 0% em
dez/2019, VOLTA a 100% nulo em jan-mar/2020, e só aí fica 0% (preenchido) de
abril/2020 em diante pra sempre. Isso sugere a CVM reprocessando/republicando
arquivos históricos em lotes diferentes, não uma migração de schema contínua.
Os arquivos anuais de 2005 a 2018 simplesmente não têm essa coluna — confirmado
baixando `inf_diario_fi_2010.zip` direto de `dados.cvm.gov.br` e inspecionando o
cabeçalho bruto (sem `TP_FUNDO`). Não existe fonte alternativa da CVM com esse
histórico: o `cad_fi_hist.zip` (histórico cadastral) rastreia `CLASSE` (categoria
ANBIMA: Ações/Renda Fixa/Multimercado/...), não o tipo legal do fundo.

Como não dá pra recuperar o dado real via informe diário, o script combina duas
passadas antes de desistir e marcar `"DESCONHECIDO"`:

1. Vizinho mais próximo: para cada fundo (CNPJ), olha a data conhecida de TP_FUNDO
   mais próxima (antes e depois) daquela linha. Se a lacuna até o vizinho conhecido
   mais próximo for curta (<= GAP_THRESHOLD_DAYS), assume que não houve troca de tipo
   nesse intervalo curto e preenche com esse valor vizinho
   (`TP_FUNDO_FONTE = "preenchido_proximo"`).

2. Cadastro estrutural: para o que sobrou (lacuna longa, ex. o buraco 2005-2018), olha
   o `Tipo_Fundo` do cadastro consolidado (`registro_fundo.csv`, mesmo CNPJ) — mas SÓ
   aceita se for um regime estruturalmente distinto de "FI" (FIDC, FIP, FII, FAPI,
   FMIA, FMIA-CL, FMIEE, FICART, FMAI, FI-FGTS, FUNCINE, ou ainda um `TP_FUNDO` legado
   tipo FIF/FACFIF/FITVM/FIC-FITVM que o cadastro não migrou). Esses tipos não mudam de
   nome entre reformas, então são seguros independente da data
   (`TP_FUNDO_FONTE = "cadastro_estrutural"`).

   Quando o cadastro aponta `Tipo_Fundo = "FI"`, NÃO usa: 99% dos fundos "nunca
   tipados" no informe caem nesse caso, e checar a distribuição por ano mostra que as
   linhas deles se concentram quase todas entre 2005-2019 (pico 2011-2014) — ou seja,
   são fundos pré-ICVM555/RCVM175 cujo rótulo atual "FI" é a reclassificação de hoje,
   não o que valia na época. Aceitar geraria exatamente o viés anacrônico que este
   script existe para evitar.

3. Se nem 1 nem 2 resolverem, marca `"DESCONHECIDO"` (`TP_FUNDO_FONTE = "desconhecido"`)
   em vez de inferir.

O threshold de 90 dias do passo 1 é arbitrário mas propositalmente pequeno: precisa
ficar bem abaixo da duração do buraco real (~14 anos) para nunca "costurar" os dois
lados dele.

Uso:
    python -m data.processors.funds.backfill_tp_fundo

Saída (não versionada, fica no data_lake — ver .gitignore):
    data_lake/cvm/asset_nav_aum/tp_fundo_corrigido.csv
    Colunas: CNPJ_FUNDO, DT_COMPTC, TP_FUNDO_ORIGINAL, TP_FUNDO_CORRIGIDO, TP_FUNDO_FONTE

É uma tabela de lookup enxuta (não duplica o `combined_data.csv` de 6.8GB); quem
precisar da classificação corrigida faz merge por (CNPJ_FUNDO, DT_COMPTC).
"""
from __future__ import annotations

import os
import sys
import time
from pathlib import Path

import pandas as pd

_PROJECT_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(_PROJECT_ROOT))
from config import settings  # noqa: E402

GAP_THRESHOLD_DAYS = 90

COMBINED_DATA_PATH = (
    settings.DATA_LAKE_DIR / "cvm" / "asset_nav_aum" / "extracted_files" / "combined_data.csv"
)
REGISTRO_FUNDO_PATH = (
    settings.DATA_LAKE_DIR / "cvm" / "assets_industry_consolidated" / "registro_fundo.csv"
)
OUTPUT_PATH = settings.DATA_LAKE_DIR / "cvm" / "asset_nav_aum" / "tp_fundo_corrigido.csv"

UNKNOWN = "DESCONHECIDO"

# Tipo_Fundo do cadastro que NUNCA é usado pra preencher: é o rótulo pós-reforma
# (ICVM555/RCVM175), anacrônico pra qualquer linha caída no buraco pré-2019.
CADASTRO_TIPO_AMBIGUO = "FI"


def load_slim(combined_csv_path: Path) -> pd.DataFrame:
    """Carrega só as 3 colunas necessárias, com dtypes enxutos."""
    print(f"Lendo {combined_csv_path} ...")
    t0 = time.time()
    df = pd.read_csv(
        combined_csv_path,
        usecols=["CNPJ_FUNDO", "DT_COMPTC", "TP_FUNDO"],
        dtype={"CNPJ_FUNDO": "category", "TP_FUNDO": "category"},
        parse_dates=["DT_COMPTC"],
    )
    print(f"  {len(df):,} linhas em {time.time() - t0:.0f}s")
    return df


def backfill_tp_fundo(df: pd.DataFrame, gap_threshold_days: int = GAP_THRESHOLD_DAYS) -> pd.DataFrame:
    """Preenche TP_FUNDO ausente com o vizinho conhecido mais próximo no tempo,
    por fundo (CNPJ_FUNDO), desde que a lacuna seja curta. Lacunas longas viram
    `UNKNOWN` em vez de inferidas.

    Retorna uma cópia com as colunas TP_FUNDO_ORIGINAL, TP_FUNDO_CORRIGIDO,
    TP_FUNDO_FONTE (original | preenchido_proximo | desconhecido).
    """
    df = df.sort_values(["CNPJ_FUNDO", "DT_COMPTC"]).reset_index(drop=True)
    known = df["TP_FUNDO"].notna()

    df["_last_tp"] = df["TP_FUNDO"].where(known)
    df["_last_date"] = df["DT_COMPTC"].where(known)
    df["_next_tp"] = df["TP_FUNDO"].where(known)
    df["_next_date"] = df["DT_COMPTC"].where(known)

    grp = df.groupby("CNPJ_FUNDO", sort=False, observed=True)
    df["_last_tp"] = grp["_last_tp"].ffill()
    df["_last_date"] = grp["_last_date"].ffill()
    df["_next_tp"] = grp["_next_tp"].bfill()
    df["_next_date"] = grp["_next_date"].bfill()

    gap_before = (df["DT_COMPTC"] - df["_last_date"]).dt.days
    gap_after = (df["_next_date"] - df["DT_COMPTC"]).dt.days

    use_before = gap_before.le(gap_after.fillna(gap_before.max() + 1)) & gap_before.le(gap_threshold_days)
    use_after = ~use_before & gap_after.le(gap_threshold_days)

    corrected = df["TP_FUNDO"].astype(object)
    fonte = pd.Series("original", index=df.index, dtype=object)

    missing = ~known
    fill_before = missing & use_before
    fill_after = missing & use_after & ~fill_before
    still_missing = missing & ~fill_before & ~fill_after

    corrected[fill_before] = df.loc[fill_before, "_last_tp"].astype(object)
    fonte[fill_before] = "preenchido_proximo"

    corrected[fill_after] = df.loc[fill_after, "_next_tp"].astype(object)
    fonte[fill_after] = "preenchido_proximo"

    corrected[still_missing] = UNKNOWN
    fonte[still_missing] = "desconhecido"

    out = df[["CNPJ_FUNDO", "DT_COMPTC", "TP_FUNDO"]].rename(columns={"TP_FUNDO": "TP_FUNDO_ORIGINAL"})
    out["TP_FUNDO_CORRIGIDO"] = corrected.values
    out["TP_FUNDO_FONTE"] = fonte.values
    return out


def _normalize_cnpj(series: pd.Series) -> pd.Series:
    """Só dígitos, zero-padded a 14 posições — mesmo formato dos dois lados."""
    return series.astype(str).str.replace(r"\D", "", regex=True).str.zfill(14)


def load_cadastro_lookup(registro_fundo_path: Path) -> pd.Series:
    """CNPJ (14 dígitos) -> Tipo_Fundo, a partir do cadastro consolidado da CVM."""
    reg = pd.read_csv(
        registro_fundo_path,
        delimiter=";",
        encoding="ISO-8859-1",
        usecols=["CNPJ_Fundo", "Tipo_Fundo"],
        dtype=str,
    )
    reg["cnpj_norm"] = _normalize_cnpj(reg["CNPJ_Fundo"])
    lookup = reg.set_index("cnpj_norm")["Tipo_Fundo"]
    return lookup[~lookup.index.duplicated(keep="first")]


def apply_cadastro_estrutural(result: pd.DataFrame, cadastro_lookup: pd.Series) -> pd.DataFrame:
    """Preenche o que ainda ficou `DESCONHECIDO` usando o Tipo_Fundo do cadastro,
    mas só quando o tipo cadastral não é o rótulo ambíguo pós-reforma ("FI").
    """
    still_unknown = result["TP_FUNDO_FONTE"] == "desconhecido"
    if not still_unknown.any():
        return result

    cnpj_norm = _normalize_cnpj(result.loc[still_unknown, "CNPJ_FUNDO"])
    cadastro_tipo = cnpj_norm.map(cadastro_lookup)

    recoverable = cadastro_tipo.notna() & (cadastro_tipo != CADASTRO_TIPO_AMBIGUO)
    idx = cadastro_tipo[recoverable].index

    result.loc[idx, "TP_FUNDO_CORRIGIDO"] = cadastro_tipo[recoverable].values
    result.loc[idx, "TP_FUNDO_FONTE"] = "cadastro_estrutural"
    return result


def main() -> None:
    df = load_slim(COMBINED_DATA_PATH)

    print(
        "Aplicando correção por vizinho mais próximo (threshold = "
        f"{GAP_THRESHOLD_DAYS} dias) ..."
    )
    t0 = time.time()
    result = backfill_tp_fundo(df)
    print(f"  concluído em {time.time() - t0:.0f}s")

    print(f"\nCruzando desconhecidos com o cadastro ({REGISTRO_FUNDO_PATH}) ...")
    t0 = time.time()
    cadastro_lookup = load_cadastro_lookup(REGISTRO_FUNDO_PATH)
    result = apply_cadastro_estrutural(result, cadastro_lookup)
    print(f"  concluído em {time.time() - t0:.0f}s")

    print("\nResumo por fonte:")
    print(result["TP_FUNDO_FONTE"].value_counts())

    os.makedirs(OUTPUT_PATH.parent, exist_ok=True)
    result.to_csv(OUTPUT_PATH, index=False)
    print(f"\nSalvo em {OUTPUT_PATH} ({len(result):,} linhas)")


if __name__ == "__main__":
    main()
