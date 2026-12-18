"""Router FastAPI do bloco "IBOV".

Liga a composição do Ibovespa (snapshot em ``data_lake/b3/ibov/composition/``) às
companhias dos balanços CVM via o mapa ticker → cd_cvm gerado por
``data.processors.ibov.ticker_map``, e cruza com o Balanço (``bp_timeseries.csv``) e a
DRE/DVA (``dre_timeseries.csv``, valores LTM).

    GET /api/ibov/composition   tickers do índice + empresa CVM associada
    GET /api/ibov/analytics     fundamentos por empresa + concentração, setores e
                                look-through ponderado pelo peso no índice

Sem preço não há valor de mercado, então o "look-through" é a média (e a mediana)
dos indicadores PONDERADA pelo peso no índice — não a soma proporcional dos balanços.
"""
from __future__ import annotations

import math
import re
from pathlib import Path

import numpy as np
import pandas as pd
from fastapi import APIRouter, HTTPException

router = APIRouter(prefix="/api/ibov", tags=["ibov"])

_ROOT = Path(__file__).parent.parent
IBOV_DIR = _ROOT / "data_lake" / "b3" / "ibov"
CVM_DIR = _ROOT / "data_lake" / "cvm" / "balancos_cia_aberta" / "processed"

# Balanço mais antigo que isto (vs. o mais recente do índice) é marcado como defasado.
_STALE_DAYS = 100

_CACHE: dict[str, object] = {}


def _cached(name: str, loader):
    if name not in _CACHE:
        _CACHE[name] = loader()
    return _CACHE[name]


def _composition() -> tuple[str, pd.DataFrame]:
    def load():
        files = sorted((IBOV_DIR / "composition").glob("ibov_decomposition_*.csv"))
        if not files:
            return "", pd.DataFrame()
        m = re.search(r"(\d{4})_(\d{2})_(\d{2})", files[-1].name)
        date = "-".join(m.groups()) if m else files[-1].stem
        df = pd.read_csv(files[-1])
        df["ticker"] = df["ticker"].astype(str).str.strip().str.upper()
        df["weight"] = df["weight"] / df["weight"].sum()
        return date, df
    return _cached("composition", load)


def _ticker_map() -> pd.DataFrame:
    def load():
        path = IBOV_DIR / "processed" / "ibov_ticker_map.csv"
        return pd.read_csv(path, dtype={"cd_cvm": str}) if path.exists() else pd.DataFrame()
    return _cached("ticker_map", load)


def _csv(name: str, dtype: dict) -> pd.DataFrame:
    def load():
        path = CVM_DIR / name
        return pd.read_csv(path, dtype=dtype) if path.exists() else pd.DataFrame()
    return _cached(name, load)


def _num(v) -> float | None:
    """Float JSON-safe: NaN/inf/None → None."""
    if v is None:
        return None
    try:
        f = float(v)
    except (TypeError, ValueError):
        return None
    return f if math.isfinite(f) else None


def _ratio(a, b, positive_den: bool = False) -> float | None:
    a, b = _num(a), _num(b)
    if a is None or b is None or b == 0 or (positive_den and b < 0):
        return None
    return a / b


def _merged() -> tuple[str, pd.DataFrame]:
    """Composição + mapa ticker → empresa."""
    date, comp = _composition()
    if comp.empty:
        raise HTTPException(status_code=503, detail="composição do IBOV não encontrada")
    tmap = _ticker_map()
    if tmap.empty:
        comp = comp.assign(cd_cvm=None, denom_cia=None, setor=None, financeira=False, match_method="")
        return date, comp
    df = comp.merge(tmap.drop(columns=["cnpj", "setor_cvm"], errors="ignore"), on="ticker", how="left")
    df["financeira"] = df["financeira"].fillna(False).astype(bool)
    df["match_method"] = df["match_method"].fillna("")
    return date, df


@router.get("/composition")
def composition() -> dict:
    date, df = _merged()
    rows = [
        {
            "ticker": r.ticker,
            "weight": _num(r.weight),
            "position": _num(r.position),
            "cd_cvm": None if pd.isna(r.cd_cvm) else str(r.cd_cvm),
            "denom_cia": None if pd.isna(r.denom_cia) else str(r.denom_cia),
            "setor": None if pd.isna(r.setor) else str(r.setor),
            "financeira": bool(r.financeira),
            "match_method": r.match_method,
        }
        for r in df.sort_values("weight", ascending=False).itertuples()
    ]
    return {"date": date, "rows": rows}


# ── Fundamentos por empresa ─────────────────────────────────────────────────

