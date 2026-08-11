# %%
import pandas as pd
import os
import numpy as np
# Importing Plotly for plotting
import plotly.graph_objs as go
import matplotlib.pyplot as plt
from pathlib import Path

def create_signal_column(data, column, threshold_zero, distance_to_zero = 0):
    return np.select(
        [data[column] > (threshold_zero+distance_to_zero), data[column] < (threshold_zero-distance_to_zero)],
        [1, -1],
        default=0
    )

# %% ------------------------------
if __name__ == "__main__":

    buckets_division_or_cumulative = "cumulative"

    current_dir = os.path.dirname(os.path.abspath(__file__))
    output_data = os.path.join(
        current_dir, "..", "..", "output_data", "trading_signal_data")
    assets = ["di", "ibov", "usdbrl"]

    for asset in assets:
        # asset = assets[0]
        # asset = assets[1]
        y_data_path = os.path.join(
            current_dir, "..","..", "output_data", "price_data", f"returns_data_{asset}.csv"
        )

        y = pd.read_csv(y_data_path,index_col='date')

        x_data_path = os.path.join(
            current_dir, "..","..", "output_data", "gathered_data", f"{asset}_x_data.csv"
        )
        x = pd.read_csv(x_data_path,index_col='date')

        # Iterate through each column in x_data
        for column in x.columns:
            # column = x.columns[0]
            print(column)
            # Merge y_data with the current column of x_data
            merged_data = pd.merge(y, x[column], left_index=True, right_index=True, how='inner')
            merged_data[column] = merged_data[column].shift(1)

            if "_rsi_" in column:
                long_short_threshold = 50  
            else:
                long_short_threshold = 0

            # Force of signal - AFTER A LIMIT VALUE
            force_signal_data = []
            # Calculate the absolute value of the specified column
            merged_data['abs_column'] = merged_data[column].abs()

            # Create buckets that divide the data into 20 equal parts
            if "_rsi_" in column:
                merged_data.loc[merged_data['abs_column'].notna() & (merged_data['abs_column'] < 50), 'rsi_abs_value'] = 100 - merged_data['abs_column']
                buckets = np.sort(pd.qcut(merged_data['rsi_abs_value'].dropna(), 20, duplicates='drop').unique())
            else:
                buckets = np.sort(pd.qcut(merged_data['abs_column'].dropna(), 20, duplicates='drop').unique())

            # Filter the merged_data table based on each bucket and store in trades
            for i, bucket in enumerate(buckets):
                # i = 5
                # bucket = buckets[i]

                if "_rsi_" in column:
                    limit_value = long_short_threshold-bucket.left
                else:
                    limit_value = bucket.left

                if buckets_division_or_cumulative == "cumulative":
                    # For column1
                    merged_data['trade'] = create_signal_column(merged_data, column, long_short_threshold,limit_value)
                    merged_data[f'strat_{column}_ret_{i}']=merged_data['trade']*merged_data['return']

                    assert merged_data[f'strat_{column}_ret_{i}'].astype(bool).sum() != 0

                    print(merged_data[f'strat_{column}_ret_{i}'].astype(bool).sum()/merged_data[column].astype(bool).sum())
                elif buckets_division_or_cumulative == "buckets":
                    raise BrokenPipeError("develop buckets")

                    merged_data['trade'] = create_signal_column(merged_data, column, long_short_threshold)
                    trades = merged_data[merged_data['abs_column'].between(bucket.left, bucket.right, inclusive='both')]
                    trades = trades.copy()
                    trades.loc[:, 'portfolio_ret'] = trades['trade'] * trades['return']

                else:
                    raise BrokenPipeError("buckets_division_or_cumulative can be buckets or cumulative")

            if "_rsi_" in column:
                merged_data.drop(['rsi_abs_value'], axis=1, inplace=True)
            # Remove columns equal for all
            merged_data.drop(['return', column, 'abs_column', 'trade'], axis=1, inplace=True)

            # Initialize 'asset_data' before checking its value
            if 'asset_data' not in locals():
                asset_data = None

            # Check if 'asset_data' is None, or if it's a DataFrame, check if it's empty
            if asset_data is None or asset_data.empty:
                asset_data = merged_data.copy()
            else:
                asset_data = pd.merge(asset_data, merged_data, left_index=True, right_index=True, how='outer')

    asset_data.to_csv(os.path.join(output_data, "all_trading_strategies.csv"))

    # teste = pd.DataFrame(asset_data.columns)

# %%
