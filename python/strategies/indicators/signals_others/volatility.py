import pandas as pd
import os
import numpy as np


# function to calculate eWMA volatility
def calculate_ewma_volatility(data, span=30):
    # Log returns
    data["Log_Return"] = np.log(data["C"] / data["C"].shift(1))

    # calculate the variance
    data["Variance"] = data["Log_Return"].ewm(span=span).var()

    # calculate the standard deviation (volatility)
    data["Volatility"] = np.sqrt(data["Variance"])

    return data


def process_price_data(file_name, asset):
    # define the file paths
    current_dir = os.path.dirname(os.path.abspath(__file__))
    price_data_path = os.path.join(
        current_dir, "..", "output_data", "price_data", file_name
    )
    signal_data_dir = os.path.join(current_dir, "..", "output_data", "signal_data")
    volatility_data_path = os.path.join(signal_data_dir, asset + "_ewma_vol.csv")

    # check if the file exists before proceeding
    if not os.path.exists(price_data_path):
        print(f"file {file_name} not found in price_data directory.")
        return

    # Read the csV file
    data = pd.read_csv(price_data_path, parse_dates=["date"])

    # calculate eWMA volatility for the 'C' column
    data = calculate_ewma_volatility(data)

    # ensure the output directory exists
    if not os.path.exists(signal_data_dir):
        os.makedirs(signal_data_dir)

    # save to csV in the specified path
    data[["date", "C", "Volatility"]].to_csv(volatility_data_path, index=False)

    print(f"csV file '{volatility_data_path}' has been created with eWMA volatility.")


# If you want this script to process a file when run directly, use the following:
if __name__ == "__main__":
    # specify the file name here
    assets = ["di", "ibov", "usdbrl"]

    for asset in assets:
        file_name_to_process = "price_data_" + asset + ".csv"
        process_price_data(file_name_to_process, asset)