def _pick_scope(dates_by_scope: dict[str, str], prefer: str = "con") -> str:
    """Escopo com a data mais recente; empate → `prefer`. Empresas alternam entre
    consolidado e individual ao longo do tempo (passam a consolidar, deixam de ter
    controladas), então o escopo é escolhido pela atualidade, não fixo."""
    return max(dates_by_scope, key=lambda s: (dates_by_scope[s], s == prefer))


def _pick_scope(dates_by_scope: dict[str, str], prefer: str = "con") -> str:
    """Escopo com a data mais recente; empate → `prefer`. Empresas alternam entre
    consolidado e individual ao longo do tempo (passam a consolidar, deixam de ter
    controladas), então o escopo é escolhido pela atualidade, não fixo."""
    return max(dates_by_scope, key=lambda s: (dates_by_scope[s], s == prefer))


def _bp_snapshot(cd_cvms: set[str]) -> dict[str, dict]:
    """Último balanço de cada empresa, no escopo mais atual (consolidado no empate)."""
    bp = _csv("bp_timeseries.csv", {"cd_cvm": str, "cd_conta": str})
    if bp.empty:
        return {}
    bp = bp[bp["cd_cvm"].isin(cd_cvms)]
    out: dict[str, dict] = {}
    for cd, g in bp.groupby("cd_cvm"):
        totals = g[(g["cd_conta"] == "1") & (g["vl_reais"] > 0)]
        if totals.empty:
            continue
        scope = _pick_scope(totals.groupby("scope")["dt_fim_exerc"].max().to_dict())
        date = totals.loc[totals["scope"] == scope, "dt_fim_exerc"].max()
        g = g[(g["scope"] == scope) & (g["dt_fim_exerc"] == date)]
        val = dict(zip(g["cd_conta"], g["vl_reais"]))
        pl = g.loc[g["is_pl"] == True, "vl_reais"]  # noqa: E712
        out[cd] = {
            "scope": scope,
            "dt_balanco": date,
            "ativo": val.get("1"),
            "pl": pl.iloc[0] if len(pl) else None,
            "caixa": sum(v for k, v in val.items() if k in ("1.01.01", "1.01.02")) or None,
            "divida_bruta": sum(v for k, v in val.items() if k in ("2.01.04", "2.02.01")) or None,
        }
    return out


def _dre_snapshot(cd_cvms: set[str], bp: dict[str, dict]) -> dict[str, dict]:
    """LTM de cada item até a data do balanço, no escopo mais atual (o do balanço no empate)."""
    dre = _csv("dre_timeseries.csv", {"cd_cvm": str, "cd_conta": str})
    if dre.empty:
        return {}
    dre = dre[dre["cd_cvm"].isin(cd_cvms) & dre["ltm"].notna()]
    out: dict[str, dict] = {}
    for cd, g in dre.groupby("cd_cvm"):
        snap = bp.get(cd)
        if snap:
            g = g[g["dt_fim_exerc"] <= snap["dt_balanco"]]
        if g.empty:
            continue
        scope = _pick_scope(
            g.groupby("scope")["dt_fim_exerc"].max().to_dict(),
            prefer=snap["scope"] if snap else "con",
        )
        g = g[g["scope"] == scope]
        date = g["dt_fim_exerc"].max()
        g = g[g["dt_fim_exerc"] == date]
        out[cd] = {"dt_dre": date, **dict(zip(g["item"], g["ltm"]))}
    return out


