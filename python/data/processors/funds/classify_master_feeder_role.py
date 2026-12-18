"""Classifica o PAPEL estrutural de cada fundo (Feeder / Master / Principal) via CDA.

Importante: isso é uma classificação DIFERENTE de `TP_FUNDO_CORRIGIDO`
(`backfill_tp_fundo.py`). `TP_FUNDO` é o tipo LEGAL/regulatório do fundo (FIF, FACFIF,
FITVM, FIC-FITVM, FI, ...). O que este script calcula é o PAPEL estrutural — se o fundo
concentra o dinheiro num único outro fundo (Feeder) ou se é o destino desse dinheiro
(Master) — e isso vem de uma fonte totalmente diferente (o CDA, a carteira real de cada
fundo), não do informe diário. As duas classificações não se misturam no mesmo arquivo
de propósito: uma tabela de papel estrutural pode (e deve) ser cruzada com a de tipo
legal por quem for usá-las, mas cada uma responde uma pergunta diferente.

Por que usar o CDA em vez de heurística por nome do fundo: testamos regex por sigla no
nome (FIC, MASTER, FEEDER, tipo exato por token com fronteira de palavra) e a acurácia
ficou baixa (bem abaixo de 90% pros casos que importam) com pouca cobertura. O CDA é
dado regulatório direto — a carteira real do fundo — e não depende de o TP_FUNDO estar
classificado ou não. Por isso ele consegue dar papel estrutural até pra fundos hoje
`DESCONHECIDO` no TP_FUNDO.

Metodologia:
    1. Para cada fundo, soma `VL_MERC_POS_FINAL` de todas as posições em "cotas de
       fundos" (`TP_APLIC` contendo essa expressão — o texto exato mudou de nome ao
       longo dos 20 anos de histórico do CDA, então o match é por substring, não
       igualdade exata) ao longo de TODO o histórico do CDA (2005-hoje), agrupado por
       fundo de destino (`CNPJ_FUNDO_CLASSE_COTA`).
    2. `TOP_PCT_COTAS` = % do total que vai pro maior destino único.
    3. Se `TOP_PCT_COTAS >= CONCENTRATION_THRESHOLD` (90%, mesmo corte usado na
       investigação de hoje — testamos sensibilidade em 90/95/99% e a razão
       feeder/master fica estável), o fundo é `IS_FEEDER = True`.
    4. `IS_MASTER = True` se o fundo aparece como o destino concentrado de QUALQUER
       outro fundo do universo (não só de fundos já classificados como FACFIF/
       FIC-FITVM — essa é a extensão pro universo completo).
    5. Um fundo pode ser as duas coisas ao mesmo tempo (estrutura em cadeia:
       A investe 95% em B, B investe 95% em C → B é Feeder de C e Master de A).

Uso:
    python -m data.processors.funds.classify_master_feeder_role

Saída (não versionada, fica no data_lake — ver .gitignore):
    data_lake/funds/role_corrigido.csv
    Colunas: CNPJ_FUNDO, HAS_CDA_COTAS_POSITION, TOP_PCT_COTAS, TOP_DESTINO_CNPJ,
             IS_FEEDER, IS_MASTER, ROLE
"""
from __future__ import annotations

import glob
import sys
import time
from collections import defaultdict
from pathlib import Path

import pandas as pd

_PROJECT_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(_PROJECT_ROOT))
from config import settings  # noqa: E402

CDA_DIR = settings.DATA_LAKE_DIR / "cvm" / "cda_cotas_fundos"
TP_FUNDO_CORRIGIDO_PATH = settings.DATA_LAKE_DIR / "cvm" / "asset_nav_aum" / "tp_fundo_corrigido.csv"
OUTPUT_PATH = settings.DATA_LAKE_DIR / "funds" / "role_corrigido.csv"

CONCENTRATION_THRESHOLD = 90.0  # % no maior destino unico p/ contar como Feeder
COTAS_APLIC_PATTERN = "cotas de fundo"  # substring, case-insensitive (rotulo mudou de texto ao longo dos anos)


def load_fund_universe(path: Path) -> set[str]:
    """Todos os CNPJ_FUNDO distintos que ja existiram no informe diario."""
    universe: set[str] = set()
    for chunk in pd.read_csv(path, usecols=["CNPJ_FUNDO"], chunksize=5_000_000):
        universe.update(chunk["CNPJ_FUNDO"].unique().tolist())
    return universe


