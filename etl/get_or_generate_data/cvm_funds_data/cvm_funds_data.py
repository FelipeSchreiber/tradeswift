"""Download CVM daily fund informe and append into a single combined_data.csv.

Two modes:
- Incremental (default): figures out the latest `DT_COMPTC` already in
  `combined_data.csv` and downloads only the months from that point onward.
- Full (`--full`): downloads the historical yearly archives (2000-2020) plus
  every monthly file from 2021 to two business days ago.

The CVM changed their schema in 2024 (FIF/Classes/Subclasses), renaming
`TP_FUNDO`/`CNPJ_FUNDO` to `TP_FUNDO_CLASSE`/`CNPJ_FUNDO_CLASSE`. We normalize
back to the legacy names so `combined_data.csv` keeps a single, stable schema.
"""
import argparse
import os
import sys
import zipfile
from datetime import datetime, timedelta
from pathlib import Path

import holidays
import pandas as pd
import requests

# Resolve paths via config.settings so all CVM data lands in the project's
# data_lake/ (single source of truth, no hardcoded relative paths).
_PROJECT_ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(_PROJECT_ROOT))
from config import settings  # noqa: E402

COMBINED_FILENAME = "combined_data.csv"
LAST_DATE_CHUNK_SIZE = 200_000

# data_lake/cvm/asset_nav_aum/ holds the daily informe (NAV/AUM) dataset:
# the extracted CVM csvs plus the appended combined_data.csv.
CVM_NAV_AUM_DIR = settings.DATA_LAKE_DIR / "cvm" / "asset_nav_aum"
EXTRACT_DIR = CVM_NAV_AUM_DIR / "extracted_files"


def download_and_extract(extract_dir: str, year: int, month: int | None = None) -> None:
    if month:
        filename = f"inf_diario_fi_{year}{month:02d}.zip"
        url = f"https://dados.cvm.gov.br/dados/FI/DOC/INF_DIARIO/DADOS/{filename}"
    else:
        filename = f"inf_diario_fi_{year}.zip"
        url = f"https://dados.cvm.gov.br/dados/FI/DOC/INF_DIARIO/DADOS/HIST/{filename}"

    file_path = os.path.join(extract_dir, filename)

    response = requests.get(url)
    if response.status_code == 200:
        with open(file_path, "wb") as file:
            file.write(response.content)

        with zipfile.ZipFile(file_path, "r") as zip_ref:
            zip_ref.extractall(extract_dir)

        os.remove(file_path)
        print(f"  downloaded {filename}")
    else:
        print(f"  WARN: failed to download {filename} (HTTP {response.status_code})")


def is_business_day(date: datetime) -> bool:
    br_holidays = holidays.Brazil()
    return date.weekday() < 5 and date not in br_holidays


def two_business_days_ago(today: datetime | None = None) -> datetime:
    today = today or datetime.today()
    cursor = today
    back_days = 0
    while back_days < 2:
        cursor -= timedelta(days=1)
        if is_business_day(cursor):
            back_days += 1
    return cursor


def iter_months(start: datetime, end: datetime):
    """Yield (year, month) pairs from start (inclusive) to end (inclusive)."""
    year, month = start.year, start.month
    while (year, month) <= (end.year, end.month):
        yield year, month
        if month == 12:
            year += 1
            month = 1
        else:
            month += 1


def download_data(extract_dir: str, since: datetime | None) -> None:
    """Download CVM informe diario zips into `extract_dir`.

    If `since` is None, runs in full mode: yearly historical 2000-2020 and
    monthly 2021..now. If `since` is set, only downloads from `since`'s
    month onward (always re-downloading the `since` month so we pick up any new
    days appended after the last run).

    The cutoff goes up to the current month so the in-progress monthly file is
    attempted; if CVM has not published it yet, `download_and_extract` logs a
    404 warning and the run continues.
    """
    cutoff = datetime.today()

    if since is None:
        print("Full download: yearly 2000-2020 and monthly 2021-now")
        for year in range(2000, 2021):
            download_and_extract(extract_dir, year)
        for year, month in iter_months(datetime(2021, 1, 1), cutoff):
            download_and_extract(extract_dir, year, month)
        return

    start = since.replace(day=1)
    print(
        f"Incremental download from {start.strftime('%Y-%m')} "
        f"to {cutoff.strftime('%Y-%m')}"
    )
    for year, month in iter_months(start, cutoff):
        download_and_extract(extract_dir, year, month)


