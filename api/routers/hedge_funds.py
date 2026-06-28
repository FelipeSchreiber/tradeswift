"""Router FastAPI para dados de hedge funds (dashboard de análise quantitativa)."""
from __future__ import annotations

from pathlib import Path

import pandas as pd
from fastapi import APIRouter

from config import settings

router = APIRouter(prefix="/api/hedge-funds", tags=["hedge_funds"])

# Path para arquivos de dados processados
HEDGE_FUND_DIR = settings.DATA_DIR / "processors" / "funds"


def _load_csv(filename: str) -> pd.DataFrame:
    """Load CSV from hedge_fund_industry directory."""
    path = HEDGE_FUND_DIR / filename
    if not path.exists():
        return pd.DataFrame()
    return pd.read_csv(path)


def _to_records(df: pd.DataFrame) -> list[dict]:
    """Convert DataFrame to list of records."""
    return df.to_dict(orient="records")


def _series_to_json(df: pd.DataFrame, name_col: str, date_col: str, value_col: str) -> dict:
    """Convert DataFrame with dates to JSON format for Plotly."""
    if df.empty:
        return {"title": "N/A", "series": []}

    data = {}
    for name in df[name_col].unique():
        subset = df[df[name_col] == name].sort_values(date_col)
        data[str(name)] = {
            "dates": subset[date_col].astype(str).tolist(),
            "values": subset[value_col].astype(float).tolist(),
        }

    return {"series": data}


@router.get("/fund-table")
def fund_table() -> dict:
    """Return table of active hedge funds with AUM and percent of total."""
    df = _load_csv("cdi_quant_feeder_funds.csv")

    if df.empty:
        return {"title": "Fund Table", "data": []}

    # Get latest date per fund and compute AUM stats
    latest = df.groupby("CNPJ_FUNDO").apply(
        lambda g: g.loc[g["DT_COMPTC"].idxmax()] if not g.empty else None
    ).dropna()

    latest = latest[latest["VL_PATRIM_LIQ"] > 0]
    latest = latest.sort_values("VL_PATRIM_LIQ", ascending=False)

    total_aum = latest["VL_PATRIM_LIQ"].sum()
    latest["AUM_MM"] = (latest["VL_PATRIM_LIQ"] / 1e6).round(2)
    latest["Pct_Total"] = ((latest["VL_PATRIM_LIQ"] / total_aum) * 100).round(2)

    result = []
    for _, row in latest.iterrows():
        result.append({
            "cnpj": str(row.get("CNPJ_FUNDO", "")),
            "name": str(row.get("nome_fundo_42000", "")),
            "aum_mm": float(row["AUM_MM"]),
            "pct_total": float(row["Pct_Total"]),
        })

    return {"title": "Active Quant Funds", "data": result}


@router.get("/top-quant-funds")
def top_quant_funds() -> dict:
    """Return NAV curves for top quant funds by AUM."""
    top = _load_csv("top_funds_quant.csv")
    cdi = _load_csv("cdi_data.csv")

    if top.empty:
        return {"title": "Top Quant Funds", "series": {}}

    top["DT_COMPTC"] = pd.to_datetime(top["DT_COMPTC"])
    cdi["data_90200"] = pd.to_datetime(cdi["data_90200"])

    result = {"series": {}}

    for name in top["fund_name"].unique():
        subset = top[top["fund_name"] == name].sort_values("DT_COMPTC")
        result["series"][str(name)] = {
            "dates": subset["DT_COMPTC"].dt.strftime("%Y-%m-%d").tolist(),
            "values": subset["same_base_VL_QUOTA"].astype(float).tolist(),
        }

    cdi = cdi.sort_values("data_90200")
    result["series"]["CDI"] = {
        "dates": cdi["data_90200"].dt.strftime("%Y-%m-%d").tolist(),
        "values": cdi["indice_di_90200"].astype(float).tolist(),
    }

    return {"title": "Top Quant Funds Performance", "series": result["series"]}


