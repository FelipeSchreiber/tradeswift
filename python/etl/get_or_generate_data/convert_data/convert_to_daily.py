# %% 
import os
import pandas as pd
import plotly.graph_objects as go

# Plot OHLC candlestick using plotly and save the plot
def plot_ohlc_plotly(result_table):
    fig = go.Figure()

    # Add candlestick chart
    fig.add_trace(go.Candlestick(
        x=result_table.index,
        open=result_table['O'],
        high=result_table['H'],
        low=result_table['L'],
        close=result_table['C'],
        increasing_line_color='green',
        decreasing_line_color='red',
        name='OHLC'
    ))

    # Set titles and labels
    fig.update_layout(
        title='OHLC Candlestick Plot',
        xaxis_title='Date',
        yaxis_title='Price',
        xaxis_rangeslider_visible=False
    )

    # Display the plot
    fig.show()

# Function to calculate O, H, L, C values (batido com trading view)
def ohlc_aggregation(group):
    # 'O' - first value of 'PrecoNegocio' ordered by 'HoraFechamento'
    group = group.sort_values("timestamp")
    O = group["O"].iloc[0]

    # 'H' - maximum value of 'PrecoNegocio'
    H = group["H"].max()

    # 'L' - minimum value of 'PrecoNegocio'
    L = group["L"].min()

    # 'C' - last value of 'PrecoNegocio'
    C = group["C"].iloc[-1]

    return pd.Series([O, H, L, C], index=["O", "H", "L", "C"])

# %% 
if __name__ == "__main__":

    # %% define the file paths
    current_dir = os.path.dirname(os.path.abspath(__file__))
    price_data_path = os.path.join(current_dir, "..", "..", "raw_data", "di1_2y_1d.csv")
    signal_data_dir = os.path.join(current_dir, "..", "..", "output_data", "price_data")
    save_output = os.path.join(signal_data_dir, "price_data_di.csv")

    file = pd.read_csv(price_data_path)
    # Ensure 'timestamp' is treated as a datetime object and create a 'date' column
    file["timestamp"] = pd.to_datetime(file["timestamp"])
    file["date"] = file["timestamp"].dt.date

    date_to_evaluate = file[file['date'] == pd.to_datetime("2017-07-03").date()]

    date_to_evaluate[date_to_evaluate['L']<date_to_evaluate['H']]

    ohlc_aggregation(date_to_evaluate)

    hl_invert_file = file.copy()
    hl_invert_file['novo_L'] = hl_invert_file['H']
    hl_invert_file.loc[:, 'novo_H'] = hl_invert_file['L']

    hl_invert_file = hl_invert_file.drop('H', axis=1)
    hl_invert_file = hl_invert_file.drop('L', axis=1)

    hl_invert_file.loc[:, 'L'] = hl_invert_file['novo_L'].copy()
    hl_invert_file.loc[:, 'H'] = hl_invert_file['novo_H'].copy()

    hl_invert_file = hl_invert_file.drop('novo_H', axis=1)
    hl_invert_file = hl_invert_file.drop('novo_L', axis=1)

    # Group by 'date' and apply the aggregation function
    result_table = hl_invert_file.groupby("date", group_keys=False).apply(ohlc_aggregation)

    # date_to_evaluate_2 = result_table[result_table.index == pd.to_datetime("2017-07-03").date()]

    assert (result_table["L"] <= result_table["C"]).all(), "There is close higher than low."

    # result_table[~(result_table["L"] <= result_table["C"])]

    # plot_ohlc_plotly(result_table)
    # plot_ohlc_plotly(date_to_evaluate_2)

    save_output = os.path.join(signal_data_dir, "price_data_di.csv")

    result_table.to_csv(save_output)
