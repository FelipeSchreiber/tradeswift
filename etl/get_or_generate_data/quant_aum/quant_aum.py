# %%
"""Aggregate daily total AUM (VL_PATRIM_LIQ) of all Brazilian quant funds.

Reads:
    - tradeswift/raw_data/fundos/funds_csv.csv (registry with `flag_fundo_quant_42000`)
    - tradeswift/etl/get_or_generate_data/cvm_funds_data/extracted_files/combined_data.csv
      (daily NAV/AUM time series from CVM)

Writes:
    - tradeswift/output_data/signal_data/quant_aum_total.csv
    - tradeswift/dashboards/public/data/quant_aum_total.json
"""
import json
import os
from pathlib import Path

import pandas as pd

CHUNK_SIZE = 50_000


def get_quant_cnpjs(funds_csv_path: Path) -> list[str]:
    """Return the CNPJs of every fund flagged as quant in the registry."""
    funds = pd.read_csv(funds_csv_path)
    quant_funds = funds[funds["flag_fundo_quant_42000"] == True]  # noqa: E712
    cnpjs = quant_funds["cnpj_fundo_42000"].dropna().unique().tolist()
    print(f"Found {len(cnpjs)} quant funds in {funds_csv_path.name}")
    return cnpjs


def aggregate_total_aum(combined_data_path: Path, cnpjs: list[str]) -> pd.DataFrame:
    """Stream combined_data.csv in chunks and return total AUM per day.

    Handles both the legacy CVM schema (CNPJ in `CNPJ_FUNDO`) and the post-2024
    FIF/Classes schema (CNPJ in `CNPJ_FUNDO_CLASSE`). Collects all matching
    rows and dedupes by `(DT_COMPTC, cnpj)` before summing so duplicate
    informe rows in `combined_data.csv` (e.g. from a re-downloaded month) do
    not inflate the total.
    """
    cnpjs_set = set(cnpjs)
    all_rows: list[pd.DataFrame] = []

    print(f"Streaming {combined_data_path.name} in chunks of {CHUNK_SIZE:,} rows")
    for chunk_idx, chunk in enumerate(
        pd.read_csv(
            combined_data_path,
            chunksize=CHUNK_SIZE,
            usecols=["DT_COMPTC", "CNPJ_FUNDO", "CNPJ_FUNDO_CLASSE", "VL_PATRIM_LIQ"],
        )
    ):
        chunk["cnpj"] = chunk["CNPJ_FUNDO"].fillna(chunk["CNPJ_FUNDO_CLASSE"])
        filtered = chunk[chunk["cnpj"].isin(cnpjs_set)].dropna(
            subset=["DT_COMPTC", "VL_PATRIM_LIQ"]
        )
        if not filtered.empty:
            all_rows.append(filtered[["DT_COMPTC", "cnpj", "VL_PATRIM_LIQ"]])

        if chunk_idx % 50 == 0:
            print(f"  processed chunk {chunk_idx}")

    if not all_rows:
        raise RuntimeError("No matching rows for quant CNPJs in combined_data.csv")

    big = pd.concat(all_rows, ignore_index=True)
    before = len(big)
    big = big.drop_duplicates(subset=["DT_COMPTC", "cnpj"], keep="last")
    print(f"Collected {before:,} rows, deduped to {len(big):,} unique (date, cnpj)")

    total_by_date = (
        big.groupby("DT_COMPTC")["VL_PATRIM_LIQ"]
        .sum()
        .sort_index()
        .rename("total_aum")
    )

    df = total_by_date.reset_index().rename(columns={"DT_COMPTC": "date"})
    df["date"] = pd.to_datetime(df["date"]).dt.strftime("%Y-%m-%d")
    return df


def save_outputs(df: pd.DataFrame, csv_path: Path, json_path: Path) -> None:
    csv_path.parent.mkdir(parents=True, exist_ok=True)
    json_path.parent.mkdir(parents=True, exist_ok=True)

    df.to_csv(csv_path, index=False)
    print(f"Saved CSV: {csv_path}")

    records = [
        {"date": row["date"], "total_aum": float(row["total_aum"])}
        for _, row in df.iterrows()
    ]
    with open(json_path, "w", encoding="utf-8") as f:
        json.dump(records, f)
    print(f"Saved JSON: {json_path} ({len(records)} points)")


# %%
if __name__ == "__main__":
    script_dir = Path(__file__).resolve().parent
    project_root = script_dir.parent.parent.parent  # tradeswift/

    funds_csv_path = project_root / "raw_data" / "fundos" / "funds_csv.csv"
    combined_data_path = (
        project_root
        / "etl"
        / "get_or_generate_data"
        / "cvm_funds_data"
        / "extracted_files"
        / "combined_data.csv"
    )

    csv_out = project_root / "output_data" / "signal_data" / "quant_aum_total.csv"
    json_out = project_root / "dashboards" / "public" / "data" / "quant_aum_total.json"

    cnpjs = get_quant_cnpjs(funds_csv_path)
    df_total = aggregate_total_aum(combined_data_path, cnpjs)
    save_outputs(df_total, csv_out, json_out)

    print(
        f"\nDone. {len(df_total)} days from {df_total['date'].min()} to {df_total['date'].max()}"
    )
    print(
        f"AUM range: R$ {df_total['total_aum'].min():,.0f} - R$ {df_total['total_aum'].max():,.0f}"
    )
