import pandas as pd
import plotly.graph_objects as go
from plotly.subplots import make_subplots
import os
import glob


class Backtester:
    def __init__(self, price_csv_path, signal_csv_path):
        self.price_data = pd.read_csv(price_csv_path, parse_dates=["date"])
        self.signal_data = pd.read_csv(signal_csv_path, parse_dates=["date"])
        # drop the 'C' column from signal_data if it exists
        if "C" in self.signal_data.columns:
            self.signal_data.drop(columns=["C"], inplace=True)
        if "returns" in self.signal_data.columns:
            self.signal_data.drop(columns=["returns"], inplace=True)
        self.merged_data()
        self.returns = None

    def merged_data(self):
        self.signal_data.set_index("date", inplace=True)
        self.price_data.set_index("date", inplace=True)
        # suffixes are added to columns of the left dataframe (price_data) that overlap with those in the right dataframe (signal_data), except for the merging key 'date'.
        self.data = self.price_data.join(self.signal_data, how="left")

    def backtest(self):
        self.data["position"] = self.data[
            "signal"
        ].shift()  # shift the signals to simulate next-day execution
        self.data["Market_Return"] = self.data["C"].pct_change()
        self.data["strategy_Return"] = (
            self.data["Market_Return"] * self.data["position"]
        )

        # drop any NaNs that could result from the pct_change() or signal shifting
        self.data.dropna(subset=["strategy_Return"], inplace=True)

        # compute the cumulative return using cumprod on the adjusted returns
        self.data["cumulative_Return"] = (1 + self.data["strategy_Return"]).cumprod()

        # To print specific dates:
        # self.data['position'].loc['2010-02-20':'2010-02-26']
        # self.data['cumulative_Return'].loc['2010-01-05':'2010-01-08']

    def plot_results(self, graph_title="backtest Results", shaded_area=False):
        # create a figure with two subplots stacked vertically
        fig = make_subplots(
            rows=2,
            cols=1,
            shared_xaxes=True,
            vertical_spacing=0.1,
            subplot_titles=("C", "strategy equity curve"),
            row_heights=[0.5, 0.5],
        )

        # plot the price data on the first subplot
        fig.add_trace(
            go.Scatter(x=self.data.index, y=self.data["C"], mode="lines", name="C"),
            row=1,
            col=1,
        )

        # plot the strategy equity curve on the second subplot
        fig.add_trace(
            go.Scatter(
                x=self.data.index,
                y=self.data["cumulative_Return"],
                mode="lines",
                name="strategy equity curve",
            ),
            row=2,
            col=1,
        )

        # Initialize the start index for the shaded area
        start_idx = None

        if shaded_area:
            # Iterate through the dataframe and add shaded areas for each position held period
            for i in range(len(self.data)):
                position = self.data["signal"].iloc[i]

                # If the current position is not neutral
                if position in [1, -1]:
                    if start_idx is None:
                        start_idx = self.data.index[i]
                    # check if this is a single entry (or the last entry) for the position
                    if (
                        i == len(self.data) - 1
                        or self.data["signal"].iloc[i + 1] == 0
                        or self.data["signal"].iloc[i + 1] != position
                    ):
                        end_idx = self.data.index[i]
                        if i != len(self.data) - 1:
                            # Move end index to the next time stamp if it is not the last row
                            end_idx = self.data.index[i + 1]
                        color = "green" if position == 1 else "red"
                        opacity = 0.5 if i == len(self.data) - 1 else 0.8

                        # Add the shaded area to the plot
                        fig.add_vrect(
                            x0=start_idx,
                            x1=end_idx,
                            fillcolor=color,
                            opacity=opacity,
                            layer="below",
                            line_width=0,
                            row=1,
                            col=1,
                        )

                        # Reset the start_idx for the next position
                        start_idx = None
                else:
                    # If the position is neutral and start_idx is set, close the previous section
                    if start_idx is not None:
                        end_idx = self.data.index[i]
                        color = (
                            "green" if self.data["signal"].iloc[i - 1] == 1 else "red"
                        )
                        fig.add_vrect(
                            x0=start_idx,
                            x1=end_idx,
                            fillcolor=color,
                            opacity=0.8,
                            layer="below",
                            line_width=0,
                            row=1,
                            col=1,
                        )
                        start_idx = (
                            None  # Reset the start index after adding the shaded area
                        )

        # Update layout information with the custom title
        fig.update_layout(
            title=graph_title, xaxis_title="date", yaxis_title="Value", height=600
        )
        fig.update_xaxes(title_text="date", showgrid=False, row=2, col=1)
        fig.update_yaxes(title_text="C", showgrid=False, row=1, col=1)
        fig.update_yaxes(title_text="cumulative Return", showgrid=False, row=2, col=1)

        # [Rest of the code remains the same]

        fig.show()


if __name__ == "__main__":
    # Get the directory of the currently executing script
    script_dir = os.path.dirname(os.path.abspath(__file__))

    # construct the path to the trading_signal_data folder
    signal_folder_path = os.path.join(
        script_dir, "..", "output_data", "trading_signal_data"
    )
    signal_folder_path = os.path.normpath(signal_folder_path)

    # Get a list of all csV files in the trading_signal_data folder
    signal_files = glob.glob(os.path.join(signal_folder_path, "*.csv"))

    signal_files = [
        os.path.join(
            script_dir, "..", "output_data", "market_anomaly_measures", "quant_hedge_funds.csv"
        )
    ]

    for signal_file in signal_files:
        print(signal_file)

        # Extract the file name from the signal_file path
        file_name = os.path.basename(signal_file)

        # construct the relative path to the price_data
        price_path = os.path.join(
            script_dir, "..", "output_data", "price_data", "price_data_usdbrl.csv"
        )
        price_path = os.path.normpath(price_path)

        # The signal_file variable already holds the full path to each csV file
        backtester = Backtester(price_path, signal_file)
        backtester.backtest()
        backtester.plot_results(file_name, shaded_area=True)
