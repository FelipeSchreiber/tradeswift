"""Associa cada ticker da composição do Ibovespa à companhia nos balanços CVM.

Os balanços da CVM (DFP/ITR) são indexados por CNPJ/CD_CVM, sem ticker. A ponte vem do
FCA (Formulário Cadastral, baixado por ``data.collectors.cvm.cvm_fca_data``):

    fca_valor_mobiliario: Codigo_Negociacao (ticker) → CNPJ_Companhia
    fca_geral:            CNPJ_Companhia → Codigo_CVM, Setor_Atividade

Ordem de associação (``match_method``):
    override  ``ticker_overrides.csv`` (versionado, ao lado deste arquivo) — casos em que o
              FCA não lista o código (units, renomeações/fusões recentes)
    fca       código de negociação idêntico no FCA (ano mais recente vence)
    raiz      mesma raiz de 4 letras de um ticker do FCA (ex.: PETR3 ↔ PETR4)
    —         sem associação (impresso no stdout pra virar override)

Saída:
    data_lake/b3/ibov/processed/ibov_ticker_map.csv
        ticker, cd_cvm, cnpj, denom_cia, setor, setor_cvm, financeira, match_method

``financeira`` marca bancos/seguradoras/intermediação financeira: o plano de contas é
diferente e indicadores como EBITDA e Dívida Líquida não se aplicam.

Uso:
    python -m data.processors.ibov.ticker_map
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

import pandas as pd

_PROJECT_ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(_PROJECT_ROOT))
from config import settings  # noqa: E402

FCA_DIR = settings.DATA_LAKE_DIR / "cvm" / "fca_cia_aberta"
COMPOSITION_DIR = settings.IBOV_DIR / "composition"
OUT_DIR = settings.IBOV_DIR / "processed"
OVERRIDES_PATH = Path(__file__).parent / "ticker_overrides.csv"

_FINANCIAL_SECTORS = ("bancos", "intermedia", "seguradoras", "arrendamento", "securitiza")


def latest_composition() -> tuple[str, pd.DataFrame]:
    """(data, DataFrame) do snapshot mais recente em composition/ (data no nome)."""
    files = sorted(COMPOSITION_DIR.glob("ibov_decomposition_*.csv"))
    if not files:
        raise FileNotFoundError(f"nenhum ibov_decomposition_*.csv em {COMPOSITION_DIR}")
    path = files[-1]
    m = re.search(r"(\d{4})_(\d{2})_(\d{2})", path.name)
    date = "-".join(m.groups()) if m else path.stem
    return date, pd.read_csv(path)


def _norm_cd_cvm(value) -> str:
    """'001023' / 1023 / '1023' → '1023' (mesma forma de bp_companies.csv)."""
    try:
        return str(int(str(value).strip()))
    except ValueError:
        return str(value).strip()


def _read_fca(kind: str) -> pd.DataFrame:
    """Concatena os anos do FCA de um tipo, mantendo a ordem cronológica."""
    files = sorted(FCA_DIR.glob(f"fca_cia_aberta_{kind}_*.csv"))
    if not files:
        raise SystemExit(f"FCA '{kind}' não encontrado em {FCA_DIR} — rode o coletor cvm_fca_data.")
    frames = [pd.read_csv(p, sep=";", encoding="latin-1", dtype=str) for p in files]
    return pd.concat(frames, ignore_index=True)


# As holdings ("Emp. Adm. Part. - ...") usam abreviações diferentes do setor operacional.
_SECTOR_ALIASES = {
    "Const. Civil, Mat. Const. e Decoração": "Construção Civil, Mat. Constr. e Decoração",
    "Máqs., Equip., Veíc. e Peças": "Máquinas, Equipamentos, Veículos e Peças",
}


def _clean_sector(setor: str) -> str:
    """'Emp. Adm. Part. - Energia Elétrica' → 'Energia Elétrica' (holdings agrupam no setor)."""
    setor = re.sub(r"^Emp\. Adm\. Part\. - ", "", str(setor or "").strip())
    return _SECTOR_ALIASES.get(setor, setor) or "Sem setor"


def _is_financial(setor_cvm: str) -> bool:
    s = str(setor_cvm).lower()
    return any(tok in s for tok in _FINANCIAL_SECTORS)


def build() -> pd.DataFrame:
    _, comp = latest_composition()
    tickers = comp["ticker"].astype(str).str.strip().str.upper().drop_duplicates()

    vm = _read_fca("valor_mobiliario")
    vm["ticker"] = vm["Codigo_Negociacao"].astype(str).str.strip().str.upper()
    vm = vm[vm["ticker"].str.match(r"^[A-Z0-9]{4}\d{1,2}$")]
    vm = vm.sort_values("Data_Referencia").drop_duplicates("ticker", keep="last")
    by_ticker = dict(zip(vm["ticker"], vm["CNPJ_Companhia"]))
    by_root = dict(zip(vm["ticker"].str[:4], vm["CNPJ_Companhia"]))

    geral = _read_fca("geral").sort_values("Data_Referencia")
    geral["cd_cvm"] = geral["Codigo_CVM"].map(_norm_cd_cvm)
    geral_by_cnpj = geral.drop_duplicates("CNPJ_Companhia", keep="last").set_index("CNPJ_Companhia", drop=False)
    geral_by_cvm = geral.drop_duplicates("cd_cvm", keep="last").set_index("cd_cvm", drop=False)

    overrides = pd.read_csv(OVERRIDES_PATH, dtype=str)
    override_cvm = dict(zip(overrides["ticker"].str.upper(), overrides["cd_cvm"].map(_norm_cd_cvm)))

    rows = []
    for t in tickers:
        info, method = None, None
        if t in override_cvm and override_cvm[t] in geral_by_cvm.index:
            info, method = geral_by_cvm.loc[override_cvm[t]], "override"
        elif t in by_ticker and by_ticker[t] in geral_by_cnpj.index:
            info, method = geral_by_cnpj.loc[by_ticker[t]], "fca"
        elif t[:4] in by_root and by_root[t[:4]] in geral_by_cnpj.index:
            info, method = geral_by_cnpj.loc[by_root[t[:4]]], "raiz"

        if info is None:
            rows.append({"ticker": t, "match_method": ""})
            continue
        rows.append({
            "ticker": t,
            "cd_cvm": info["cd_cvm"],
            "cnpj": info["CNPJ_Companhia"],
            "denom_cia": str(info["Nome_Empresarial"]).strip(),
            "setor": _clean_sector(info["Setor_Atividade"]),
            "setor_cvm": str(info["Setor_Atividade"]).strip(),
            "financeira": _is_financial(info["Setor_Atividade"]),
            "match_method": method,
        })
    return pd.DataFrame(rows)


def main() -> None:
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    out = build()
    path = OUT_DIR / "ibov_ticker_map.csv"
    out.to_csv(path, index=False, encoding="utf-8")

    matched = out[out["match_method"] != ""]
    print(f"ibov_ticker_map: {len(matched)}/{len(out)} tickers associados -> {path}")
    print(out["match_method"].replace("", "sem match").value_counts().to_string())
    missing = out.loc[out["match_method"] == "", "ticker"].tolist()
    if missing:
        print(f"SEM MATCH (adicione em {OVERRIDES_PATH.name}): {', '.join(missing)}")


if __name__ == "__main__":
    main()
