# %%
import os
import pandas as pd
import plotly.graph_objects as go
from sklearn.metrics import roc_curve, auc

#######################################################
# 
# This code transform the forecast model of side output, into right or wrong vector.
# right is 1, wrong is 0.
# 
#######################################################

# Initialize a list to collect the results
all_anomalies = []

current_dir = os.path.dirname(os.path.abspath(__file__))
output_data = os.path.join(current_dir, "..", "output_data", "market_anomaly_measures")
assets = ["di", "ibov", "usdbrl"]

#%%
for asset in assets:
    # asset = assets[0]
    y_data_path = os.path.join(
        current_dir, "..", "output_data", "price_data", f"returns_data_{asset}.csv"
    )

    data = pd.read_csv(y_data_path)

    # Perform the comparison
    data['return_positive'] = (data['return'] > 0).astype(int)
    data['date'] = pd.to_datetime(data['date'])
    data_asset_bool = data[['date','return_positive']]
    data_asset_ret = data[['date','return']]

    file_path = os.path.join(output_data, f"market_forecast_{asset}.csv")
    df_model = pd.read_csv(file_path, parse_dates=["date"], index_col="date")

    merged_df_bool = df_model.merge(data_asset_bool, on='date')
    merged_df_ret = df_model.merge(data_asset_ret, on='date')

    merged_df_bool['anomaly_'+asset] = ((merged_df_bool['predicted'] == merged_df_bool['return_positive'])).astype(int)

    merged_df_bool[["date",'anomaly_'+asset]].to_csv(os.path.join(
        current_dir, "..", "output_data", "price_data", "anomaly_"+asset+".csv"))

    # Save the current result to a list
    all_anomalies.append(merged_df_bool[["date",'anomaly_'+asset]])

    merged_df_bool[["date",'anomaly_'+asset]].to_csv(os.path.join(
        current_dir, "..", "output_data", "price_data", "anomaly_"+asset+".csv"))

    # %% ------------- PLOT AUC -------------------
    fpr, tpr, _ = roc_curve(merged_df_ret['return'] > 0, merged_df_ret['predicted'])
    roc_auc = auc(fpr, tpr)

    fig = go.Figure()
    fig.add_trace(go.Scatter(x=fpr, y=tpr, mode='lines', name=f'ROC curve (area = {roc_auc:0.2f})', line=dict(color='darkorange', width=2)))
    fig.add_trace(go.Scatter(x=[0, 1], y=[0, 1], mode='lines', name='Random', line=dict(color='navy', width=2, dash='dash')))
    fig.update_layout(xaxis_title='False Positive Rate', yaxis_title='True Positive Rate', title='Receiver Operating Characteristic - '+asset, legend=dict(x=0.8, y=0.2))
    fig.show()

# Combine all results into a single DataFrame by merging on 'date'
combined_anomalies = all_anomalies[0]
for df in all_anomalies[1:]:
    combined_anomalies = combined_anomalies.merge(df, on='date', how='outer')

combined_anomalies = combined_anomalies.dropna()

combined_anomalies.loc[:, 'total_anomalies'] = combined_anomalies[['anomaly_di', 'anomaly_ibov', 'anomaly_usdbrl']].sum(axis=1)

# Optionally, save the combined DataFrame to a CSV
combined_anomalies.to_csv(os.path.join(current_dir, "..", "output_data", "price_data", "combined_anomalies.csv"), index=False)