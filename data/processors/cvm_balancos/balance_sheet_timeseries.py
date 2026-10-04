"""Consolida os balanços patrimoniais da CVM numa série temporal trimestral, tidy.

Lê os CSVs CRUS baixados por ``data.collectors.cvm.cvm_balancos_data`` (DFP anual +
ITR trimestral; Balanço Patrimonial Ativo/Passivo; consolidado/individual) e produz
dois arquivos compactos que o backend serve ao front (bloco "Valuation e Crédito"):

    data_lake/cvm/balancos_cia_aberta/processed/bp_timeseries.csv
        tidy long: uma linha por (empresa, escopo, data-fim-exercício, conta)
        colunas: cnpj, cd_cvm, denom_cia, scope, side, dt_fim_exerc, quarter,
                 cd_conta, ds_conta, level, is_pl, vl_reais

    data_lake/cvm/balancos_cia_aberta/processed/bp_companies.csv
        índice de empresas: cnpj, cd_cvm, denom_cia, scopes, n_periodos,
                             primeiro, ultimo

Decisões de consolidação:
  - Só o snapshot corrente de cada documento (ORDEM_EXERC = ÚLTIMO); o comparativo
    PENÚLTIMO é descartado pra não duplicar/colidir com o documento do ano anterior.
  - Balanço é estoque na data: a série "ao longo do tempo" é VL_CONTA por DT_FIM_EXERC.
    DFP fornece os fechamentos (31/12) e ITR os trimestres intermediários (31/03,
    30/06, 30/09) — juntos dão a série trimestral.
  - Só contas padronizadas (ST_CONTA_FIXA = S) de nível ≤ 2 — os grandes blocos do
    balanço (Ativo Total, Ativo/Passivo Circulante e Não Circulante, Patrimônio
    Líquido, ...) — mais as de nível 3 de caixa/aplicações (1.01.01, 1.01.02) e
    empréstimos CP/LP (2.01.04, 2.02.01), base da Dívida Líquida (bloco IBOV). O plano de contas é setorial (bancos diferem), então guardamos as
    descrições REAIS; o Patrimônio Líquido é identificado pela descrição, não pelo
    código (no BB, p.ex., o PL fica em 2.07, não 2.03).
  - Valores normalizados pra reais absolutos a partir de ESCALA_MOEDA (MIL → ×1000).
  - Em refilings, mantém a maior VERSAO de cada (empresa, escopo, conta, período).

Uso:
    python -m data.processors.cvm_balancos.balance_sheet_timeseries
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
    "ORDEM_EXERC", "DT_FIM_EXERC", "CD_CONTA", "DS_CONTA", "VL_CONTA", "ST_CONTA_FIXA",
]

# BPA = Balanço Patrimonial Ativo; BPP = Balanço Patrimonial Passivo.
_SIDE_BY_STATEMENT = {"BPA": "ativo", "BPP": "passivo"}

# Contas de nível 3 que entram além dos grandes blocos: caixa/aplicações e empréstimos
# de curto/longo prazo — o necessário pra Dívida Bruta/Líquida (plano não-financeiro).
_LEVEL3_ACCOUNTS = {"1.01.01", "1.01.02", "2.01.04", "2.02.01"}


def _is_pl(ds_conta: str) -> bool:
    """True se a descrição é o Patrimônio Líquido (consolidado ou individual)."""
    return norm_desc(ds_conta).startswith("patrimonio liquido")


def _iter_raw_files() -> list[tuple[str, str, Path]]:
    """(statement, scope, path) de cada CSV de balanço cru (BPA/BPP, con/ind, DFP/ITR)."""
    found: list[tuple[str, str, Path]] = []
    for doc in ("DFP", "ITR"):
        doc_dir = RAW_DIR / doc
        if not doc_dir.exists():
            continue
        for path in sorted(doc_dir.glob("*.csv")):
            m = re.search(r"_(BPA|BPP)_(con|ind)_\d{4}\.csv$", path.name)
            if m:
                found.append((m.group(1), m.group(2), path))
    return found


def _load_file(statement: str, scope: str, path: Path) -> pd.DataFrame:
    df = pd.read_csv(path, sep=";", encoding="latin-1", usecols=_USECOLS, low_memory=False)

    df = current_only(df)

    # Só contas padronizadas de nível ≤ 2 (grandes blocos do balanço) + as de dívida/caixa.
    df = df[df["ST_CONTA_FIXA"].astype(str).str.upper() == "S"]
    df["level"] = df["CD_CONTA"].astype(str).str.count(r"\.") + 1
    df = df[(df["level"] <= 2) | df["CD_CONTA"].astype(str).isin(_LEVEL3_ACCOUNTS)]

    df["vl_reais"] = to_reais(df)
    df = df.dropna(subset=["vl_reais", "DT_FIM_EXERC"])

    df["side"] = _SIDE_BY_STATEMENT[statement]
    df["scope"] = scope
    return df


def build() -> pd.DataFrame:
    files = _iter_raw_files()
    if not files:
        raise SystemExit(f"Nenhum CSV de balanço cru em {RAW_DIR} — rode o coletor antes.")

    frames = [_load_file(stmt, scope, path) for stmt, scope, path in files]
    raw = pd.concat(frames, ignore_index=True)

    raw["dt_fim"] = pd.to_datetime(raw["DT_FIM_EXERC"], errors="coerce")
    raw = raw.dropna(subset=["dt_fim"])
    raw = keep_latest_filing(raw, ["CD_CVM", "scope", "side", "dt_fim", "CD_CONTA"])

    out = pd.DataFrame({
        "cnpj": raw["CNPJ_CIA"].astype(str),
        "cd_cvm": raw["CD_CVM"].astype(str).str.strip(),
        "denom_cia": raw["DENOM_CIA"].astype(str).str.strip(),
        "scope": raw["scope"],
        "side": raw["side"],
        "dt_fim_exerc": raw["dt_fim"].dt.strftime("%Y-%m-%d"),
        "quarter": raw["dt_fim"].map(quarter_label),
        "cd_conta": raw["CD_CONTA"].astype(str),
        "ds_conta": raw["DS_CONTA"].astype(str).str.strip(),
        "level": raw["level"].astype(int),
        "is_pl": raw["DS_CONTA"].map(_is_pl),
        "vl_reais": raw["vl_reais"].astype(float),
    })
    out = out.sort_values(["denom_cia", "scope", "side", "dt_fim_exerc", "cd_conta"])
    return out


def companies_index(ts: pd.DataFrame) -> pd.DataFrame:
    """Índice de empresas pra busca/seleção no front."""
    g = ts.groupby("cd_cvm")
    idx = g.agg(
        cnpj=("cnpj", "first"),
        denom_cia=("denom_cia", "first"),
        n_periodos=("dt_fim_exerc", "nunique"),
        primeiro=("dt_fim_exerc", "min"),
        ultimo=("dt_fim_exerc", "max"),
    ).reset_index()
    scopes = (
        ts.groupby("cd_cvm")["scope"].agg(lambda s: ",".join(sorted(set(s)))).rename("scopes")
    )
    idx = idx.merge(scopes, on="cd_cvm")
    return idx.sort_values("denom_cia")


def main() -> None:
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    ts = build()
    idx = companies_index(ts)

    ts_path = OUT_DIR / "bp_timeseries.csv"
    idx_path = OUT_DIR / "bp_companies.csv"
    ts.to_csv(ts_path, index=False, encoding="utf-8")
    idx.to_csv(idx_path, index=False, encoding="utf-8")

    print(f"bp_timeseries: {len(ts):,} linhas, {ts['cd_cvm'].nunique()} empresas -> {ts_path}")
    print(f"bp_companies:  {len(idx):,} empresas -> {idx_path}")
    print(f"períodos: {ts['dt_fim_exerc'].min()} … {ts['dt_fim_exerc'].max()}")


if __name__ == "__main__":
    main()
