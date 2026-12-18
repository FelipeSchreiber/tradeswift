# %%
import pandas as pd
import os
import plotly.graph_objects as go
from plotly.subplots import make_subplots

# function to plot data points that are out from the lower Bollinger Banda
def plot_bollinger_band(data,asset):
    # Treat the 'date' column as categorical to avoid gaps
    data['date'] = pd.to_datetime(data['date']).dt.strftime('%Y-%m-%d')

    # Create figure com two subplots
    fig = make_subplots(rows=2, cols=1, shared_xaxes=True, 
                        row_heights=[0.7, 0.3], vertical_spacing=0.05, 
                        subplot_titles=('Velas com Bandas de Bollinger', 'BB Signal'))

    # velas e Bandas de Bollinger in the first plot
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

    # Add Bandas de Bollinger
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['Middle Banda'],
            mode='lines',
            name='Middle Banda',
            line=dict(color='blue')
        ),
        row=1, col=1
    )
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['Banda Superior'],
            mode='lines',
            name='Banda Superior',
            line=dict(color='green')
        ),
        row=1, col=1
    )
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['Banda Inferior'],
            mode='lines',
            name='Banda Inferior',
            line=dict(color='red')
        ),
        row=1, col=1
    )

    # Add the shaded, dotted extra Bandas
    for level, color in zip([0.5, 1, 1.5, 2.5], ['gray', 'lightblue', 'lightgreen', 'lightpink']):
        fig.add_trace(
            go.Scatter(
                x=data['date'],
                y=data[f'Banda Superior_{level}'],
                mode='lines',
                name=f'Banda Superior {level}',
                line=dict(color=color, dash='dot')
            ),
            row=1, col=1
        )
        fig.add_trace(
            go.Scatter(
                x=data['date'],
                y=data[f'Banda Inferior_{level}'],
                mode='lines',
                name=f'Banda Inferior {level}',
                line=dict(color=color, dash='dot')
            ),
            row=1, col=1
        )

    # Add second subplot for 'bb_signal'
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=data['bb_signal'] * 100,  # Convert to percentage
            mode='lines',
            name='BB Sinal (%)',
            line=dict(color='purple')
        ),
        row=2, col=1
    )

    # Add solid black lines at 100% e -100%
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=[100] * len(data['date']),
            mode='lines',
            name='100%',
            showlegend=False,
            line=dict(color='black')
        ),
        row=2, col=1
    )
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=[-100] * len(data['date']),
            mode='lines',
            name='-100%',
            showlegend=False,
            line=dict(color='black')
        ),
        row=2, col=1
    )

    # Add dotted black line at 0%
    fig.add_trace(
        go.Scatter(
            x=data['date'],
            y=[0] * len(data['date']),
            mode='lines',
            showlegend=False,
            name='0%',
            line=dict(color='black', dash='dot')
        ),
        row=2, col=1
    )

    # Update layout to remove gaps between missing dates e improve date formatting
    fig.update_layout(
        title=f"Ativo B3: {asset}<br>Bandas de Bollinger com velas e Sinal Gráfico.",
        height=800,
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

    # Update y-axis in the second plot to show percentage without decimal places
    fig.update_yaxes(tickformat='.0f', row=2, col=1)

    return fig


# function to calculate Bandas de Bollinger
def calculate_bollinger_bands(data, window=20, num_of_std=2):
    # window=20
    # num_of_std=2

    data.loc[:, "rolling_mean"] = data["C"].rolling(window=window).mean()
    data.loc[:, "rolling_std"] = data["C"].rolling(window=window).std()
    data.loc[:, "Middle Banda"] = data["rolling_mean"]
    data.loc[:, "Banda Superior"] = data.loc[:, "rolling_mean"] + (data.loc[:, "rolling_std"] * num_of_std)
    data.loc[:, "Banda Inferior"] = data.loc[:, "rolling_mean"] - (data.loc[:, "rolling_std"] * num_of_std)

    data.loc[:, "Banda Superior_0.5"] = data.loc[:, "rolling_mean"] + (data.loc[:, "rolling_std"] * 0.5)
    data.loc[:, "Banda Inferior_0.5"] = data.loc[:, "rolling_mean"] - (data.loc[:, "rolling_std"] * 0.5)
    data.loc[:, "Banda Superior_1"] = data.loc[:, "rolling_mean"] + (data.loc[:, "rolling_std"] * 1)
    data.loc[:, "Banda Inferior_1"] = data.loc[:, "rolling_mean"] - (data.loc[:, "rolling_std"] * 1)
    data.loc[:, "Banda Superior_1.5"] = data.loc[:, "rolling_mean"] + (data.loc[:, "rolling_std"] * 1.5)
    data.loc[:, "Banda Inferior_1.5"] = data.loc[:, "rolling_mean"] - (data.loc[:, "rolling_std"] * 1.5)
    data.loc[:, "Banda Superior_2.5"] = data.loc[:, "rolling_mean"] + (data.loc[:, "rolling_std"] * 2.5)
    data.loc[:, "Banda Inferior_2.5"] = data.loc[:, "rolling_mean"] - (data.loc[:, "rolling_std"] * 2.5)

    data.loc[:, "diff_mid_to_upp"] = data.loc[:, "Banda Superior"] - data.loc[:, "rolling_mean"]
    data.loc[:, "diff_current_price_to_mid"] = data.loc[:, "C"] - data.loc[:, "rolling_mean"]

    data.loc[:, "bb_signal"] = data.loc[:, "diff_current_price_to_mid"]/data.loc[:, "diff_mid_to_upp"]

    return data

# function to generate trade signals based on Bandas de Bollinger
def generate_bollinger_signals(data):
    data["signal"] = 0  # default Sinal to hold

    # buy Sinal where close price crosses above lower bollinger Banda
    data.loc[data["C"] < data["Banda Inferior"], "signal"] = 1
    # sell Sinal where close price crosses below upper bollinger Banda
    data.loc[data["C"] > data["Banda Superior"], "signal"] = -1
    return data


def process_price_data(asset,price_data_path):
    # file_name = file_name_to_process
    # asset = asset

    # define the file paths
    current_dir = os.path.dirname(__file__)

    signal_data_dir = os.path.join(
        current_dir, "..", "..", "..", "data_lake", "consumable_objects"
    )
    bollinger_data_path = os.path.join(signal_data_dir, asset + "_bb_signals.csv")

    # Read the csV file
    data = pd.read_csv(price_data_path, parse_dates=["date"])

    # calculate Bandas de Bollinger for the 'C' column
    data = calculate_bollinger_bands(data)

    plot_table = data.tail(84)
    fig = plot_bollinger_band(plot_table,asset)

    # fig.show()
    fig.update_layout(width=800, height=600)
    fig.write_image(os.path.join(
        os.path.dirname(os.path.abspath(__file__)), "..", "..", "..","data_lake","consumable_objects",  f"{asset}_tech_bolband.pdf"
    ), format='pdf')

    # Generate trade signals
    data = generate_bollinger_signals(data)

    # data['bb_signal'] = -data['bb_signal']

    # shift the signals by one day to act on the Sinal the next day
    data["signal"] = data["signal"].shift(1)

    # ensure the output directory exists
    if not os.path.exists(signal_data_dir):
        os.makedirs(signal_data_dir)

    # save to csV in the specified path
    data.to_csv(bollinger_data_path, index=False)

    print(f"csV file '{bollinger_data_path}' has been created com trade signals.")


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