SCHEMA_RENAME = {
    "TP_FUNDO_CLASSE": "TP_FUNDO",
    "CNPJ_FUNDO_CLASSE": "CNPJ_FUNDO",
}


def normalize_schema(df: pd.DataFrame) -> pd.DataFrame:
    """Map post-2024 CVM column names back to the legacy names."""
    rename_map = {old: new for old, new in SCHEMA_RENAME.items() if old in df.columns}
    if rename_map:
        df = df.rename(columns=rename_map)
    return df


def gather_csv_data(extract_dir: str) -> pd.DataFrame:
    """Read every `inf_diario_*.csv` extracted into `extract_dir`.

    Skips `combined_data.csv` to avoid re-ingesting the previous run's output
    as if it were a fresh CVM file (which produced the malformed quoted-blob
    rows in earlier versions of this script).
    """
    frames: list[pd.DataFrame] = []
    for file in os.listdir(extract_dir):
        if not file.endswith(".csv"):
            continue
        if file == COMBINED_FILENAME:
            continue

        file_path = os.path.join(extract_dir, file)
        df = pd.read_csv(file_path, delimiter=";", encoding="ISO-8859-1")
        df = normalize_schema(df)
        frames.append(df)
        print(f"  read {file} ({len(df):,} rows)")

    if not frames:
        return pd.DataFrame()

    return pd.concat(frames, ignore_index=True)


def get_last_date_in_combined(combined_csv_path: str) -> datetime | None:
    """Return the max DT_COMPTC found in `combined_csv_path`, or None.

    Reads in chunks so it does not load the whole 10 GB file at once. Both
    legacy and post-2024 schemas keep `DT_COMPTC` in the same column, so this
    works regardless of how mixed the file is.
    """
    if not os.path.exists(combined_csv_path):
        return None

    max_date: pd.Timestamp | None = None
    for chunk in pd.read_csv(
        combined_csv_path,
        usecols=["DT_COMPTC"],
        chunksize=LAST_DATE_CHUNK_SIZE,
    ):
        dates = pd.to_datetime(chunk["DT_COMPTC"], errors="coerce").dropna()
        if dates.empty:
            continue
        chunk_max = dates.max()
        if max_date is None or chunk_max > max_date:
            max_date = chunk_max

    if max_date is None:
        return None
    return max_date.to_pydatetime()


def _read_existing_columns(combined_csv_path: str) -> list[str]:
    """Return the column list of the existing combined_data.csv header."""
    return list(pd.read_csv(combined_csv_path, nrows=0).columns)


def save_and_clean_up(new_df: pd.DataFrame, combined_csv_path: str) -> None:
    """Append `new_df` to `combined_csv_path` (creating it if needed) and
    delete every other csv in the same dir so the next run starts clean.

    When the file already exists, we reindex `new_df` to match the existing
    header's columns so values land in the correct positions even if the file
    has extra/legacy columns from old runs.
    """
    extract_dir = os.path.dirname(combined_csv_path)

    if new_df.empty:
        print("No new rows to write.")
    elif os.path.exists(combined_csv_path):
        existing_cols = _read_existing_columns(combined_csv_path)
        aligned = new_df.reindex(columns=existing_cols)
        aligned.to_csv(
            combined_csv_path, mode="a", header=False, index=False, encoding="UTF-8"
        )
        print(
            f"Appended {len(aligned):,} rows to {combined_csv_path} "
            f"(aligned to {len(existing_cols)} existing columns)"
        )
    else:
        new_df.to_csv(combined_csv_path, index=False, encoding="UTF-8")
        print(f"Wrote {len(new_df):,} rows to fresh {combined_csv_path}")

    for file in os.listdir(extract_dir):
        file_path = os.path.join(extract_dir, file)
        if os.path.isfile(file_path) and file_path != combined_csv_path:
            os.remove(file_path)


