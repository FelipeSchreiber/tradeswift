# %%

import plotly.express as px
import pandas as pd
import plotly.graph_objs as go
import plotly.io as pio
import itertools
import os
import numpy as np

# %%
if __name__ == "__main__":
    # %% -------------------------- get merged data -------------------------- 

    current_dir = os.path.dirname(os.path.abspath(__file__))
    market_anomaly_measures_dir = os.path.join(current_dir, "..", "output_data", "market_anomaly_measures")

    assets = ["di", "ibov", "usdbrl"]
    data_frames = []  # List to hold each DataFrame

    for asset in assets:
        file_name = f"price_data_{asset}.csv"
        price_data_path = os.path.join(current_dir, "..", "output_data", "price_data", file_name)
        
        # Read the CSV file
        data = pd.read_csv(price_data_path, parse_dates=["date"])
        
        # Create a series with the appropriate name
        series_name = f"data_{asset}"
        globals()[series_name] = data

        # Append the DataFrame to the list
        data_frames.append(data)

    # Step 2: Rename columns in a separate loop, keeping 'date' unchanged
    for i, data in enumerate(data_frames):
        # Create a mapping for renaming, excluding 'date'
        rename_dict = {col: f"{assets[i]}.{col}" for col in data.columns if col != 'date'}
        data_frames[i] = data.rename(columns=rename_dict)

    # Step 3: Merge all DataFrames into a single DataFrame based on the 'date' column
    merged_data = data_frames[0]  # Start with the first DataFrame

    for data in data_frames[1:]:
        merged_data = pd.merge(merged_data, data, on='date', how='outer')

    # Combine with the date column
    date_column = merged_data['date']
    close_price = pd.concat([date_column, merged_data.filter(regex=r'\.C$')], axis=1)

    # Create DataFrame
    prices_df = pd.DataFrame(close_price)

    # Set the 'Date' column as the index
    prices_df.set_index('date', inplace=True)

    # Calculate returns while keeping NaN when price is NaN
    returns_df = prices_df.pct_change()  # Calculate percentage change
    returns_df = returns_df.where(prices_df.notna())  # Keep NaN if the original price was NaN

    # Reset index to keep 'Date' in the output
    returns_df.reset_index(inplace=True)

    # Remove rows with NaN values
    returns_same_days = returns_df.dropna()

    # %% -------------------------- get merged data -------------------------- 
    # Calculate correlation for all pairs of assets
    for ativo_1 in range(len(assets)):
        # ativo_1 = 0
        for ativo_2 in range(ativo_1+1, len(assets)):
            # ativo_2 = 1

            file_name1 = f"price_data_{assets[ativo_1]}.csv"
            file_name2 = f"price_data_{assets[ativo_2]}.csv"

            current_dir = os.path.dirname(os.path.abspath(__file__))
            price_data_path1 = os.path.join(current_dir, "..", "output_data", "price_data", file_name1)
            price_data_path2 = os.path.join(current_dir, "..", "output_data", "price_data", file_name2)
            # Read the CSV files
            data1 = pd.read_csv(price_data_path1, parse_dates=["date"])
            data2 = pd.read_csv(price_data_path2, parse_dates=["date"])

            result_df = process_correlation_data(data1, data2, assets[ativo_1], assets[ativo_2])

            fig = plot_ewma_correlation(result_df,assets[ativo_1],assets[ativo_2])
            fig.show()
            corr_diff = result_df['Correlation'].diff()

            # Calculate first difference and add it to the DataFrame
            result_df['Correlation_Diff'] = result_df['Correlation'].diff()

            # Plot first difference of correlation
            fig_diff = plot_ewma_correlation(result_df, assets[ativo_1], assets[ativo_2], diff=True)
            #fig_diff.show()

    # %% -------------------------- determinant of  -------------------------- 

    # Assuming returns_same_days is your DataFrame with date as index and returns in columns
    dates = returns_same_days.index
    assets = returns_same_days.columns

    # Calculate EWMA covariance matrices
    ewma_matrices = ewma_cov_matrix(returns_same_days)

    # Convert covariance matrices to correlation matrices
    correlation_matrices = {date: cov_to_corr(matrix) for date, matrix in ewma_matrices.items()}

    # Example usage
    row_name = "di.C"
    col_name = "ibov.C"
    correlation_series = extract_correlations(correlation_matrices, row_name, col_name)

    # Step 1: Define a list of assets for correlation analysis
    assets = ["di", "ibov", "usdbrl"]

    # Step 2: Generate all combinations of the asset names ending with .C
    combinations = list(itertools.combinations([asset + '.C' for asset in assets], 2))

    # Step 3: Extract correlation series for each combination and plot
    for row_name, col_name in combinations:
        correlation_series = extract_correlations(correlation_matrices, row_name, col_name)

        plotly_plot_series(correlation_series, 
                        title=f'Correlation Between {row_name} and {col_name}', 
                        x_label='Date', 
                        y_label='Correlation')

        # Create the filename using row_name and col_name
        filename = f'correlation_{row_name}_{col_name}.csv'

        # Prepare the DataFrame
        correlation_df = pd.DataFrame({
            'date': correlation_series.index,
            'correlation': correlation_series.values
        })
        correlation_data_path = os.path.join(market_anomaly_measures_dir, filename)

        # Save to CSV
        correlation_df.to_csv(correlation_data_path, index=False)

    # %% ------------------------ generate determinant ----------------------

    determinant_series = calculate_determinants(correlation_matrices)

    determinant_data_path = os.path.join(market_anomaly_measures_dir, "brasil_determinant.csv")

    determinant_series.index.name = 'date'
    determinant_series = determinant_series.to_frame(name='determinant')
    determinant_series.to_csv(determinant_data_path, header=True)

    plotly_plot_series(determinant_series, 
                    title='Determinants of Correlation Matrices Over Time', 
                    x_label='Date', 
                    y_label='Determinant')
