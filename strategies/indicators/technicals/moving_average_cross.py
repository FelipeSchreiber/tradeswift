# %% 
import pandas as pd
import os
import plotly.graph_objects as go
from plotly.subplots import make_subplots


# Function to plot velas com RSI (two subplots)
def plot_moving_averages(data,asset):
    # data = plot_table

    # Treat the 'date' column as categorical to avoid gaps
    data['date'] = pd.to_datetime(data['date']).dt.strftime('%Y-%m-%d')  # Remove the time part

    # Create figure com two subplots
    fig = make_subplots(rows=2, cols=1, shared_xaxes=True, 
                        row_heights=[0.7, 0.3], vertical_spacing=0.05, 
                        subplot_titles=('Velas com MAs', 'MA crossover Signal'))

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

    # RSI plot com overbought/oversold levels (second subplot)
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['fast_MA_5'],
            mode='lines',
            name='5 days MA',
            line=dict(color='blue')
        ),
        row=1, col=1
    )

    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['slow_MA_21'],
            mode='lines',
            name='21 days MA',
            line=dict(color='blue', dash='dash')
        ),
        row=1, col=1
    )

    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['fast_MA_50'],
            mode='lines',
            name='50 days MA',
            line=dict(color='green')
        ),
        row=1, col=1
    )

    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['slow_MA_200'],
            mode='lines',
            name='200 days MA',
            line=dict(color='green', dash='dash')
        ),
        row=1, col=1
    )

    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['fast_ma_signal'],
            mode='lines',
            name='Fast MA Signal',
            line=dict(color='black')
        ),
        row=2, col=1
    )

    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['slow_ma_signal'],
            mode='lines',
            name='Slow MA Signal',
            line=dict(color='red')
        ),
        row=2, col=1
    )

    fig.add_trace(
        go.Scatter(
            x=[data['date'].min(), data['date'].max()],
            y=[0, 0],
            line=dict(color='rgba(0,0,0,0.5)', dash='dash'),
            mode='lines',
            showlegend=False),
        row=2, col=1
        )

    # Add horizontal lines for RSI thresholds at 70 (overbought), 30 (oversold), e 50 (middle)

    # Update layout to remove gaps between missing dates e improve date formatting
    fig.update_layout(
        title=f"Ativo B3: {asset}<br>Moving Averages com velas e Sinal Gráfico.",
        height=800,
        showlegend=True,
        xaxis_rangeslider_visible=False  # This removes the range slider at the bottom
    )

    # Treat the x-axis as categorical, ensuring no gaps for missing dates
    fig.update_xaxes(
        type='category',
        tickmode='array',
        tickvals=data['date'][::21],  # Show labels every 7th day (once a week)
        tickangle=-45  # Set the angle of the labels to diagonal
    )

    fig.update_xaxes(showline=True, linewidth=1, linecolor='black', mirror=True)
    fig.update_yaxes(showline=True, linewidth=1, linecolor='black', mirror=True)

    return fig

# function to calculate moving averages
def calculate_moving_average_fast(data, short_window=5, long_window=21):
    # data
    # short_window=5
    # long_window=21

    data[f"fast_MA_{short_window}"] = data["C"].rolling(window=short_window).mean()
    data[f"slow_MA_{long_window}"] = data["C"].rolling(window=long_window).mean()

    data["fast_ma_signal"] = data[f"fast_MA_{short_window}"] - data[f"slow_MA_{long_window}"]

    return data

def calculate_moving_average_slow(data, short_window=50, long_window=200):
    data[f"fast_MA_{short_window}"] = data["C"].rolling(window=short_window).mean()
    data[f"slow_MA_{long_window}"] = data["C"].rolling(window=long_window).mean()

    data["slow_ma_signal"] = data[f"fast_MA_{short_window}"] - data[f"slow_MA_{long_window}"]

    return data

# function to generate trade signals based on moving average crossover
def generate_ma_signals(data):

    # create a column 'signal' com all 0
    data["signal"] = 0

    # buy Sinal (1) when the fast_MA crosses above the slow_MA
    # sell Sinal (-1) when the fast_MA crosses below the slow_MA
    # We use `shift(1)` to check the crossover using the previous period's values
    # buy_signals = (data["slow_ma_signal"] > 0) & (
    #     data["slow_ma_signal"].shift(1) <= 0
    # )
    # sell_signals = (data["slow_ma_signal"] < 0) & (
    #     data["slow_ma_signal"].shift(1) >= 0
    # )

    # data.loc[buy_signals, "signal"] = 1
    # data.loc[sell_signals, "signal"] = -1

    return data


def process_price_data(asset,price_data_path):
    # file_name = file_name_to_process
    # asset = asset

    plot_figure = True

    # define the file paths
    current_dir = os.path.dirname(os.path.abspath(__file__))

    signal_data_dir = os.path.join(
        current_dir, "..", "..", "..", "data_lake", "consumable_objects"
    )
    ma_signal_data_path = os.path.join(signal_data_dir, asset + "_ma_slow_signals.csv")

    # check if the file exists before proceeding
    if not os.path.exists(price_data_path):
        print(f"file not found in price_data directory.")
        raise ValueError

    # Read the csV file
    data = pd.read_csv(price_data_path, parse_dates=["date"])

    # calculate moving averages for the 'C' column
    data = calculate_moving_average_fast(data)
    data = calculate_moving_average_slow(data)

    plot_table = data.tail(84)

    if plot_figure:
        fig = plot_moving_averages(plot_table,asset)
        fig.update_layout(width=800, height=600)
        fig.write_image(os.path.join(
            os.path.dirname(os.path.abspath(__file__)), "..", "..", "..","data_lake","consumable_objects",  f"{asset}_tech_moving_average.pdf"
        ), format='pdf')

    # Generate moving average crossover trade signals
    data = generate_ma_signals(data)

    # shift the signals by one day to act on the Sinal the next day
    data["signal"] = data["signal"].shift(1)

    # ensure the output directory exists
    if not os.path.exists(signal_data_dir):
        os.makedirs(signal_data_dir)

    # save to csV in the specified path
    data.to_csv(ma_signal_data_path, index=False)

    print(f"csV file '{ma_signal_data_path}' has been created com trade signals.")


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
