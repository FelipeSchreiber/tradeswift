# %%
import pandas as pd
import numpy as np
import os
import plotly.graph_objects as go
from plotly.subplots import make_subplots

def plot_parabolic_sar(data,asset):
    # Treat the 'date' column as categorical to avoid gaps
    data['date'] = pd.to_datetime(data['date']).dt.strftime('%Y-%m-%d')

    # Create figure com two subplots
    fig = make_subplots(rows=2, cols=1, shared_xaxes=True, 
                        row_heights=[0.7, 0.3], vertical_spacing=0.05, 
                        subplot_titles=('Velas com Parabolic Stops e Reversals', 'Parabolic SAR Signal'))

    # velas chart
    fig.add_trace(
        go.Candlestick(
            x=data['date'],
            open=data['O'],
            high=data['H'],
            low=data['L'],
            close=data['C'],
            name='Candlestick'
        ), row=1, col=1
    )

    # Add Parabolic SAR points for Uptrend (green)
    fig.add_trace(
        go.Scatter(
            x=data['date'][data['Trend'] == 1],
            y=data['PSAR'][data['Trend'] == 1],
            mode='markers',
            name='Uptrend SAR',
            marker=dict(
                size=5,
                color='green'
            )
        ), row=1, col=1
    )

    # Add Parabolic SAR points for Downtrend (red)
    fig.add_trace(
        go.Scatter(
            x=data['date'][data['Trend'] == -1],
            y=data['PSAR'][data['Trend'] == -1],
            mode='markers',
            name='Downtrend SAR',
            marker=dict(
                size=5,
                color='red'
            )
        ), row=1, col=1
    )

    # Add Sinal line to the second subplot
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['psar_signal'],  # Assuming the 'signal' column exists in the data
            mode='lines',
            name='Signal',
            line=dict(
                color='blue',
                width=2
            )
        ), row=2, col=1
    )

    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['psar_signal']*0,
            mode='lines',
            showlegend=False,
            name='Signal',
            line=dict(
                color='gray', dash='dash',
                width=1
            )
        ), row=2, col=1
    )

    # Update layout to remove gaps between missing dates e improve date formatting
    fig.update_layout(
        title=f"Ativo B3: {asset}<br>Parabolic SAR com velas e Sinal Gráfico.",
        height=600,
        showlegend=True,
        xaxis_rangeslider_visible=False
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

# function to calculate parabolic sAR
def calculate_parabolic_sar(data, step=0.02, max_step=0.2):
    # data = data
    # step=0.02
    # max_step=0.2

    high = data['H'].values
    low = data['L'].values
    close = data['C'].values

    length = len(data)
    psar = np.zeros(length)
    trend = np.zeros(length)
    af = step
    ep = 0.0

    # Initialize
    if close[1] > close[0]:
        trend[0] = 1  # Uptrend
        psar[0] = low[0]
        ep = high[0]
    else:
        trend[0] = -1  # Downtrend
        psar[0] = high[0]
        ep = low[0]

    af = step

    for i in range(1, length):
        # i=1

        prior_psar = psar[i - 1]
        prior_af = af
        prior_ep = ep
        prior_trend = trend[i - 1]

        # Calculate PSAR using the same formula
        psar[i] = prior_psar + prior_af * (prior_ep - prior_psar)

        if prior_trend == 1:
            # In uptrend, adjust PSAR
            psar[i] = min(psar[i], low[i - 1], low[i - 2] if i > 1 else low[i - 1])

            if low[i] < psar[i]:
                # Trend reversal to downtrend
                trend[i] = -1
                psar[i] = prior_ep
                af = step
                ep = low[i]
            else:
                trend[i] = prior_trend
                if high[i] > prior_ep:
                    ep = high[i]
                    af = min(prior_af + step, max_step)
                else:
                    ep = prior_ep
                    af = prior_af
        else:
            # In downtrend, adjust PSAR
            psar[i] = max(psar[i], high[i - 1], high[i - 2] if i > 1 else high[i - 1])

            if high[i] > psar[i]:
                # Trend reversal to uptrend
                trend[i] = 1
                psar[i] = prior_ep
                af = step
                ep = high[i]
            else:
                trend[i] = prior_trend
                if low[i] < prior_ep:
                    ep = low[i]
                    af = min(prior_af + step, max_step)
                else:
                    ep = prior_ep
                    af = prior_af

    data['PSAR'] = psar
    data['Trend'] = trend

    data['psar_signal'] = data.apply(lambda row: row['H']/row['PSAR']-1 if row['Trend'] == 1 else row['L']/row['PSAR']-1, axis=1)

    return data

# function to generate trade signals based on parabolic sAR
def generate_psar_signals(data):
    # create a column 'signal' com all 0
    data["signal"] = 0

    # buy Sinal (1) when price is above the sAR
    # sell Sinal (-1) when price is below the sAR
    buy_signals = data["C"] > data['PSAR']
    sell_signals = data["C"] < data['PSAR']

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
    psar_signal_data_path = os.path.join(signal_data_dir, asset + "_psar_signals.csv")

    # check if the file exists before proceeding
    if not os.path.exists(price_data_path):
        print(f"file not found in price_data directory.")
        raise ValueError

    # Read the csV file
    data = pd.read_csv(price_data_path, parse_dates=["date"])

    # calculate parabolic sAR for the 'C' column
    data = calculate_parabolic_sar(data)

    # Generate parabolic sAR trade signals
    data = generate_psar_signals(data)

    plot_table = data.tail(84)
    fig = plot_parabolic_sar(plot_table,asset)

    fig.update_layout(width=800, height=600)
    fig.write_image(os.path.join(
        os.path.dirname(os.path.abspath(__file__)), "..", "..", "..","data_lake","consumable_objects",  f"{asset}_tech_parabolic_sar.pdf"
    ), format='pdf')

    # shift the signals by one day to act on the Sinal the next day
    data["signal"] = data["signal"].shift(1)

    # ensure the output directory exists
    if not os.path.exists(signal_data_dir):
        os.makedirs(signal_data_dir)

    # save to csV in the specified path
    data.to_csv(psar_signal_data_path, index=False)

    print(f"csV file '{psar_signal_data_path}' has been created com trade signals.")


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