@router.get("/selected-quant-funds")
def selected_quant_funds() -> dict:
    """Return NAV curves for selected quant funds."""
    sel = _load_csv("selected_funds_quant.csv")
    cdi = _load_csv("cdi_data.csv")

    if sel.empty:
        return {"title": "Selected Quant Funds", "series": {}}

    sel["DT_COMPTC"] = pd.to_datetime(sel["DT_COMPTC"])
    cdi["data_90200"] = pd.to_datetime(cdi["data_90200"])

    result = {"series": {}}

    for name in sel["fund_name"].unique():
        subset = sel[sel["fund_name"] == name].sort_values("DT_COMPTC")
        result["series"][str(name)] = {
            "dates": subset["DT_COMPTC"].dt.strftime("%Y-%m-%d").tolist(),
            "values": subset["same_base_VL_QUOTA"].astype(float).tolist(),
        }

    cdi = cdi.sort_values("data_90200")
    result["series"]["CDI"] = {
        "dates": cdi["data_90200"].dt.strftime("%Y-%m-%d").tolist(),
        "values": cdi["indice_di_90200"].astype(float).tolist(),
    }

    return {"title": "Selected Quant Funds Performance", "series": result["series"]}


@router.get("/all-quant-funds")
def all_quant_funds() -> dict:
    """Return NAV curves for all quant funds."""
    all_f = _load_csv("all_funds_quant.csv")
    cdi = _load_csv("cdi_data.csv")

    if all_f.empty:
        return {"title": "All Quant Funds", "series": {}}

    all_f["DT_COMPTC"] = pd.to_datetime(all_f["DT_COMPTC"])
    cdi["data_90200"] = pd.to_datetime(cdi["data_90200"])

    result = {"series": {}}

    for name in all_f["fund_name"].unique():
        subset = all_f[all_f["fund_name"] == name].sort_values("DT_COMPTC")
        result["series"][str(name)] = {
            "dates": subset["DT_COMPTC"].dt.strftime("%Y-%m-%d").tolist(),
            "values": subset["same_base_VL_QUOTA"].astype(float).tolist(),
        }

    cdi = cdi.sort_values("data_90200")
    result["series"]["CDI"] = {
        "dates": cdi["data_90200"].dt.strftime("%Y-%m-%d").tolist(),
        "values": cdi["indice_di_90200"].astype(float).tolist(),
    }

    return {"title": "All Quant Funds Performance", "series": result["series"]}


@router.get("/industry-funds")
def industry_funds() -> dict:
    """Return NAV curves for large industry funds."""
    top_ind = _load_csv("top_funds_industry.csv")
    cdi = _load_csv("cdi_data.csv")

    if top_ind.empty:
        return {"title": "Industry Funds", "series": {}}

    top_ind["DT_COMPTC"] = pd.to_datetime(top_ind["DT_COMPTC"])
    cdi["data_90200"] = pd.to_datetime(cdi["data_90200"])

    result = {"series": {}}

    for name in top_ind["fund_name"].unique():
        subset = top_ind[top_ind["fund_name"] == name].sort_values("DT_COMPTC")
        result["series"][str(name)] = {
            "dates": subset["DT_COMPTC"].dt.strftime("%Y-%m-%d").tolist(),
            "values": subset["same_base_VL_QUOTA"].astype(float).tolist(),
        }

    cdi = cdi.sort_values("data_90200")
    result["series"]["CDI"] = {
        "dates": cdi["data_90200"].dt.strftime("%Y-%m-%d").tolist(),
        "values": cdi["indice_di_90200"].astype(float).tolist(),
    }

    return {"title": "Industry Funds Performance", "series": result["series"]}


@router.get("/aum-time-series")
def aum_time_series() -> dict:
    """Return AUM time series for quant sector."""
    idx = _load_csv("index_master_aum_weighted_pct.csv")

    if idx.empty or "DT_COMPTC" not in idx.columns or "VL_PATRIM_LIQ" not in idx.columns:
        return {"title": "Quant Sector AUM", "series": {}}

    idx["DT_COMPTC"] = pd.to_datetime(idx["DT_COMPTC"])
    idx = idx.sort_values("DT_COMPTC")

    return {
        "title": "Quant Sector AUM Over Time",
        "series": {
            "AUM": {
                "dates": idx["DT_COMPTC"].dt.strftime("%Y-%m-%d").tolist(),
                "values": (idx["VL_PATRIM_LIQ"] / 1e9).astype(float).tolist(),
            }
        },
    }
