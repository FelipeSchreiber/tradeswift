"""Fundos CVM como objetos-estratégia para o pipe genérico de avaliação.

Cada fundo CVM vira uma *estratégia* no mesmo formato que os modelos simulados
(``simulate_strategies``): um objeto ``{id, name, model, description, params,
returns:[{date, return}]}``. Os retornos diários são a variação percentual da
cota (``VL_QUOTA``) reportada à CVM.

A base é o CSV ``cdi_quant_feeder_funds.csv`` (colunas CVM: ``CNPJ_FUNDO``,
``DT_COMPTC``, ``VL_QUOTA`` e o nome cadastral ``nome_fundo_42000``). O arquivo
é procurado em alguns diretórios conhecidos do repo e carregado uma única vez.
"""
from __future__ import annotations

import re
import unicodedata
from pathlib import Path

import pandas as pd

_ROOT = Path(__file__).resolve().parent.parent
_FEEDER = "cdi_quant_feeder_funds.csv"
_CANDIDATE_DIRS = [
    _ROOT / "data" / "processors" / "funds",
    _ROOT / "etl" / "get_or_generate_data" / "hedge_fund_industry",
    _ROOT / "hedge_fund_industry",
]

_CACHE: dict[str, pd.DataFrame] = {}


def _feeder_path() -> Path | None:
    for d in _CANDIDATE_DIRS:
        p = d / _FEEDER
        if p.exists():
            return p
    return None


def _clean_name(name: str) -> str:
    """Best-effort de nome legível: a base tem cotas de acentuação corrompidas."""
    if not isinstance(name, str):
        return ""
    # Remove o replacement char e controles C0/C1 remanescentes da má codificação.
    cleaned = "".join(
        ch for ch in name
        if ch != "�" and unicodedata.category(ch)[0] != "C"
    )
    return re.sub(r"\s+", " ", cleaned).strip()


def _load() -> pd.DataFrame:
    """Carrega (e cacheia) a base de cotas dos fundos CVM."""
    p = _feeder_path()
    if p is None:
        return pd.DataFrame()
    key = str(p)
    if key not in _CACHE:
        df = pd.read_csv(
            p,
            encoding="latin-1",
            low_memory=False,
            usecols=["CNPJ_FUNDO", "DT_COMPTC", "VL_QUOTA", "nome_fundo_42000"],
        )
        df = df.dropna(subset=["CNPJ_FUNDO", "DT_COMPTC", "VL_QUOTA"])
        df = df[df["VL_QUOTA"] > 0]
        _CACHE[key] = df
    return _CACHE[key]


def list_funds(q: str = "", limit: int = 200) -> list[dict]:
    """Lista de fundos CVM {cnpj, name, pontos, start, end} para busca/seleção.

    ``q`` filtra por nome ou CNPJ (case-insensitive). A lista é pequena (dezenas
    de fundos), então a busca fina fica a cargo do frontend.
    """
    df = _load()
    if df.empty:
        return []

    funds = (
        df.groupby("CNPJ_FUNDO")
        .agg(
            name=("nome_fundo_42000", "first"),
            pontos=("VL_QUOTA", "size"),
            start=("DT_COMPTC", "min"),
            end=("DT_COMPTC", "max"),
        )
        .reset_index()
    )
    funds["name"] = funds["name"].map(_clean_name)

    if q:
        ql = q.strip().lower()
        mask = funds["name"].str.lower().str.contains(ql, regex=False) | funds[
            "CNPJ_FUNDO"
        ].str.lower().str.contains(ql, regex=False)
        funds = funds[mask]

    funds = funds.sort_values("pontos", ascending=False).head(limit)
    return [
        {
            "cnpj": str(r.CNPJ_FUNDO),
            "name": str(r.name),
            "pontos": int(r.pontos),
            "start": str(r.start),
            "end": str(r.end),
        }
        for r in funds.itertuples()
    ]


def fund_strategy(cnpj: str) -> dict | None:
    """Objeto-estratégia de um fundo CVM (retornos = variação % da cota)."""
    df = _load()
    if df.empty:
        return None

    g = df[df["CNPJ_FUNDO"] == cnpj].copy()
    if g.empty:
        return None

    g["DT_COMPTC"] = pd.to_datetime(g["DT_COMPTC"])
    g = g.sort_values("DT_COMPTC").drop_duplicates(subset="DT_COMPTC", keep="last")

    ret = g["VL_QUOTA"].astype(float).pct_change()
    name = _clean_name(str(g["nome_fundo_42000"].iloc[0])) or cnpj

    returns = [
        {"date": d.strftime("%Y-%m-%d"), "return": float(r)}
        for d, r in zip(g["DT_COMPTC"], ret)
        if pd.notna(r)
    ]
    if not returns:
        return None

    return {
        "id": f"cvm:{cnpj}",
        "name": name,
        "model": "Fundo CVM",
        "description": f"Retornos diários da cota reportada à CVM (CNPJ {cnpj}).",
        # params numéricos (o frontend os formata como número)
        "params": {},
        "returns": returns,
    }
