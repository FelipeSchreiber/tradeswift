# %%
import pandas as pd
import os
import numpy as np
import plotly.graph_objects as go
from plotly.subplots import make_subplots

def plot_adx(data,asset):
    # Treat the 'date' column as categorical to avoid gaps
    data['date'] = pd.to_datetime(data['date']).dt.strftime('%Y-%m-%d')

    # Create figure com two subplots
    fig = make_subplots(rows=3, cols=1, shared_xaxes=True, 
                        row_heights=[0.7, 0.3,0.3], vertical_spacing=0.05, 
                        subplot_titles=('Velas com ADX', 'ADX, +DI e -DI', 'ADX Signal'))

    # velas (first subplot)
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

    # ADX, +DI e -DI (second subplot)
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['adx'],
            mode='lines',
            name='ADX',
            line=dict(color='blue')
        ),
        row=2, col=1
    )
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['plus_di'],
            mode='lines',
            name='+DI',
            line=dict(color='green')
        ),
        row=2, col=1
    )
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['minus_di'],
            mode='lines',
            name='-DI',
            line=dict(color='red')
        ),
        row=2, col=1
    )

    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['ADX_signal'],
            mode='lines',
            name='ADX Signal',
            line=dict(color='black')
        ),
        row=3, col=1
    )

    fig.add_trace(
        go.Scatter(
            x=[data['date'].min(), data['date'].max()],
            y=[0, 0],
            line=dict(color='rgba(0,0,0,0.5)', dash='dash'),
            mode='lines',
            showlegend=False),
        row=3, col=1
        )

    # Update layout to remove gaps between missing dates e improve date formatting
    fig.update_layout(
        title=f"Ativo B3: {asset}<br>Average Directional Index com velas e Sinal Gráfico.",
        height=800,
        showlegend=True,
        xaxis_rangeslider_visible=False,
        xaxis2_rangeslider_visible=False  # Removes the range slider on the second subplot
    )

    # Treat the x-axis as categorical, ensuring no gaps for missing dates
    fig.update_xaxes(
        type='category',
        tickmode='array',
        tickvals=data['date'][::7],  # Show labels every 7th day (once a week)
        tickangle=-45  # Set the angle of the labels to diagonal
    )

    fig.update_xaxes(showline=True, linewidth=1, linecolor='black', mirror=True)
    fig.update_yaxes(showline=True, linewidth=1, linecolor='black', mirror=True)

    return fig

# Function to calculate the Average Directional Index (ADX) e its components
def calculate_adx(data, window=14):
    # Calculate the differences between consecutive highs e lows
    high_diff = data["H"].diff()
    low_diff = -data["L"].diff()

    # Determine the positive e negative directional movements
    plus_dm = np.where((high_diff > low_diff) & (high_diff > 0), high_diff, 0)
    minus_dm = np.where((low_diff > high_diff) & (low_diff > 0), low_diff, 0)

    # Calculate the True Range
    tr = np.maximum.reduce(
        [
            data["H"] - data["L"],
            abs(data["H"] - data["C"].shift()),
            abs(data["L"] - data["C"].shift()),
        ]
    )

    # Smooth the True Range e directional movements using Wilder's smoothing method
    smooth_tr = pd.Series(tr).rolling(window=window, min_periods=1).sum()
    smooth_plus_dm = pd.Series(plus_dm).rolling(window=window, min_periods=1).sum()
    smooth_minus_dm = pd.Series(minus_dm).rolling(window=window, min_periods=1).sum()

    # Calculate the Directional Indicators
    plus_di = 100 * smooth_plus_dm / smooth_tr
    minus_di = 100 * smooth_minus_dm / smooth_tr

    # Calculate the Directional Movement Index
    dx = 100 * abs((plus_di - minus_di) / (plus_di + minus_di))

    # Calculate the ADX
    adx = dx.rolling(window=window, min_periods=1).mean()

    # Add calculated indicators to the data frame
    data["plus_di"] = plus_di
    data["minus_di"] = minus_di
    data["adx"] = adx
    data["ADX_signal"] = np.where(plus_di > minus_di, adx, -adx)

    return data


# function to generate trade signals based on AdX e dI crossover
def generate_adx_signals(data, adx_threshold=25):
    data["signal"] = 0

    # buy Sinal (1) when +dI crosses above -dI e AdX is above the threshold
    # sell Sinal (-1) when +dI crosses below -dI e AdX is above the threshold
    buy_signals = (data["plus_di"] > data["minus_di"]) & (
        data["ADX_signal"] > adx_threshold
    )
    sell_signals = (data["plus_di"] < data["minus_di"]) & (
        data["ADX_signal"] > adx_threshold
    )

    data.loc[buy_signals, "signal"] = 1
    data.loc[sell_signals, "signal"] = -1

    return data


def process_price_data(asset,price_data_path):
    # file_name = file_name_to_process
    # asset = asset

    # define the file paths
    current_dir = os.path.dirname(os.path.abspath(__file__))

    signal_data_dir = os.path.join(
        current_dir, "..", "..", "..", "data_lake", "consumable_objects"
    )
    adx_signal_data_path = os.path.join(signal_data_dir, asset + "_adx_signals.csv")

    # check if the file exists before proceeding
    if not os.path.exists(price_data_path):
        print(f"file not found in price_data directory.")
        raise ValueError

    # Read the csV file
    data = pd.read_csv(price_data_path, parse_dates=["date"])

    # ensure the necessary columns 'L', 'H', 'C' are present
    if not {"L", "H", "C"}.issubset(data.columns):
        print(f"Required columns 'L', 'H', 'C' are missing in the data.")
        raise ValueError

    # calculate AdX e its components
    data = calculate_adx(data)
    plot_table = data.tail(84)

    fig = plot_adx(plot_table,asset)
    # fig.show()
    fig.update_layout(width=800, height=600)

    fig.write_image(os.path.join(
        os.path.dirname(os.path.abspath(__file__)), "..", "..", "..","data_lake","consumable_objects",  f"{asset}_tech_adx.pdf"
    ), format='pdf')

    # Generate AdX e dI crossover trade signals
    data = generate_adx_signals(data)

    # shift the signals by one day to act on the Sinal the next day
    data["signal"] = data["signal"].shift(1)

    # ensure the output directory exists
    if not os.path.exists(signal_data_dir):
        os.makedirs(signal_data_dir)

    # save to csV in the specified path
    data.to_csv(adx_signal_data_path, index=False)

    print(f"csV file '{adx_signal_data_path}' has been created com trade signals.")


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
