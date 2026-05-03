# %%
import requests
import os
import zipfile

def download_and_extract():
    # Get the current script directory
    script_dir = os.path.dirname(os.path.abspath(__file__))

    # Create directory for extracted files
    extract_dir = os.path.join(script_dir, "..", "..", "..", "data_lake", "cvm", "assets_industry_consolidated")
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
