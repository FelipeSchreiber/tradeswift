import os
import pandas as pd


def calculate_returns(asset):
    """
    Calculate daily returns for a given asset.

    Args:
    asset (str): Asset name ('di', 'ibov', or 'usdbrl')

    Returns:
    DataFrame: A DataFrame containing dates and returns for the asset.
    """
    current_dir = os.path.dirname(os.path.abspath(__file__))
    signal_data_dir = os.path.join(current_dir, "..", "..", "output_data", "price_data")
    asset_file_path = os.path.join(signal_data_dir, f"price_data_{asset}.csv")

    # Read the asset price data
    price_data = pd.read_csv(asset_file_path)
    price_data["date"] = pd.to_datetime(
        price_data["date"]
    )  # Use the 'date' column directly
    price_data.set_index("date", inplace=True)

    # Calculate returns
    price_data["return"] = price_data["C"].pct_change()

    # Drop unnecessary columns
    return_data = price_data[["return"]].dropna().reset_index()

    # Save the output
    output_path = os.path.join(signal_data_dir, f"returns_data_{asset}.csv")
    return_data.to_csv(output_path, index=False)

    return return_data


if __name__ == "__main__":
    assets = ["di", "ibov", "usdbrl"]
    for asset in assets:
        calculate_returns(asset)
