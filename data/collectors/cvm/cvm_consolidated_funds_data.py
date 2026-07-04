# %%
import requests
import os
import sys
import zipfile
from pathlib import Path

# Resolve o data_lake via config.settings (fonte única de verdade de paths).
_PROJECT_ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(_PROJECT_ROOT))
from config import settings  # noqa: E402

# data_lake/cvm/assets_industry_consolidated/ guarda o cadastro consolidado
# de fundos/classes da CVM (registro_fundo_classe).
CVM_CONSOLIDATED_DIR = settings.DATA_LAKE_DIR / "cvm" / "assets_industry_consolidated"


def download_and_extract():
    # Get the current script directory
    script_dir = os.path.dirname(os.path.abspath(__file__))

    # Create directory for extracted files
    extract_dir = str(CVM_CONSOLIDATED_DIR)
    if not os.path.exists(extract_dir):
        os.makedirs(extract_dir)

    # Define file URL and local filename
    filename = "registro_fundo_classe.zip"
    url = f"https://dados.cvm.gov.br/dados/FI/CAD/DADOS/{filename}"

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


# %%
if __name__ == "__main__":

    # Execute the download function and gather CSV data
    download_and_extract()