def aggregate_cotas_positions(cda_dir: Path, universe: set[str]) -> dict[str, dict[str, float]]:
    """(investidor -> {destino: soma VL_MERC_POS_FINAL}) somado por todo o historico do CDA."""
    files = sorted(glob.glob(str(cda_dir / "cda_fi_BLC_2_*.csv")))
    print(f"Lendo {len(files)} arquivos CDA de {cda_dir} ...")

    agg: dict[str, dict[str, float]] = defaultdict(lambda: defaultdict(float))
    t0 = time.time()
    for i, path in enumerate(files):
        for chunk in pd.read_csv(
            path,
            delimiter=";",
            encoding="ISO-8859-1",
            chunksize=500_000,
            dtype={"TP_APLIC": str},
            low_memory=False,
            on_bad_lines="skip",
            quoting=3,
        ):
            cols = chunk.columns
            cnpj_col = "CNPJ_FUNDO_CLASSE" if "CNPJ_FUNDO_CLASSE" in cols else "CNPJ_FUNDO"
            cota_col = "CNPJ_FUNDO_CLASSE_COTA" if "CNPJ_FUNDO_CLASSE_COTA" in cols else "CNPJ_FUNDO_COTA"
            val_col = "VL_MERC_POS_FINAL"

            is_cotas = chunk["TP_APLIC"].str.contains(COTAS_APLIC_PATTERN, case=False, na=False)
            sub = chunk[is_cotas & chunk[cnpj_col].isin(universe)]
            if sub.empty:
                continue
            sub = sub[[cnpj_col, cota_col, val_col]].dropna(subset=[cota_col, val_col])
            sub[val_col] = pd.to_numeric(sub[val_col], errors="coerce")
            sub = sub.dropna(subset=[val_col])
            for investor, destino, val in zip(sub[cnpj_col], sub[cota_col], sub[val_col]):
                agg[investor][destino] += val

        if i % 10 == 0:
            print(f"  {i}/{len(files)}  {Path(path).name}  investidores vistos: {len(agg)}  ({time.time() - t0:.0f}s)")

    print(f"  concluido: {len(agg)} investidores com posicao em cotas ({time.time() - t0:.0f}s)")
    return dict(agg)


def build_role_table(universe: set[str], agg: dict[str, dict[str, float]]) -> pd.DataFrame:
    rows = []
    for cnpj in universe:
        dests = agg.get(cnpj)
        if not dests:
            rows.append({
                "CNPJ_FUNDO": cnpj, "HAS_CDA_COTAS_POSITION": False,
                "TOP_PCT_COTAS": None, "TOP_DESTINO_CNPJ": None,
            })
            continue
        total = sum(dests.values())
        if total <= 0:
            rows.append({
                "CNPJ_FUNDO": cnpj, "HAS_CDA_COTAS_POSITION": False,
                "TOP_PCT_COTAS": None, "TOP_DESTINO_CNPJ": None,
            })
            continue
        top_dest, top_val = max(dests.items(), key=lambda kv: kv[1])
        rows.append({
            "CNPJ_FUNDO": cnpj, "HAS_CDA_COTAS_POSITION": True,
            "TOP_PCT_COTAS": round(top_val / total * 100, 2), "TOP_DESTINO_CNPJ": top_dest,
        })

    df = pd.DataFrame(rows)
    df["IS_FEEDER"] = df["TOP_PCT_COTAS"].fillna(0) >= CONCENTRATION_THRESHOLD

    master_cnpjs = set(df.loc[df["IS_FEEDER"], "TOP_DESTINO_CNPJ"])
    df["IS_MASTER"] = df["CNPJ_FUNDO"].isin(master_cnpjs)

    def role(row):
        if row["IS_FEEDER"] and row["IS_MASTER"]:
            return "Feeder+Master"
        if row["IS_MASTER"]:
            return "Master"
        if row["IS_FEEDER"]:
            return "Feeder"
        if row["HAS_CDA_COTAS_POSITION"]:
            return "Principal (diversificado)"
        return "Principal (sem posicao em cotas)"

    df["ROLE"] = df.apply(role, axis=1)
    return df[
        ["CNPJ_FUNDO", "HAS_CDA_COTAS_POSITION", "TOP_PCT_COTAS", "TOP_DESTINO_CNPJ", "IS_FEEDER", "IS_MASTER", "ROLE"]
    ]


def main() -> None:
    print(f"Carregando universo de fundos de {TP_FUNDO_CORRIGIDO_PATH} ...")
    universe = load_fund_universe(TP_FUNDO_CORRIGIDO_PATH)
    print(f"  {len(universe):,} fundos unicos")

    agg = aggregate_cotas_positions(CDA_DIR, universe)

    print("Montando tabela de papel estrutural ...")
    df = build_role_table(universe, agg)

    print("\nResumo por ROLE:")
    print(df["ROLE"].value_counts())

    OUTPUT_PATH.parent.mkdir(parents=True, exist_ok=True)
    df.to_csv(OUTPUT_PATH, index=False)
    print(f"\nSalvo {OUTPUT_PATH} ({len(df):,} linhas)")


if __name__ == "__main__":
    main()
