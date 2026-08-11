# %%
import os
import pandas as pd
from datetime import datetime

def file_updated_today(file_path):
    if not os.path.exists(file_path):
        return False
    return datetime.fromtimestamp(os.path.getmtime(file_path)).date() == datetime.today().date()

def update_file(file_path):
    funds = pd.read_csv(file_path, encoding="latin1", sep=";", on_bad_lines="skip")
    funds["Data_Registro"] = pd.to_datetime(funds["Data_Registro"], errors="coerce")
    funds["Data_Cancelamento"] = pd.to_datetime(funds["Data_Cancelamento"], errors="coerce")
    date_range = pd.date_range(start=funds["Data_Registro"].min(), end=funds["Data_Cancelamento"].max())
    time_series = pd.Series([((funds["Data_Registro"] <= date) & ((funds["Data_Cancelamento"] > date) | (funds["Data_Cancelamento"].isna()))).sum() for date in date_range], index=date_range)
    time_series.to_csv(os.path.join(os.path.dirname(file_path), "time_series.csv"))


# %%
if __name__ == "__main__":

    current_dir = os.path.dirname(os.path.abspath(__file__))
    consolidated_fund_path = os.path.join(current_dir, "..", "..", "data_lake", "cvm", "assets_industry_consolidated", "registro_fundo.csv")
    output = os.path.join(current_dir, "..", "..", "data_lake", "cvm", "assets_industry_consolidated", "time_series.csv")

    if not file_updated_today(output):
        update_file(consolidated_fund_path)

    # ---------------------------- QUARTO ----------------------------

    # Define the full path to the .qmd file and the output .html file
    qmd_file = os.path.join(current_dir, os.path.basename(__file__).replace(".py", ".qmd"))
    output_dir = current_dir  # Set the output directory as the current directory

    # Command to run the Quarto file with the full path and output in the current directory
    os.system(
        f"quarto render {qmd_file} "
        f"--to html "
        f"--output-dir {output_dir} "
        f"--self-contained "
    )
