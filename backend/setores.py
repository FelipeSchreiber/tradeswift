"""Router FastAPI para o bloco "Setores" (visões consolidadas por setor da economia)."""
from __future__ import annotations

from pathlib import Path

import pandas as pd
from fastapi import APIRouter

router = APIRouter(prefix="/api/setores", tags=["setores"])

FUNDS_DIR = Path(__file__).parent.parent / "data" / "processors" / "funds"


def _load_csv(filename: str) -> pd.DataFrame:
    path = FUNDS_DIR / filename
    if not path.exists():
        return pd.DataFrame()
    return pd.read_csv(path)


@router.get("/industria-fundos/aum-por-categoria")
def aum_por_categoria() -> dict:
    """AUM (patrimônio líquido) por categoria de fundo, mês a mês.

    Só conta Master + Principal (`aum_by_category.py` já exclui Feeders da soma,
    pra não contar o mesmo dinheiro duas vezes numa cadeia master-feeder).

    O AUM de fundos DESCONHECIDO fica fora da pilha por categoria (não dá pra saber
    em qual categoria contar), mas entra como `total` (linha de referência, inclui
    desconhecidos) + `unknown_pct`/`unknown_aum_bi` por mês — sem isso o gráfico
    subestimaria o tamanho real da indústria sempre que o desconhecido for grande
    (ex.: pré-2019), igual já corrigimos no gráfico de contagem de fundos.
    """
    df = _load_csv("aum_by_category.csv")
    unknown = _load_csv("aum_unknown_pct.csv")
    if df.empty:
        return {"title": "AUM da Indústria de Fundos por Categoria", "series": {}}

    series = {}
    for categoria in df["CATEGORIA"].unique():
        subset = df[df["CATEGORIA"] == categoria].sort_values("year_month")
        series[str(categoria)] = {
            "dates": subset["year_month"].astype(str).tolist(),
            "values": (subset["aum_total"] / 1e9).astype(float).round(3).tolist(),
        }

    total = {}
    if not unknown.empty:
        unknown = unknown.sort_values("year_month")
        total = {
            "dates": unknown["year_month"].astype(str).tolist(),
            "values": (unknown["aum_total"] / 1e9).astype(float).round(3).tolist(),
            "unknown_pct": unknown["pct_desconhecido"].astype(float).tolist(),
            "unknown_aum_bi": (unknown["aum_desconhecido"] / 1e9).astype(float).round(3).tolist(),
        }

    return {
        "title": "AUM da Indústria de Fundos por Categoria (R$ bi)",
        "series": series,
        "total": total,
    }
