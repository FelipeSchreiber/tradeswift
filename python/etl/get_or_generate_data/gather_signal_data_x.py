# %%
import pandas as pd
import os


def gather_specific_column_from_csv(
    folder_path, specific_column, output_files, assets, keywords
):
    """
    Reads specific CSV files based on asset names and keywords in the file name.
    Each asset will have an output CSV file where data from all related files (including those containing the keywords)
    are merged together. Includes the 'date' column from each file, converts it to a datetime object, and merges on it.

    :param folder_path: Path to the folder containing CSV files.
    :param specific_column: Name of the column to extract from each CSV file.
    :param output_files: Dictionary of output files where keys are asset names and values are the full path to the output CSV.
    :param assets: List of asset names to filter files by.
    :param keywords: List of keywords that must be present in the file name.
    
    folder_path = input_folder
    specific_column = "_signal"
    output_files = output_files
    assets = assets
    keywords = keywords
    
    """

    # Initialize a dictionary to store DataFrames for each asset
    asset_dfs = {asset: None for asset in assets}

    # Loop over each asset to populate its DataFrame
    for asset in assets:
        # asset = assets[0]

        asset_str_keyword=asset+"_"

        extended_keywords = keywords + [asset_str_keyword]  # Add current asset to keywords

        print(f"running for asset: {asset}")
        for file in os.listdir(folder_path):
            if file.endswith(".csv") and any(
                keyword in file for keyword in extended_keywords
            ):
                print(f"capturing file {file}")
                file_path = os.path.join(folder_path, file)
                df = pd.read_csv(file_path)
                df = pd.read_csv(
                    file_path,
                    usecols=[
                        "date",
                        next(col for col in df.columns if specific_column in col),
                    ],
                )
                assert (
                    df.columns[df.columns.str.contains(specific_column)].size == 1
                ), "More than two column!"
                df["date"] = pd.to_datetime(
                    df["date"]
                ).dt.normalize()  # Normalize date to remove time part if any

                # Check if the column contains only zeros or NaNs
                assert (
                    not df.iloc[:, 1].isna().all()
                ), f"The column '{specific_column}' in the file '{file}' contains only zeros or NaNs."

                # Attribute name of file to second column
                df.columns = ["date", os.path.splitext(file)[0]]

                if asset_dfs[asset] is None:
                    asset_dfs[asset] = df
                else:
                    asset_dfs[asset] = pd.merge(
                        asset_dfs[asset], df, on="date", how="outer"
                    )

    # Output each asset's DataFrame to its respective CSV file
    for asset, asset_df in asset_dfs.items():
        if asset_df is not None:
            asset_df.to_csv(output_files[asset], index=False)
        else:
            print(f"No valid CSV files found for {asset} to concatenate.")

# %%
if __name__ == "__main__":

    # %% Getting the current script directory
    script_dir = os.path.dirname(os.path.abspath(__file__))

    # File path for the CSV data
    input_folder = os.path.join(script_dir, "..", "output_data", "trading_signal_data")

    # File path for output
    output_folder = os.path.join(script_dir, "..", "output_data", "gathered_data")

    # Mapping of assets to output files
    output_files = {
        "di": os.path.join(output_folder, "di_x_data.csv"),
        "ibov": os.path.join(output_folder, "ibov_x_data.csv"),
        "usdbrl": os.path.join(output_folder, "usdbrl_x_data.csv"),
    }

    # Assets and keywords to filter files by
    assets = ["di", "ibov", "usdbrl"]
    keywords = ["generic_keyword_1", "generic_keyword_2"]

    # Example usage
    gather_specific_column_from_csv(
        input_folder, "_signal", output_files, assets, keywords
    )

# %%