def _company_rows(df: pd.DataFrame) -> list[dict]:
    """Uma linha por empresa (pesos somados entre classes, ex.: PETR3 + PETR4)."""
    matched = df[df["cd_cvm"].notna()]
    groups = matched.groupby("cd_cvm")
    cd_cvms = set(groups.groups)
    bp = _bp_snapshot(cd_cvms)
    dre = _dre_snapshot(cd_cvms, bp)

    rows = []
    for cd, g in groups:
        b, d = bp.get(cd, {}), dre.get(cd, {})
        fin = bool(g["financeira"].iloc[0])
        ativo, pl = _num(b.get("ativo")), _num(b.get("pl"))
        receita, ebit, da, lucro = (_num(d.get(k)) for k in ("receita", "ebit", "da", "lucro_liquido"))
        ebitda = ebit + (da or 0.0) if ebit is not None else None
        caixa, divida = _num(b.get("caixa")), _num(b.get("divida_bruta"))
        dl = (divida or 0.0) - (caixa or 0.0) if divida is not None else None
        passivo = ativo - pl if ativo is not None and pl is not None else None

        rows.append({
            "cd_cvm": cd,
            "denom_cia": str(g["denom_cia"].iloc[0]),
            "tickers": sorted(g["ticker"].tolist()),
            "setor": str(g["setor"].iloc[0]),
            "financeira": fin,
            "weight": float(g["weight"].sum()),
            "scope": b.get("scope"),
            "dt_balanco": b.get("dt_balanco"),
            "dt_dre": d.get("dt_dre"),
            "ativo": ativo,
            "pl": pl,
            "receita_ltm": receita,
            "lucro_ltm": lucro,
            "roe": _ratio(lucro, pl, positive_den=True),
            "passivo_pl": _ratio(passivo, pl, positive_den=True),
            # Indicadores de empresa operacional: não se aplicam a bancos/seguradoras.
            "ebitda_ltm": None if fin else ebitda,
            "divida_bruta": None if fin else divida,
            "divida_liquida": None if fin else dl,
            "margem_ebitda": None if fin else _ratio(ebitda, receita, positive_den=True),
            "margem_liquida": None if fin else _ratio(lucro, receita, positive_den=True),
            "dl_ebitda": None if fin else _ratio(dl, ebitda, positive_den=True),
        })

    latest = max((r["dt_balanco"] for r in rows if r["dt_balanco"]), default=None)
    for r in rows:
        r["defasado"] = bool(
            latest and r["dt_balanco"]
            and (pd.Timestamp(latest) - pd.Timestamp(r["dt_balanco"])).days > _STALE_DAYS
        )
    return sorted(rows, key=lambda r: -r["weight"])


# ── Agregados ───────────────────────────────────────────────────────────────

def _concentration(weights: pd.Series) -> dict:
    w = weights.sort_values(ascending=False)
    w = w / w.sum()
    hhi = float((w ** 2).sum())
    return {
        "n": int(len(w)),
        "top5": float(w.head(5).sum()),
        "top10": float(w.head(10).sum()),
        "hhi": hhi,
        "n_efetivo": 1.0 / hhi if hhi else None,
    }


def _weighted_median(values: np.ndarray, weights: np.ndarray) -> float:
    order = np.argsort(values)
    v, w = values[order], weights[order]
    cum = np.cumsum(w) / w.sum()
    return float(v[np.searchsorted(cum, 0.5)])


_LOOK_THROUGH_METRICS = {
    "todas": ["roe", "passivo_pl"],
    "nao_financeiras": ["roe", "passivo_pl", "margem_ebitda", "margem_liquida", "dl_ebitda"],
    "financeiras": ["roe", "passivo_pl"],
}


def _look_through(companies: list[dict]) -> dict:
    """Indicadores ponderados pelo peso no índice, por grupo, com cobertura."""
    groups = {
        "todas": companies,
        "nao_financeiras": [c for c in companies if not c["financeira"]],
        "financeiras": [c for c in companies if c["financeira"]],
    }
    out = {}
    for name, comps in groups.items():
        total_w = sum(c["weight"] for c in comps)
        metrics = {}
        for m in _LOOK_THROUGH_METRICS[name]:
            pairs = [(c[m], c["weight"]) for c in comps if c[m] is not None]
            if not pairs:
                metrics[m] = {"media": None, "mediana": None, "cobertura": 0.0}
                continue
            v = np.array([p[0] for p in pairs], dtype=float)
            w = np.array([p[1] for p in pairs], dtype=float)
            metrics[m] = {
                "media": float(np.average(v, weights=w)),
                "mediana": _weighted_median(v, w),
                "cobertura": float(w.sum() / total_w) if total_w else 0.0,
            }
        out[name] = {"peso": total_w, "n": len(comps), "metrics": metrics}
    return out


@router.get("/analytics")
def analytics() -> dict:
    date, df = _merged()
    companies = _company_rows(df)

    by_company = pd.Series({c["cd_cvm"]: c["weight"] for c in companies})
    setores = (
        df.assign(setor=df["setor"].fillna("Sem associação"))
        .groupby("setor")["weight"].sum().sort_values(ascending=False)
    )

    return {
        "date": date,
        "matched_weight": float(df.loc[df["cd_cvm"].notna(), "weight"].sum()),
        "concentracao": {
            "tickers": _concentration(df.set_index("ticker")["weight"]),
            "empresas": _concentration(by_company) if len(by_company) else None,
        },
        "setores": [{"setor": s, "weight": float(w)} for s, w in setores.items()],
        "look_through": _look_through(companies),
        "companies": [{k: (_num(v) if isinstance(v, float) else v) for k, v in c.items()} for c in companies],
    }
