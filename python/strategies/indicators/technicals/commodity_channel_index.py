# %%
import os
import numpy as np
import plotly.graph_objects as go
import pandas as pd
from plotly.subplots import make_subplots

# Function to plot velas com CCI (two subplots)
def plot_cci(data,asset):
    # Treat the 'date' column as categorical to avoid gaps
    data['date'] = pd.to_datetime(data['date']).dt.strftime('%Y-%m-%d')  # Remove the time part

    # Create figure com two subplots
    fig = make_subplots(rows=2, cols=1, shared_xaxes=True, 
                        row_heights=[0.7, 0.3], vertical_spacing=0.05, 
                        subplot_titles=('Velas com Buy/Sell Signals', 'CCI com Thresholds'))

    # velas chart com Buy/Sell signals (first subplot)
    fig.add_trace(
        go.Candlestick(
            x=data['date'],
            open=data['O'],
            high=data['H'],
            low=data['L'],
            close=data['C'],
            name='Candlestick'
        ),
        row=1, col=1
    )

    # CCI plot com thresholds (second subplot)
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['CCI_signal'],
            mode='lines',
            name='CCI',
            line=dict(color='blue')
        ),
        row=2, col=1
    )

    # Add horizontal lines for thresholds at +100 e -100
    fig.add_shape(
        type='line',
        x0=data['date'].min(),
        y0=100,
        x1=data['date'].max(),
        y1=100,
        line=dict(color='gray', dash='dash'),
        row=2, col=1
    )

    fig.add_shape(
        type='line',
        x0=data['date'].min(),
        y0=-100,
        x1=data['date'].max(),
        y1=-100,
        line=dict(color='gray', dash='dash'),
        row=2, col=1
    )

    # Update layout to remove gaps between missing dates e improve date formatting
    fig.update_layout(
        title=f"Ativo B3: {asset}<br>Velas e CCI Gráfico",
        height=800,
        showlegend=True,
        xaxis_rangeslider_visible=False  # This removes the range slider at the bottom
    )

    # Treat the x-axis as categorical, ensuring no gaps for missing dates
    fig.update_xaxes(
        type='category',
        tickmode='array',
        tickvals=data['date'][::7],
        tickangle=-45  # Set the angle of the labels to diagonal
    )

    fig.update_xaxes(showline=True, linewidth=1, linecolor='black', mirror=True)
    fig.update_yaxes(showline=True, linewidth=1, linecolor='black', mirror=True)

    return fig

# Function to calculate the Commodity Channel Index (CCI)
def calculate_cci(data, period=20):
    # Calculate the Typical Price (Tp)
    data["Tp"] = (data["H"] + data["L"] + data["C"]) / 3
    # Calculate the Moving Average of the Typical Price
    ccI_MA = data["Tp"].rolling(window=period).mean()

    # Define a custom function to calculate Mean Absolute Deviation
    def custom_mad(values):
        mean = np.mean(values)
        return np.mean(np.abs(values - mean))

    # Apply custom MAD function to the rolling window
    Md = data["Tp"].rolling(window=period).apply(custom_mad, raw=True)
    # Calculate CCI
    data["CCI_signal"] = (data["Tp"] - ccI_MA) / (0.015 * Md)

    return data


# function to generate trade signals based on ccI
def generate_cci_signals(data, threshold=100):
    # create a column 'signal' com all 0
    data["signal"] = 0

    # data['CCI'].fillna(100, inplace=True)

    # buy Sinal (1) when the ccI crosses above -threshold
    # sell Sinal (-1) when the ccI crosses below threshold
    buy_signals = (data["CCI_signal"] > -threshold) & (
        data["CCI_signal"].shift(1) <= -threshold
    )
    sell_signals = (data["CCI_signal"] < threshold) & (
        data["CCI_signal"].shift(1) >= threshold
    )

    data.loc[buy_signals, "signal"] = 1
    data.loc[sell_signals, "signal"] = -1

    return data


def process_price_data(asset,price_data_path):
    """
    asset = "VBBR3"
    price_data_path = os.path.join(
        os.path.dirname(os.path.abspath(__file__)),
        "..", "..", "..", "data_lake", "data_extracted", "data_base", "equity_b3",
        f"prices_{asset}.csv",
    )
    """
    # file_name = file_name_to_process
    # asset = asset

    # define the file paths
    current_dir = os.path.dirname(os.path.abspath(__file__))

    signal_data_dir = os.path.join(
        current_dir, "..", "..", "..", "data_lake", "consumable_objects"
    )
    cci_signal_data_path = os.path.join(signal_data_dir, asset + "_cci_signals.csv")

    # check if the file exists before proceeding
    if not os.path.exists(price_data_path):
        print(f"file not found in price_data directory.")
        raise ValueError

    # Read the csV file
    data = pd.read_csv(price_data_path, parse_dates=["date"])

    # calculate ccI for the 'C' column
    data = calculate_cci(data)

    # Generate ccI trade signals
    data = generate_cci_signals(data)
    plot_table = data.tail(84)
    
    fig = plot_cci(plot_table,asset)
    fig.update_layout(width=800, height=600)

    # fig.show()
    fig.write_image(os.path.join(
        os.path.dirname(os.path.abspath(__file__)), "..", "..", "..","data_lake","consumable_objects",  f"{asset}_tech_cci.pdf"
    ), format='pdf')

    # shift the signals by one day to act on the Sinal the next day
    data["signal"] = data["signal"].shift(1)

    # ensure the output directory exists
    if not os.path.exists(signal_data_dir):
        os.makedirs(signal_data_dir)

    # save to csV in the specified path
    data.to_csv(cci_signal_data_path, index=False)

    print(f"csV file '{cci_signal_data_path}' has been created com trade signals.")


# %% If you want this script to process a file when run directly, use the following:
if __name__ == "__main__":
    # specify the file name here
    asset = "VBBR3"
    price_data_path = os.path.join(
        os.path.dirname(os.path.abspath(__file__)),
        "..", "..", "..", "data_lake", "data_extracted", "data_base", "equity_b3",
        f"prices_{asset}.csv",
    )

    process_price_data(asset,price_data_path)

