# %%
import os
import pandas as pd

# %%
if __name__ == "__main__":

    # Defines the current directory where the Python script is located
    current_dir = os.path.dirname(os.path.abspath(__file__))

    # "C:\Users\55219\Documents\tradeswift\PROJETOS\data_lake\cvm\assets_industry_consolidated\registro_fundo.csv"
    open_nav_aum = os.path.join(current_dir, "..", "..", "data_lake", "cvm", "asset_nav_aum", "combined_data.csv")
    consolidated_fund_path = os.path.join(current_dir, "..", "..", "data_lake", "cvm", "assets_industry_consolidated", "registro_fundo.csv")

    # Reading the data from the CSV file
    funds = pd.read_csv(consolidated_fund_path, encoding="latin1", sep=";", on_bad_lines="skip")

    # assert funds["Codigo_CVM"].is_unique, "Funds column contains duplicate values"
    # print(funds[funds.duplicated(subset=["Codigo_CVM"], keep=False)])

    # print(funds["Tipo_Fundo"].unique())

    # turn into datetime
    funds["Data_Registro"] = pd.to_datetime(funds["Data_Registro"], errors="coerce")
    funds["Data_Cancelamento"] = pd.to_datetime(funds["Data_Cancelamento"], errors="coerce")
    date_range = pd.date_range(start=funds["Data_Registro"].min(), end=funds["Data_Cancelamento"].max())
    time_series = pd.Series([((funds["Data_Registro"] <= date) & ((funds["Data_Cancelamento"] > date) | (funds["Data_Cancelamento"].isna()))).sum() for date in date_range], index=date_range)


    # ---------------------------- QUARTO ----------------------------
    # Save objects to be loaded by quarto
    time_series.to_csv(os.path.join(current_dir, "time_series.csv"))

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