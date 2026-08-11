#%%
import pandas as pd
import os
import plotly.graph_objects as go
from plotly.subplots import make_subplots

# Function to plot velas com EMA on top e MACD + Sinal Line + Histograma on bottom (two subplots)
def plot_candlestick_with_ema_macd(data,asset):
    # Treat the 'date' column as categorical to avoid gaps
    data['date'] = pd.to_datetime(data['date']).dt.strftime('%Y-%m-%d')  # Remove the time part

    # Create figure com two subplots
    fig = make_subplots(rows=2, cols=1, shared_xaxes=True, 
                        row_heights=[0.7, 0.3], vertical_spacing=0.05, 
                        subplot_titles=('Velas com EMA 12 e EMA 26', 'MACD, Sinal Line, e Histograma'))

    # velas e EMA (first subplot)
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
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['eMA_12'],
            mode='lines',
            name='EMA 12'
        ),
        row=1, col=1
    )
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['eMA_26'],
            mode='lines',
            name='EMA 26'
        ),
        row=1, col=1
    )

    # MACD e Sinal Line (second subplot)
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['MAcd_difference'],
            mode='lines',
            name='MACD'
        ),
        row=2, col=1
    )
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['signal_trend'],
            mode='lines',
            name='Sinal Line'
        ),
        row=2, col=1
    )
    
    # Histograma (difference between MACD e Sinal Line)
    fig.add_trace(
        go.Bar(
            x=data['date'],
            y=data['MAcd_signal'],
            name='Histogram',
            marker_color='gray'
        ),
        row=2, col=1
    )

    # Add a horizontal line at zero (on the MACD subplot)
    fig.add_hline(
        y=0, line=dict(color="black", width=2), row=2, col=1
    )

    # Update layout to remove gaps between missing dates e improve date formatting
    fig.update_layout(
        title=f"Ativo B3: {asset}<br>Average Convergence Divergence com velas e gráfico do sinal.",
        xaxis_title='',
        yaxis_title='Price',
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


# function to calculate MAcd e Sinal line
def calculate_macd(data, short_window=12, long_window=26, signal_window=9):
    # data = data 
    # short_window=12 
    # long_window=26 
    # signal_window=9

    # calculate the short-term eMA (fast line)
    data["eMA_12"] = data["C"].ewm(span=short_window, adjust=False).mean()

    # calculate the long-term eMA (slow line)
    data["eMA_26"] = data["C"].ewm(span=long_window, adjust=False).mean()

    # calculate the MAcd line
    data["MAcd_difference"] = data["eMA_12"] - data["eMA_26"]

    # calculate the Sinal line
    data["signal_trend"] = (
        data["MAcd_difference"].ewm(span=signal_window, adjust=False).mean()
    )

    # Calculate Sinal used for trading
    data['MAcd_signal'] = data['MAcd_difference'] - data['signal_trend']

    return data


# function to generate trade signals based on MAcd crossover
def generate_macd_signals(data):
    # create a column 'signal' com all 0
    data["signal"] = 0

    # buy Sinal (1) when the MAcd crosses above the Sinal Line
    # sell Sinal (-1) when the MAcd crosses below the Sinal Line
    # We use `shift(1)` to check the crossover using the previous period's values
    buy_signals = (data['MAcd_signal'] > 0) & (data['MAcd_signal'].shift(1) <= 0)
    sell_signals = (data['MAcd_signal'] < 0) & (data['MAcd_signal'].shift(1) >= 0)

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
    macd_signal_data_path = os.path.join(signal_data_dir, asset + "_macd_signals.csv")

    # check if the file exists before proceeding
    if not os.path.exists(price_data_path):
        print(f"file not found in price_data directory.")
        raise NameError("check problem")

    # Read the csV file
    data = pd.read_csv(price_data_path, parse_dates=["date"])

    # calculate MAcd e Sinal line for the 'C' column
    data = calculate_macd(data)
    plot_table = data.tail(84)

    fig = plot_candlestick_with_ema_macd(plot_table,asset)
    # fig.show()
    fig.update_layout(width=800, height=600)

    fig.write_image(os.path.join(
        os.path.dirname(os.path.abspath(__file__)), "..", "..", "..","data_lake","consumable_objects",  f"{asset}_tech_macd.pdf"
    ), format='pdf')

    # Generate MAcd crossover trade signals
    data = generate_macd_signals(data)

    # shift the signals by one day to act on the Sinal the next day
    data["signal"] = data["signal"].shift(1)

    # ensure the output directory exists
    if not os.path.exists(signal_data_dir):
        os.makedirs(signal_data_dir)

    # save to csV in the specified path
    data.to_csv(macd_signal_data_path, index=False)

    print(f"csV file '{macd_signal_data_path}' has been created com trade signals.")


# %% If you want this script to process a file when run directly, use the following:
if __name__ == "__main__":

    asset = "VBBR3"
    price_data_path = os.path.join(
        os.path.dirname(os.path.abspath(__file__)),
        "..", "..", "..", "data_lake", "data_extracted", "data_base", "equity_b3",
        f"prices_{asset}.csv",
    )

    process_price_data(asset, price_data_path)
