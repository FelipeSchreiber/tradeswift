# %%
import requests
import os
import sys
import zipfile
from datetime import datetime, timedelta
from pathlib import Path
import holidays
import pandas as pd

# Resolve o data_lake via config.settings (fonte única de verdade de paths).
_PROJECT_ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(_PROJECT_ROOT))
from config import settings  # noqa: E402

# data_lake/cvm/asset_nav_aum/ guarda o informe diario (NAV/AUM) da CVM.
CVM_NAV_AUM_DIR = settings.DATA_LAKE_DIR / "cvm" / "asset_nav_aum"
EXTRACT_DIR = CVM_NAV_AUM_DIR / "extracted_files"


def download_and_extract(year, month=None):
    # Get the current script directory
    script_dir = os.path.dirname(os.path.abspath(__file__))

    # Create directory for extracted files
    extract_dir = str(EXTRACT_DIR)
    if not os.path.exists(extract_dir):
        os.makedirs(extract_dir)

    # Define file URL and local filename
    if month:
        filename = f"inf_diario_fi_{year}{month:02d}.zip"
        url = f"https://dados.cvm.gov.br/dados/FI/DOC/INF_DIARIO/DADOS/{filename}"
    else:
        filename = f"inf_diario_fi_{year}.zip"
        url = f"https://dados.cvm.gov.br/dados/FI/DOC/INF_DIARIO/DADOS/HIST/{filename}"

    file_path = os.path.join(script_dir, filename)

    # Download the file
    response = requests.get(url)
    if response.status_code == 200:
        with open(file_path, "wb") as file:
            file.write(response.content)

        # Extract the file
        with zipfile.ZipFile(file_path, "r") as zip_ref:
            zip_ref.extractall(extract_dir)

        # Delete the zip file after extraction
        os.remove(file_path)
    else:
        print(f"Failed to download {filename}")


def is_business_day(date):
    # Check if a given date is a business day
    br_holidays = holidays.Brazil()
    return date.weekday() < 5 and date not in br_holidays


def download_data(primeiro_ano):

    # Download yearly data from 2000 to 2020
    for year in range(primeiro_ano, 2021):
        download_and_extract(year)

    # Download monthly data from 2021 to the month of 2 business days ago
    today = datetime.today()
    two_business_days_ago = today

    # Find the date of two business days ago
    back_days = 0
    while back_days < 2:
        two_business_days_ago -= timedelta(days=1)
        if is_business_day(two_business_days_ago):
            back_days += 1

    for year in range(2021, two_business_days_ago.year + 1):
        last_month = (
            12 if year < two_business_days_ago.year else two_business_days_ago.month
        )
        for month in range(1, last_month + 1):
            print(f"downloading year {year} and month {month}.")
            download_and_extract(year, month)


def gather_csv_data():
    # Create directory for extracted files
    extract_dir = str(EXTRACT_DIR)

    # Initialize an empty DataFrame
    combined_df = pd.DataFrame()
    first_date = 2020

    for file in os.listdir(extract_dir):
        if file.endswith(".csv") and any(str(year) in file for year in range(first_date, first_date+6)):
            print(file)
            file_path = os.path.join(extract_dir, file)
            df = pd.read_csv(file_path, delimiter=";", encoding="ISO-8859-1")
            combined_df = pd.concat([combined_df, df], ignore_index=True)

    return combined_df


def save_and_clean_up(combined_df):
    # Directory containing the extracted CSV files
    extract_dir = str(CVM_NAV_AUM_DIR)

    # Directory containing the extracted CSV files
    cdi_dir = os.path.join(
        os.path.dirname(os.path.abspath(__file__)),  "..", "..","..","..","..", "macroswift", "PROJETOS", "data_lake", "data_extracted", "data_base"
    )
    image = pd.read_csv(os.path.join(cdi_dir,"tbl_90200_indice_cdi_diario.csv"))

    # Save the combined dataframe as a CSV file
    combined_csv_path = os.path.join(extract_dir, "combined_data.csv")
    combined_df.to_csv(combined_csv_path, index=False, encoding="UTF-8")

    # Delete all other files in the directory
    # for file in os.listdir(extract_dir):
    #     file_path = os.path.join(extract_dir, file)
    #     if os.path.isfile(file_path) and file_path != combined_csv_path:
    #         os.remove(file_path)

# %%
if __name__ == "__main__":

    # primeiro_ano = 2000
    primeiro_ano = 2024

    # Execute the download function and gather CSV data
    download_data(primeiro_ano)
    combined_dataframe = gather_csv_data()

    combined_dataframe.loc[combined_dataframe['CNPJ_FUNDO'].isna() & combined_dataframe['CNPJ_FUNDO_CLASSE'].notna(), 'CNPJ_FUNDO'] = combined_dataframe['CNPJ_FUNDO_CLASSE']

    save_and_clean_up(combined_dataframe)