def truncate_after_date(combined_csv_path: str, cutoff: datetime) -> int:
    """Stream-rewrite `combined_csv_path` keeping only rows whose `DT_COMPTC`
    is missing or <= `cutoff`. Returns the number of rows kept.

    Useful to roll back a bad append before re-running the incremental flow.
    """
    if not os.path.exists(combined_csv_path):
        print(f"Nothing to truncate; file not found: {combined_csv_path}")
        return 0

    tmp_path = combined_csv_path + ".tmp"
    cutoff_ts = pd.Timestamp(cutoff)
    kept = 0
    dropped = 0
    first_chunk = True

    print(
        f"Truncating {combined_csv_path} to rows with DT_COMPTC <= "
        f"{cutoff.strftime('%Y-%m-%d')}"
    )
    for chunk in pd.read_csv(
        combined_csv_path, chunksize=LAST_DATE_CHUNK_SIZE, dtype=str
    ):
        dates = pd.to_datetime(chunk["DT_COMPTC"], errors="coerce")
        keep_mask = dates.isna() | (dates <= cutoff_ts)
        kept_chunk = chunk[keep_mask]
        dropped += int((~keep_mask).sum())
        kept += len(kept_chunk)

        kept_chunk.to_csv(
            tmp_path,
            mode="w" if first_chunk else "a",
            header=first_chunk,
            index=False,
            encoding="UTF-8",
        )
        first_chunk = False

    os.replace(tmp_path, combined_csv_path)
    print(f"Truncated. Kept {kept:,} rows, dropped {dropped:,}.")
    return kept


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--full",
        action="store_true",
        help="Force full download (yearly 2000-2020 + every month) instead of incremental.",
    )
    parser.add_argument(
        "--truncate-after",
        type=str,
        default=None,
        metavar="YYYY-MM-DD",
        help="Drop rows from combined_data.csv with DT_COMPTC > this date and exit.",
    )
    return parser.parse_args()


if __name__ == "__main__":
    args = parse_args()

    extract_dir = str(EXTRACT_DIR)
    os.makedirs(extract_dir, exist_ok=True)
    combined_csv_path = os.path.join(extract_dir, COMBINED_FILENAME)

    if args.truncate_after:
        cutoff = datetime.strptime(args.truncate_after, "%Y-%m-%d")
        truncate_after_date(combined_csv_path, cutoff)
        raise SystemExit(0)

    if args.full:
        since: datetime | None = None
    else:
        since = get_last_date_in_combined(combined_csv_path)
        if since is None:
            print("No existing combined_data.csv found; running full download.")
        else:
            print(f"Latest DT_COMPTC in combined_data.csv: {since.strftime('%Y-%m-%d')}")

    print("Downloading data...")
    download_data(extract_dir, since)
    print("Gathering CSV data...")
    new_df = gather_csv_data(extract_dir)

    if since is not None and not new_df.empty and "DT_COMPTC" in new_df.columns:
        before = len(new_df)
        dates = pd.to_datetime(new_df["DT_COMPTC"], errors="coerce")
        new_df = new_df[dates > pd.Timestamp(since)]
        print(
            f"Filtered new rows to DT_COMPTC > {since.strftime('%Y-%m-%d')}: "
            f"{before:,} -> {len(new_df):,} rows"
        )

    print("Saving and cleaning up...")
    save_and_clean_up(new_df, combined_csv_path)
    print("Done.")
