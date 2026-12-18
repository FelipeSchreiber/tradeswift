"""Consolida DRE + DVA da CVM numa série trimestral de resultado (acumulado no ano e LTM).

Lê os CSVs CRUS baixados por ``data.collectors.cvm.cvm_balancos_data`` (DFP anual + ITR
trimestral; DRE e DVA; consolidado/individual) e produz:

    data_lake/cvm/balancos_cia_aberta/processed/dre_timeseries.csv
        tidy long: uma linha por (empresa, escopo, data-fim, item)
        colunas: cnpj, cd_cvm, denom_cia, scope, dt_ini_exerc, dt_fim_exerc, quarter,
                 item, cd_conta, ds_conta, ytd, ltm

Itens (``item``):
    receita        3.01 — Receita de Venda (em bancos/seguradoras é a receita de
                   intermediação/seguros: não comparável com não-financeiras)
    ebit           "Resultado Antes do Resultado Financeiro e dos Tributos" (o código
                   varia por plano de contas, então é achado pela descrição)
    lucro_liquido  "Lucro/Prejuízo (Consolidado) do Período" — também pela descrição
                   (3.11 em industriais, 3.09 no Itaú, 3.13 na BB Seguridade, ...)
    da             DVA 7.04.01 Depreciação, Amortização e Exaustão (sinal positivo)

Decisões:
  - Resultado é FLUXO. A ITR traz o trimestre isolado e o acumulado no ano, mas a DVA só
    traz o acumulado — então tudo é trabalhado no ACUMULADO (``ytd``): a linha com o
    DT_INI_EXERC mais antigo para cada data-fim.
  - LTM (últimos 12 meses) = YTD(t) + Exercício(ano anterior) − YTD(t − 1 ano). No
    fechamento do exercício, LTM = YTD. Fica vazio se faltar algum dos termos.
  - Só snapshot corrente (ÚLTIMO), valores em reais absolutos, refiling mais recente.
  - (Empresa, escopo, data) com todas as contas zeradas é descartado (placeholder).
  - (Empresa, escopo, data) com todas as contas zeradas é descartado (placeholder).

Uso:
    python -m data.processors.cvm_balancos.income_statement_timeseries
"""
from __future__ import annotations

import re
from pathlib import Path

import pandas as pd

from data.processors.cvm_balancos._common import (
    OUT_DIR,
    RAW_DIR,
    current_only,
    keep_latest_filing,
    norm_desc,
    quarter_label,
    to_reais,
)

_USECOLS = [
    "CNPJ_CIA", "DT_REFER", "VERSAO", "DENOM_CIA", "CD_CVM", "ESCALA_MOEDA",
    "ORDEM_EXERC", "DT_INI_EXERC", "DT_FIM_EXERC", "CD_CONTA", "DS_CONTA", "VL_CONTA",
]


def _item_dre(cd_conta: str, ds_conta: str) -> str | None:
    """Classifica uma conta de nível 2 da DRE num item (ou None)."""
    if cd_conta == "3.01":
        return "receita"
    ds = norm_desc(ds_conta)
    if ds.startswith("resultado antes do resultado financeiro"):
        return "ebit"
    if ds.startswith("lucro") and "do periodo" in ds and "antes" not in ds:
        return "lucro_liquido"
    return None


def _iter_raw_files() -> list[tuple[str, str, Path]]:
    """(statement, scope, path) de cada CSV cru de DRE/DVA (con/ind, DFP/ITR)."""
    found: list[tuple[str, str, Path]] = []
    for doc in ("DFP", "ITR"):
        doc_dir = RAW_DIR / doc
        if not doc_dir.exists():
            continue
        for path in sorted(doc_dir.glob("*.csv")):
            m = re.search(r"_(DRE|DVA)_(con|ind)_\d{4}\.csv$", path.name)
            if m:
                found.append((m.group(1), m.group(2), path))
    return found


def _load_file(statement: str, scope: str, path: Path) -> pd.DataFrame:
    df = pd.read_csv(path, sep=";", encoding="latin-1", usecols=_USECOLS, low_memory=False)
    df = current_only(df)
    cd = df["CD_CONTA"].astype(str)

    if statement == "DVA":
        df = df[cd == "7.04.01"].copy()
        df["item"] = "da"
    else:
        df = df[cd.str.count(r"\.") == 1].copy()
        df["item"] = [_item_dre(c, d) for c, d in zip(df["CD_CONTA"].astype(str), df["DS_CONTA"])]
        df = df.dropna(subset=["item"])

    df["vl_reais"] = to_reais(df)
    df["dt_ini"] = pd.to_datetime(df["DT_INI_EXERC"], errors="coerce")
    df["dt_fim"] = pd.to_datetime(df["DT_FIM_EXERC"], errors="coerce")
    df = df.dropna(subset=["vl_reais", "dt_ini", "dt_fim"])

    # Acumulado no ano: para cada (empresa, item, data-fim), a linha que começa mais cedo.
    df = df.sort_values("dt_ini").drop_duplicates(
        subset=["CD_CVM", "DT_REFER", "VERSAO", "item", "dt_fim"], keep="first"
    )
    df["scope"] = scope
    return df


