# %% ------------------------------
import pandas as pd
import os
from scipy import stats
import plotly.express as px

def plot_cdi_table(cdi_table):
    fig = px.line(cdi_table, x='date', y='signal', title='CDI Table Plot', labels={'signal': 'Signal', 'date': 'Date'})
    fig.show()

def calculate_moving_mode(series, window_size):
    """Calculate the moving mode for a pandas series."""
    mode_list = series.rolling(window=window_size).apply(lambda x: stats.mode(x)[0])
    return mode_list

# %% ------------------------------
if __name__ == "__main__":

    # Parameter for the length of the moving mode
    moving_mode_length = 21 * 3  # Example value, can be adjusted

    # Getting the current script directory
    script_dir = os.path.dirname(os.path.abspath(__file__))
    # File path for the CSV data
    file_path = os.path.join(script_dir, "..", "output_data", "signal_data", "cdi.csv")
    cdi = pd.read_csv(file_path)

    cdi.rename(columns={"signal": "cdi_diario"}, inplace=True)

    indicator_data_path = os.path.join(
        script_dir, "..", "output_data", "signal_data", "hedge_fund_index.csv"
    )
    hedge_fund_index = pd.read_csv(indicator_data_path)

    # plot_cdi_table(cdi_table = cdi)

    # Merging the dataframes on the date column
    merged_df = pd.merge(hedge_fund_index, cdi, left_on="date", right_on="date")

    merged_df['Returns'] = merged_df['Returns']*100

    # Creating the 'signal' column based on the condition
    merged_df["signal"] = merged_df.apply(
        lambda row: -1 if row["cdi_diario"] > row["Returns"] else 1, axis=1
    )

    # Save the merged_df to a CSV in the same directory as hedge_fund_index.csv
    output_path = os.path.join(
        script_dir, "..", "output_data", "market_anomaly_measures", "quant_hedge_funds.csv"
    )
    merged_df.to_csv(output_path, index=False)

    # Calculate moving mode for the 'signal' column
    merged_df["signal_moving_mode"] = calculate_moving_mode(
        merged_df["signal"], moving_mode_length
    )

    # Resulting dataframe with 'signal_moving_mode' column
    merged_df = merged_df[["date", "Returns", "EquityCurve", "signal_moving_mode"]]

    # Remove 'signal' column and rename 'signal_moving_mode' to 'signal'
    merged_df = merged_df.rename(columns={"signal_moving_mode": "signal"})

    # Save the modified DataFrame back to CSV
    output_path = os.path.join(
        script_dir, "..", "output_data", "market_anomaly_measures", "quant_hedge_funds_smoothed.csv"
    )
    merged_df.to_csv(output_path, index=False)
