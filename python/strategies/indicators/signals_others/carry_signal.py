import pandas as pd
import os
import numpy as np


def read_and_merge_data():
    # define the file paths
    current_dir = os.path.dirname(os.path.abspath(__file__))
    volatility_data_path = os.path.join(
        current_dir, "..", "output_data", "signal_data", "ewma_volatility.csv"
    )
    cdi_data_path = os.path.join(
        current_dir, "..", "output_data", "signal_data", "cdi.csv"
    )

    # check if the files exist
    if not os.path.exists(volatility_data_path):
        print(f"file ewma_volatility.csv not found in signal_data directory.")
        return None
    if not os.path.exists(cdi_data_path):
        print(f"file cdi.csv not found in signal_data directory.")
        return None

    # Read the csV files
    volatility_data = pd.read_csv(volatility_data_path, parse_dates=["date"])
    cdi_data = pd.read_csv(cdi_data_path, parse_dates=["data"])

    # Merge the data on date columns
    merged_data = pd.merge(
        left=cdi_data, right=volatility_data, left_on="data", right_on="date"
    )

    return merged_data


def calculate_indicator(data):
    # calculate the indicator as the ratio of 'valor' to 'volatility'
    data["Indicator"] = data["valor"] / data["Volatility"]

    # create 'signal' column by multiplying 'Indicator' by 4
    data["signal"] = data["Indicator"] / 4
    return data


def save_indicator_data(data):
    # define the output path
    current_dir = os.path.dirname(os.path.abspath(__file__))
    indicator_data_path = os.path.join(
        current_dir, "..", "output_data", "trading_signal_data", "carry_ratio.csv"
    )

    # save to csV
    data[["date", "Indicator", "signal"]].to_csv(indicator_data_path, index=False)
    print(
        f"csV file '{indicator_data_path}' has been created with the calculated indicator."
    )


if __name__ == "__main__":
    # process the data
    merged_data = read_and_merge_data()
    if merged_data is not None:
        indicator_data = calculate_indicator(merged_data)
        save_indicator_data(indicator_data)
