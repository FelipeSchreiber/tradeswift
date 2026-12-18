import requests
import pandas as pd
from bs4 import BeautifulSoup
import datetime


def fetch_hedge_fund_data_cvm():
    """
    Fetches hedge fund data from CVM (Comissão de Valores Mobiliários) website.

    Returns:
        DataFrame: Contains hedge fund data from CVM.
    """

    # CVM URL for Fundos de Investimento
    url = "http://dados.cvm.gov.br/dados/FI/DOC/INF_DIARIO/DADOS/"

    # Get the page content
    page = requests.get(url)
    soup = BeautifulSoup(page.content, "html.parser")

    # Find all file links
    links = soup.find_all("a")
    file_links = [
        url + link.get("href") for link in links if link.get("href").endswith(".csv")
    ]

    # Filter for the most recent file (assuming the files are dated)
    latest_file = max(
        file_links, key=lambda x: datetime.datetime.strptime(x[-14:-4], "%Y-%m-%d")
    )

    # Read the CSV file into a DataFrame
    df = pd.read_csv(latest_file, sep=";")

    return df


# Fetching the data
hedge_fund_data = fetch_hedge_fund_data_cvm()
print(hedge_fund_data.head())
