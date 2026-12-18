# %% ------------------------------
import os
import pandas as pd
import plotly.express as px

def read_and_process_files():
    current_dir = os.path.dirname(os.path.abspath(__file__))
    assets = ["di", "ibov", "usdbrl"]
    output_data = os.path.join(current_dir, "..", "output_data", "market_anomaly_measures")
    
    # Reading files
    dfs = {}
    for asset in assets:
        # asset = assets[0]
        print(asset)
        file_path = os.path.join(output_data, f"market_forecast_{asset}.csv")
        df = pd.read_csv(file_path, parse_dates=["date"], index_col="date")
        # df = df['predicted'].replace(0, -1)
        dfs[asset] = df

    # Merging dataframes on 'date'
    merged_df = pd.concat(dfs.values(), keys=assets, axis=1)
    merged_df.columns = merged_df.columns.to_flat_index()

    # Processing merged dataframe
    count_df = merged_df.notna().sum(axis=1)
    sum_df = merged_df.select_dtypes(include=[float, int]).sum(axis=1, skipna=True)
    
    result_df = pd.DataFrame({'date': merged_df.index, 'count': count_df, 'sum': sum_df})
    
    return result_df

def plot_sum_over_time(df):
    fig = px.line(df, x='date', y='sum', title='Sum over Time')
    fig.show()

# %% ------------------------------
if __name__ == "__main__":

    # Example usage
    processed_df = read_and_process_files()
    filter_all_kit_brasil = processed_df[processed_df['count']==3]

    filter_all_kit_brasil = filter_all_kit_brasil.copy()
    filter_all_kit_brasil['signal'] = -1
    filter_all_kit_brasil.loc[filter_all_kit_brasil['sum'] == 3, 'signal'] = 1

    plot_sum_over_time(processed_df)

    current_dir = os.path.dirname(os.path.abspath(__file__))
    output_data = os.path.join(current_dir, "..", "output_data", "market_anomaly_measures",'filter_all_kit_brasil.csv')
    filter_all_kit_brasil.to_csv(output_data, index=False)

# %%
