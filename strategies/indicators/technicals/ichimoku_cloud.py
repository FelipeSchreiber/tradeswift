# %%
import pandas as pd
import os
import plotly.graph_objects as go
from plotly.subplots import make_subplots

# Function to plot Ichimoku Cloud com velas chart
def plot_ichimoku_cloud(data,asset):
    # Remove time part from the date column
    data['date'] = pd.to_datetime(data['date']).dt.strftime('%Y-%m-%d')

        # Create figure com two subplots
    fig = make_subplots(rows=2, cols=1, shared_xaxes=True, 
                        row_heights=[0.7, 0.3], vertical_spacing=0.05, 
                        subplot_titles=('Ichimoku Cloud', 'Ichimoku Signal'))

    # velas chart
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

    # Add Ichimoku Cloud lines
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['Tenkan-sen'],
            mode='lines',
            name='Tenkan-sen',
            line=dict(color='blue')
        ),
        row=1, col=1
    )
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['Kijun-sen'],
            mode='lines',
            name='Kijun-sen',
            line=dict(color='red')
        ),
        row=1, col=1
    )
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['chikou_span'],
            mode='lines',
            name='Chikou Span',
            line=dict(color='green')
        ),
        row=1, col=1
    )
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['senkou_span_a'],
            mode='lines',
            name='Senkou Span A',
            line=dict(color='orange')
        ),
        row=1, col=1
    )
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['senkou_span_b'],
            mode='lines',
            name='Senkou Span B',
            line=dict(color='purple')
        ),
        row=1, col=1
    )

    # Fill the cloud area between Senkou Span A e Senkou Span B
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['senkou_span_a'],
            fill='tonexty',
            fillcolor='rgba(255, 200, 200, 0.5)',
            mode='none',
            name='Cloud'
        ),
        row=1, col=1
    )

    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['senkou_span_b'],
            fill='tonexty',
            fillcolor='rgba(200, 200, 255, 0.5)',
            mode='none',
            name='Cloud'
        ),
        row=1, col=1
    )

    # Start Sinal Gráfico
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['ichimoku_signal'],
            mode='lines',
            name='Ichimoku Signal',
            line=dict(color='black')
        ),
        row=2, col=1
    )

    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['S1'],
            mode='lines',
            name='S1',
            line=dict(color='black', dash='dash')
        ),
        row=2, col=1
    )

    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['S2'],
            mode='lines',
            name='S2',
            line=dict(color='black', dash='dot')
        ),
        row=2, col=1
    )

    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['S3'],
            mode='lines',
            name='S3',
            line=dict(color='black', dash='dashdot')
        ),
        row=2, col=1
    )

    # Update layout for better appearance
    fig.update_layout(
        title=f"Ativo B3: {asset}<br>Ichimoku Cloud com velas e Sinal Gráfico.",
        xaxis_title="",
        yaxis_title="Price",
        height=800,
        showlegend=True,
        xaxis_rangeslider_visible=False
    )

    # Treat the x-axis as categorical to avoid gaps in missing dates
    fig.update_xaxes(
        type='category',
        tickmode='array',
        tickvals=data['date'][::7],  # Show labels every 7th day (once a week)
        tickangle=-45  # Set the angle of the labels to diagonal
    )

    fig.update_xaxes(showline=True, linewidth=1, linecolor='black', mirror=True)
    fig.update_yaxes(showline=True, linewidth=1, linecolor='black', mirror=True)

    return fig


# function to calculate Ichimoku cloud
def calculate_ichimoku_cloud(data):
    high_9 = data["H"].rolling(window=9).max()
    low_9 = data["L"].rolling(window=9).min()
    data["Tenkan-sen"] = (high_9 + low_9) / 2

    high_26 = data["H"].rolling(window=26).max()
    low_26 = data["L"].rolling(window=26).min()
    data["Kijun-sen"] = (high_26 + low_26) / 2

    data["senkou_span_a"] = ((data["Tenkan-sen"] + data["Kijun-sen"]) / 2).shift(26)

    high_52 = data["H"].rolling(window=52).max()
    low_52 = data["L"].rolling(window=52).min()
    data["senkou_span_b"] = ((high_52 + low_52) / 2).shift(26)

    data["chikou_span"] = data["C"].shift(-26)

    data["S1"] = 0
    data.loc[data["C"] > data["senkou_span_a"], "S1"] = data["C"] / data["senkou_span_a"] - 1
    data.loc[data["C"] < data["senkou_span_b"], "S1"] = data["C"] / data["senkou_span_b"] - 1

    data["S2"] = data["Tenkan-sen"]/data["Kijun-sen"]-1

    data["S3"] = 0
    shifted_close = data["C"].shift(26)
    data["S3"]= data["chikou_span"] / shifted_close - 1

    data["ichimoku_signal"] = data["S1"]+data["S2"]+data["S3"]

    return data


# function to generate trade signals based on Ichimoku cloud crossover
def generate_ichimoku_signals(data):
    data["signal"] = 0

    # buy Sinal (1) when price crosses above both senkou_span_a e b
    # sell Sinal (-1) when price crosses below both senkou_span_a e b
    buy_signals = (data["C"] > data["senkou_span_a"]) & (
        data["C"] > data["senkou_span_b"]
    )
    sell_signals = (data["C"] < data["senkou_span_a"]) & (
        data["C"] < data["senkou_span_b"]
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
    ichimoku_signal_data_path = os.path.join(
        signal_data_dir, asset + "_ichimoku_signals.csv"
    )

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

    # calculate Ichimoku cloud
    data = calculate_ichimoku_cloud(data)

    plot_table = data.tail(84)
    fig = plot_ichimoku_cloud(plot_table,asset)

    fig.update_layout(width=800, height=600)
    fig.write_image(os.path.join(
        os.path.dirname(os.path.abspath(__file__)), "..", "..", "..","data_lake","consumable_objects",  f"{asset}_tech_ichimoku.pdf"
    ), format='pdf')

    # Generate Ichimoku cloud crossover trade signals
    data = generate_ichimoku_signals(data)

    # shift the signals by one day to act on the Sinal the next day
    data["signal"] = data["signal"].shift(1)

    # ensure the output directory exists
    if not os.path.exists(signal_data_dir):
        os.makedirs(signal_data_dir)

    # save to csV in the specified path
    data.to_csv(ichimoku_signal_data_path, index=False)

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