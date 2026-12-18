# %%
import pandas as pd
import numpy as np
import os
import plotly.express as px
from scipy import linalg

def load_correlation_data(asset1, asset2):
    current_dir = os.path.dirname(os.path.abspath(__file__))
    signal_data_dir = os.path.join(current_dir, "..", "output_data", "signal_data")
    correlation_data_path = os.path.join(signal_data_dir, f"{asset1}_{asset2}_ewma_corr.csv")
    
    if not os.path.exists(correlation_data_path):
        print(f"Correlation data file not found: {correlation_data_path}")
        return None
    
    return pd.read_csv(correlation_data_path, parse_dates=["date"])

def calculate_correlation_matrix(di_ibov, di_usdbrl, ibov_usdbrl):
    corr_matrix = np.array([
        [1, di_ibov, di_usdbrl],
        [di_ibov, 1, ibov_usdbrl],
        [di_usdbrl, ibov_usdbrl, 1]
    ])
    return corr_matrix

def calculate_rolling_determinant(df, window_size=30):
    det_values = []
    for i in range(len(df)):
        if i < window_size - 1:
            det_values.append(np.nan)
        else:
            window = df.iloc[i-window_size+1:i+1]
            corr_matrix = calculate_correlation_matrix(
                window['di_ibov'].iloc[-1],
                window['di_usdbrl'].iloc[-1],
                window['ibov_usdbrl'].iloc[-1]
            )
            det = linalg.det(corr_matrix)
            det_values.append(det)
    return det_values

def plot_rolling_determinant(df):
    fig = px.line(df, x='date', y='Rolling_Determinant',
                  title='Rolling Determinant of Correlation Matrix',
                  labels={'Rolling_Determinant': 'Determinant', 'date': 'Date'},
                  template='plotly_white')
    
    fig.update_layout(
        xaxis_title='Date',
        yaxis_title='Determinant',
        hovermode='x unified'
    )
    
    fig.update_traces(
        hovertemplate='<b>Date</b>: %{x}<br><b>Determinant</b>: %{y:.4f}<extra></extra>'
    )
    
    return fig

# %%
if __name__ == "__main__":
    assets = ["di", "ibov", "usdbrl"]
    
    # Load correlation data
    di_ibov = load_correlation_data("di", "ibov")
    di_usdbrl = load_correlation_data("di", "usdbrl")
    ibov_usdbrl = load_correlation_data("ibov", "usdbrl")

    if di_ibov is None or di_usdbrl is None or ibov_usdbrl is None:
        print("Error: One or more correlation data files are missing.")
    else:
        # Merge correlation data
        merged_df = di_ibov.merge(di_usdbrl, on='date', suffixes=('_di_ibov', '_di_usdbrl'))
        merged_df = merged_df.merge(ibov_usdbrl, on='date')
        merged_df = merged_df.rename(columns={
            'Correlation_di_ibov': 'di_ibov',
            'Correlation_di_usdbrl': 'di_usdbrl',
            'Correlation': 'ibov_usdbrl'
        })
        
        # Calculate rolling determinant
        window_size = 30  # You can adjust this value
        merged_df['Rolling_Determinant'] = calculate_rolling_determinant(merged_df, window_size)
        
        # Plot rolling determinant
        fig = plot_rolling_determinant(merged_df)
        fig.show()
        
        # Save results
        output_dir = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "output_data", "signal_data")
        output_path = os.path.join(output_dir, "rolling_determinant.csv")
        merged_df.to_csv(output_path, index=False)
        print(f"Rolling determinant data saved to: {output_path}")