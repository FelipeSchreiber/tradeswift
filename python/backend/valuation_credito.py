"""Router FastAPI do bloco "Valuation e Crédito".

Serve os balanços patrimoniais (BP) das companhias abertas brasileiras a partir dos
dados abertos da CVM (DFP anual + ITR trimestral), já consolidados numa série temporal
trimestral por ``data.processors.cvm_balancos.balance_sheet_timeseries``.

    GET /api/valuation-credito/companies        índice de empresas (busca)
    GET /api/valuation-credito/balance-sheet    BP de uma empresa ao longo do tempo
"""
from __future__ import annotations

from pathlib import Path

import numpy as np
import pandas as pd
from fastapi import APIRouter, HTTPException, Query

router = APIRouter(prefix="/api/valuation-credito", tags=["valuation-credito"])

PROCESSED_DIR = (
    Path(__file__).parent.parent
    / "data_lake" / "cvm" / "balancos_cia_aberta" / "processed"
)

_TS_DTYPE = {"cnpj": str, "cd_cvm": str, "cd_conta": str, "quarter": str}
_CACHE: dict[str, pd.DataFrame] = {}


def _load(name: str, dtype: dict | None = None) -> pd.DataFrame:
    if name not in _CACHE:
        path = PROCESSED_DIR / name
        _CACHE[name] = (
            pd.read_csv(path, dtype=dtype or {}) if path.exists() else pd.DataFrame()
        )
    return _CACHE[name]


def _companies() -> pd.DataFrame:
    return _load("bp_companies.csv", {"cnpj": str, "cd_cvm": str})


def _timeseries() -> pd.DataFrame:
    return _load("bp_timeseries.csv", _TS_DTYPE)


def _clean(values) -> list:
    """Floats JSON-safe: NaN/inf → None."""
    out = []
    for v in values:
        out.append(None if v is None or not np.isfinite(v) else round(float(v), 2))
    return out


@router.get("/companies")
def companies(q: str = "", limit: int = Query(default=300, ge=1, le=2000)) -> dict:
    """Empresas com balanço disponível {cd_cvm, cnpj, denom_cia, scopes, período}."""
    df = _companies()
    if df.empty:
        return {"companies": [], "total": 0}

    if q:
        ql = q.strip().lower()
        mask = (
            df["denom_cia"].str.lower().str.contains(ql, regex=False, na=False)
            | df["cnpj"].str.lower().str.contains(ql, regex=False, na=False)
            | df["cd_cvm"].astype(str).str.contains(ql, regex=False, na=False)
        )
        df = df[mask]

    total = len(df)
    df = df.sort_values("n_periodos", ascending=False).head(limit)
    df = df.sort_values("denom_cia")
    companies = [
        {
            "cd_cvm": str(r.cd_cvm),
            "cnpj": str(r.cnpj),
            "name": str(r.denom_cia),
            "scopes": str(r.scopes).split(","),
            "n_periodos": int(r.n_periodos),
            "primeiro": str(r.primeiro),
            "ultimo": str(r.ultimo),
        }
        for r in df.itertuples()
    ]
    return {"companies": companies, "total": total}


def _series_on_dates(sub: pd.DataFrame, dates: list[str]) -> list[float | None]:
    """Valores de `sub` (uma conta) alinhados ao eixo de datas (faltante → None)."""
    by_date = dict(zip(sub["dt_fim_exerc"], sub["vl_reais"]))
    return _clean([by_date.get(d) for d in dates])


@router.get("/balance-sheet")
def balance_sheet(cd_cvm: str, scope: str = "con") -> dict:
    """Balanço patrimonial de uma companhia ao longo do tempo (trimestral).

    Valores em reais absolutos. O eixo de tempo é ancorado nos períodos em que a
    empresa reporta o Ativo Total no escopo pedido; `scope` cai pro disponível se o
    pedido não existir (nem toda empresa publica consolidado).
    """
    ts = _timeseries()
    if ts.empty:
        raise HTTPException(status_code=503, detail="base de balanços não processada")

    comp = ts[ts["cd_cvm"].astype(str) == str(cd_cvm)]
    if comp.empty:
        raise HTTPException(status_code=404, detail="empresa não encontrada")

    scopes = sorted(comp["scope"].unique().tolist())
    if scope not in scopes:
        scope = scopes[0]
    comp = comp[comp["scope"] == scope]

    ativo = comp[comp["side"] == "ativo"]
    passivo = comp[comp["side"] == "passivo"]

    # Eixo de tempo: períodos em que há Ativo Total (coluna-vertebral do balanço).
    backbone = ativo[ativo["cd_conta"] == "1"].sort_values("dt_fim_exerc")
    if backbone.empty:
        backbone = (
            comp[["dt_fim_exerc", "quarter"]].drop_duplicates().sort_values("dt_fim_exerc")
        )
    dates = backbone["dt_fim_exerc"].tolist()
    date_to_q = dict(zip(comp["dt_fim_exerc"], comp["quarter"]))
    quarters = [date_to_q.get(d, d) for d in dates]

    def account_series(side_df: pd.DataFrame, predicate) -> list[dict]:
        # Agrupa por CÓDIGO da conta (não por descrição): o plano de contas é
        # setorial e algumas empresas (bancos) reclassificam a descrição ao longo
        # dos anos. Rotula com a descrição do período mais recente.
        rows = side_df[predicate(side_df)]
        out = []
        for cd, g in rows.groupby("cd_conta", sort=True):
            g = g.sort_values("dt_fim_exerc")
            out.append({
                "cd_conta": str(cd),
                "ds_conta": str(g["ds_conta"].iloc[-1]),
                "values": _series_on_dates(g, dates),
            })
        return out

    ativo_total = _series_on_dates(ativo[ativo["cd_conta"] == "1"], dates)
    passivo_total = _series_on_dates(passivo[passivo["cd_conta"] == "2"], dates)
    pl_rows = passivo[passivo["is_pl"] == True]  # noqa: E712
    patrimonio = _series_on_dates(pl_rows, dates)

    # Passivo de terceiros (dívida+obrigações) = Passivo Total − Patrimônio Líquido.
    # Fallback do Passivo Total: o Ativo Total (balanço fecha: Ativo = Passivo).
    pt = [p if p is not None else a for p, a in zip(passivo_total, ativo_total)]
    terceiros = _clean([
        (p - e) if (p is not None and e is not None) else None
        for p, e in zip(pt, patrimonio)
    ])

    return {
        "cd_cvm": str(cd_cvm),
        "cnpj": str(comp["cnpj"].iloc[0]),
        "denom_cia": str(comp["denom_cia"].iloc[0]),
        "scope": scope,
        "scopes": scopes,
        "unidade": "R$",
        "dates": dates,
        "quarters": quarters,
        "ativo_total": ativo_total,
        "passivo_total": _clean(pt),
        "patrimonio_liquido": patrimonio,
        "passivo_terceiros": terceiros,
        # Composição (contas de nível 2) — somam ao total de cada lado.
        "ativo_composicao": account_series(ativo, lambda d: d["level"] == 2),
        "passivo_composicao": account_series(passivo, lambda d: d["level"] == 2),
    }