def _add_ltm(df: pd.DataFrame) -> pd.DataFrame:
    """LTM = YTD(t) + Exercício(ano anterior) − YTD(t − 1 ano)."""
    key = ["cd_cvm", "scope", "item"]
    ytd = df.set_index(key + ["dt_fim"])["ytd"]
    ytd = ytd[~ytd.index.duplicated(keep="last")]

    def lookup(rows: pd.DataFrame, dates: pd.Series) -> pd.Series:
        idx = pd.MultiIndex.from_arrays([rows[k] for k in key] + [dates])
        return pd.Series(ytd.reindex(idx).to_numpy(), index=rows.index)

    full_year = (df["dt_fim"] - df["dt_ini"]).dt.days >= 360
    prev_same = lookup(df, df["dt_fim"] - pd.DateOffset(years=1))
    prev_fy = lookup(df, df["dt_ini"] - pd.Timedelta(days=1))
    df["ltm"] = df["ytd"].where(full_year, df["ytd"] + prev_fy - prev_same)
    return df


def build() -> pd.DataFrame:
    files = _iter_raw_files()
    if not files:
        raise SystemExit(f"Nenhum CSV de DRE/DVA cru em {RAW_DIR} — rode o coletor com DRE,DVA.")

    raw = pd.concat([_load_file(s, sc, p) for s, sc, p in files], ignore_index=True)
    raw = keep_latest_filing(raw, ["CD_CVM", "scope", "item", "dt_fim"])

    # Documentos "vazios" (todas as contas zeradas, ex.: consolidado de quem ainda não
    # consolidava) envenenariam o LTM — descarta o (empresa, escopo, data) inteiro.
    nonzero = raw.groupby(["CD_CVM", "scope", "dt_fim"])["vl_reais"].transform(lambda v: (v != 0).any())
    raw = raw[nonzero]

    # Documentos "vazios" (todas as contas zeradas, ex.: consolidado de quem ainda não
    # consolidava) envenenariam o LTM — descarta o (empresa, escopo, data) inteiro.
    nonzero = raw.groupby(["CD_CVM", "scope", "dt_fim"])["vl_reais"].transform(lambda v: (v != 0).any())
    raw = raw[nonzero]

    out = pd.DataFrame({
        "cnpj": raw["CNPJ_CIA"].astype(str),
        "cd_cvm": raw["CD_CVM"].astype(str).str.strip(),
        "denom_cia": raw["DENOM_CIA"].astype(str).str.strip(),
        "scope": raw["scope"],
        "dt_ini": raw["dt_ini"],
        "dt_fim": raw["dt_fim"],
        "item": raw["item"],
        "cd_conta": raw["CD_CONTA"].astype(str),
        "ds_conta": raw["DS_CONTA"].astype(str).str.strip(),
        # D&A vem negativo na DVA (é uma dedução do valor adicionado): guarda positivo.
        "ytd": raw["vl_reais"].where(raw["item"] != "da", raw["vl_reais"].abs()).astype(float),
    })
    out = _add_ltm(out)

    out["quarter"] = out["dt_fim"].map(quarter_label)
    out["dt_ini_exerc"] = out["dt_ini"].dt.strftime("%Y-%m-%d")
    out["dt_fim_exerc"] = out["dt_fim"].dt.strftime("%Y-%m-%d")
    cols = [
        "cnpj", "cd_cvm", "denom_cia", "scope", "dt_ini_exerc", "dt_fim_exerc", "quarter",
        "item", "cd_conta", "ds_conta", "ytd", "ltm",
    ]
    return out[cols].sort_values(["denom_cia", "scope", "item", "dt_fim_exerc"])


def main() -> None:
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    ts = build()
    path = OUT_DIR / "dre_timeseries.csv"
    ts.to_csv(path, index=False, encoding="utf-8")
    print(f"dre_timeseries: {len(ts):,} linhas, {ts['cd_cvm'].nunique()} empresas -> {path}")
    print(f"períodos: {ts['dt_fim_exerc'].min()} … {ts['dt_fim_exerc'].max()}")
    print(ts.groupby("item")["ltm"].apply(lambda s: f"{s.notna().mean():.0%} com LTM").to_string())


if __name__ == "__main__":
    main()
