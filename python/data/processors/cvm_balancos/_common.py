"""Utilitários compartilhados pelos processadores de demonstrações da CVM (BP, DRE, DVA)."""
from __future__ import annotations

import sys
import unicodedata
from pathlib import Path

import pandas as pd

_PROJECT_ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(_PROJECT_ROOT))
from config import settings  # noqa: E402

RAW_DIR = settings.DATA_LAKE_DIR / "cvm" / "balancos_cia_aberta"
OUT_DIR = RAW_DIR / "processed"

SCALE = {"MIL": 1_000.0, "UNIDADE": 1.0, "MILHAO": 1_000_000.0}


def strip_accents(text: str) -> str:
    return "".join(
        c for c in unicodedata.normalize("NFKD", text) if not unicodedata.combining(c)
    )


def norm_desc(ds_conta) -> str:
    """Descrição de conta normalizada pra comparação: sem acento, minúscula, sem bordas."""
    return strip_accents(str(ds_conta)).strip().lower()


def quarter_label(dt: pd.Timestamp) -> str:
    """'2024T1' a partir do mês de fechamento (03→T1, 06→T2, 09→T3, 12→T4)."""
    q = (dt.month - 1) // 3 + 1
    return f"{dt.year}T{q}"


def current_only(df: pd.DataFrame) -> pd.DataFrame:
    """Só o snapshot corrente (ÚLTIMO); descarta o comparativo (PENÚLTIMO)."""
    return df[~df["ORDEM_EXERC"].astype(str).str.upper().str.startswith("PEN")]


def to_reais(df: pd.DataFrame) -> pd.Series:
    """VL_CONTA normalizado pra reais absolutos a partir de ESCALA_MOEDA (MIL → ×1000)."""
    scale = df["ESCALA_MOEDA"].astype(str).str.upper().map(SCALE).fillna(1.0)
    return pd.to_numeric(df["VL_CONTA"], errors="coerce") * scale


def keep_latest_filing(raw: pd.DataFrame, key: list[str]) -> pd.DataFrame:
    """Em refilings, o mesmo `key` aparece em mais de um documento/versão. Fica a linha
    mais recente (maior DT_REFER, depois VERSAO)."""
    raw = raw.copy()
    raw["_dt_refer"] = pd.to_datetime(raw["DT_REFER"], errors="coerce")
    raw["_versao"] = pd.to_numeric(raw["VERSAO"], errors="coerce").fillna(1)
    raw = raw.sort_values(["_dt_refer", "_versao"])
    return raw.drop_duplicates(subset=key, keep="last").drop(columns=["_dt_refer", "_versao"])
