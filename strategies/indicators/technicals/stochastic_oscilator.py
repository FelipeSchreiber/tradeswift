# %%
import pandas as pd
import numpy as np
import os
import plotly.graph_objects as go
from plotly.subplots import make_subplots

def plot_candlestick_with_stochastic(data,asset):
    # Treat the 'date' column as categorical to avoid gaps
    data['date'] = pd.to_datetime(data['date']).dt.strftime('%Y-%m-%d')  # Remove the time part

    # Create figure com three subplots
    fig = make_subplots(
        rows=3, cols=1, shared_xaxes=True,
        row_heights=[0.6, 0.2, 0.2], vertical_spacing=0.05,
        subplot_titles=(
            'Candlestick',
            'Stochastic Oscillator (%K e %D)',
            'Stoch Signal'
        )
    )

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

    # Stochastic Oscillator plot (%K e %D) (second subplot)
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['%K'],
            mode='lines',
            name='%K',
            line=dict(color='blue')
        ),
        row=2, col=1
    )

    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['%d'],
            mode='lines',
            name='%D',
            line=dict(color='orange')
        ),
        row=2, col=1
    )

    # Add horizontal lines for Stochastic Oscillator thresholds at 80 e 20
    fig.add_shape(
        type='line',
        x0=data['date'].min(),
        y0=80,
        x1=data['date'].max(),
        y1=80,
        line=dict(color='gray', dash='dash'),
        xref='x2', yref='y2'
    )

    fig.add_shape(
        type='line',
        x0=data['date'].min(),
        y0=20,
        x1=data['date'].max(),
        y1=20,
        line=dict(color='gray', dash='dash'),
        xref='x2', yref='y2'
    )

    # Stoch Sinal plot (third subplot)
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['stoch_signal'],
            mode='lines',
            name='stoch_signal',
            line=dict(color='green')
        ),
        row=3, col=1
    )

    # Add horizontal dashed line at zero in the third subplot
    fig.add_shape(
        type='line',
        x0=data['date'].min(),
        y0=0,
        x1=data['date'].max(),
        y1=0,
        line=dict(color='gray', dash='dash'),
        xref='x3', yref='y3'
    )

    # Update layout to remove gaps between missing dates e improve date formatting
    fig.update_layout(
        title=f"Ativo B3: {asset}<br>Velas Gráfico, Stochastic Oscilator Gráfico e Sinal Gráfico.",
        height=900,
        showlegend=True,
        xaxis_rangeslider_visible=False  # This removes the range slider at the bottom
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


# function to calculate stochastic Oscillator
def calculate_stochastic_oscillator(data, k_window=14, d_window=3):
    # calculate %K
    low_min = data["L"].rolling(window=k_window).min()
    high_max = data["H"].rolling(window=k_window).max()
    data["%K"] = ((data["C"] - low_min) / (high_max - low_min)) * 100

    # calculate %d
    data["%d"] = data["%K"].rolling(window=d_window).mean()

    data['stoch_signal'] = np.where(data['%K'] > data['%d'], 100 - data['%K'], np.where(data['%K'] < data['%d'], -data['%K'], 0))

    return data


# function to generate trade signals based on stochastic Oscillator crossover
def generate_stoch_signals(data):
    # create a column 'signal' com all 0
    data["signal"] = 0

    # buy Sinal (1) when %K crosses above %d
    # sell Sinal (-1) when %K crosses below %d
    buy_signals = (data["%K"] > data["%d"]) & (
        data["%K"].shift(1) <= data["%d"].shift(1)
    )
    sell_signals = (data["%K"] < data["%d"]) & (
        data["%K"].shift(1) >= data["%d"].shift(1)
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
    stoch_signal_data_path = os.path.join(signal_data_dir, asset + "_stoch_signals.csv")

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

    # calculate stochastic Oscillator for the 'C' column
    data = calculate_stochastic_oscillator(data)

    # Generate stochastic Oscillator crossover trade signals
    data = generate_stoch_signals(data)
    plot_table = data.tail(84)

    fig = plot_candlestick_with_stochastic(plot_table,asset)

    fig.update_layout(width=800, height=600)
    fig.write_image(os.path.join(
        os.path.dirname(os.path.abspath(__file__)), "..", "..", "..","data_lake","consumable_objects",  f"{asset}_tech_stochastic_oscilator.pdf"
    ), format='pdf')

    # data['stoch_signal'] = -data['stoch_signal']

    # shift the signals by one day to act on the Sinal the next day
    data["signal"] = data["signal"].shift(1)

    # ensure the output directory exists
    if not os.path.exists(signal_data_dir):
        os.makedirs(signal_data_dir)

    # save to csV in the specified path
    data.to_csv(stoch_signal_data_path, index=False)

    print(f"csV file '{stoch_signal_data_path}' has been created com trade signals.")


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
