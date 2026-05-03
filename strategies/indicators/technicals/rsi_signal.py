# %% 
import pandas as pd
import os
import plotly.graph_objects as go
from plotly.subplots import make_subplots

# Function to plot velas com RSI (two subplots)
def plot_candlestick_with_rsi(data,asset):
    # Treat the 'date' column as categorical to avoid gaps
    data['date'] = pd.to_datetime(data['date']).dt.strftime('%Y-%m-%d')  # Remove the time part

    # Create figure com two subplots
    fig = make_subplots(rows=2, cols=1, shared_xaxes=True, 
                        row_heights=[0.7, 0.3], vertical_spacing=0.05, 
                        subplot_titles=('Velas RSI Signals', 'RSI com Overbought/Oversold'))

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
            y=data['RSI_signal'],
            mode='lines',
            name='RSI',
            line=dict(color='blue')
        ),
        row=2, col=1
    )

    # Add horizontal lines for RSI thresholds at 70 (overbought), 30 (oversold), e 50 (middle)
    fig.add_shape(
        type='line',
        x0=data['date'].min(),
        y0=70,
        x1=data['date'].max(),
        y1=70,
        line=dict(color='gray', dash='dash'),
        row=2, col=1
    )

    fig.add_shape(
        type='line',
        x0=data['date'].min(),
        y0=30,
        x1=data['date'].max(),
        y1=30,
        line=dict(color='gray', dash='dash'),
        row=2, col=1
    )

    fig.add_shape(
        type='line',
        x0=data['date'].min(),
        y0=50,
        x1=data['date'].max(),
        y1=50,
        line=dict(color='black', dash='solid'),
        row=2, col=1
    )

    # Update layout to set RSI y-axis from 0 to 100
    fig.update_yaxes(range=[0, 100], row=2, col=1)

    # Update layout to remove gaps between missing dates e improve date formatting
    fig.update_layout(
        title=f"Ativo B3: {asset}<br>Velas e RSI Gráfico",
        height=800,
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


# function to calculate RSI
def calculate_rsi(data, window=14):
    delta = data["C"].diff()
    gain = (delta.where(delta > 0, 0)).rolling(window=window).mean()
    loss = (-delta.where(delta < 0, 0)).rolling(window=window).mean()

    rs = gain / loss
    data["RSI_signal"] = 100 - (100 / (1 + rs))
    return data


# function to generate trade signals based on RSI
def generate_rsi_signals(data, low_threshold=30, high_threshold=70):
    data["signal"] = 0

    # buy Sinal (1) when RSI crosses above the low threshold
    # sell Sinal (-1) when RSI crosses below the high threshold
    buy_signals = (data["RSI_signal"] < low_threshold) & (
        data["RSI_signal"].shift(1) >= low_threshold
    )
    sell_signals = (data["RSI_signal"] > high_threshold) & (
        data["RSI_signal"].shift(1) <= high_threshold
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
    rsi_signal_data_path = os.path.join(signal_data_dir, asset + "_rsi_signals.csv")

    # check if the file exists before proceeding
    if not os.path.exists(price_data_path):
        print(f"file not found in price_data directory.")
        raise ValueError

    # Read the CSV file
    data = pd.read_csv(price_data_path, parse_dates=["date"])

    # Calculate RSI for the 'C' column
    data = calculate_rsi(data)

    # Generate RSI-based trade signals
    data = generate_rsi_signals(data)
    plot_table = data.tail(84)

    fig= plot_candlestick_with_rsi(plot_table,asset)

    fig.update_layout(width=800, height=600)
    fig.write_image(os.path.join(
        os.path.dirname(os.path.abspath(__file__)), "..", "..", "..","data_lake","consumable_objects",  f"{asset}_tech_rsi.pdf"
    ), format='pdf')

    # shift the signals by one day to act on the Sinal the next day
    data["signal"] = data["signal"].shift(1)

    # ensure the output directory exists
    if not os.path.exists(signal_data_dir):
        os.makedirs(signal_data_dir)

    # save to CSV in the specified path
    data.to_csv(rsi_signal_data_path, index=False)

    print(f"CSV file '{rsi_signal_data_path}' has been created com trade signals.")


# %% If you want this script to process a file when run directly, use the following:
if __name__ == "__main__":
    asset = "VBBR3"
    price_data_path = os.path.join(
        os.path.dirname(os.path.abspath(__file__)),
        "..", "..", "..", "data_lake", "data_extracted", "data_base", "equity_b3",
        f"prices_{asset}.csv",
    )


    process_price_data(asset,price_data_path)
