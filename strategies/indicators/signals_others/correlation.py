# %%

import plotly.express as px
import pandas as pd
import plotly.graph_objs as go
import plotly.io as pio
import itertools
import os
import numpy as np
from scipy.spatial.distance import mahalanobis
from scipy.stats import chi2


def plotly_plot_series(series, title='Series Plot', x_label='Date', y_label='Value'):
    fig = go.Figure(data=go.Scatter(x=series.index, y=series.values, mode='lines'))
    fig.update_layout(title=title, xaxis_title=x_label, yaxis_title=y_label)
    return fig

def plot_both_maha(mahalanobis_distances_series_sqrt,moving_avg_series,x_label,y_label,title):
    fig = go.Figure()

    # Plot the Mahalanobis distances series
    fig.add_trace(go.Scatter(x=mahalanobis_distances_series_sqrt.index, 
                            y=mahalanobis_distances_series_sqrt.values, 
                            mode='lines', 
                            name='Mahalanobis Distances'))

    # Plot the moving average series in red
    fig.add_trace(go.Scatter(x=moving_avg_series.index, 
                            y=moving_avg_series.values, 
                            mode='lines', 
                            line=dict(color='red'), 
                            name='Moving Average'))

    # Update layout with titles and move the legend to the bottom
    fig.update_layout(title=title, 
                    xaxis_title=x_label, 
                    yaxis_title=y_label,
                    legend=dict(orientation="h", yanchor="bottom", y=-0.2, xanchor="center", x=0.5))

    # Show the figure
    return fig

def calculate_determinants(correlation_series):
    # Initialize a dictionary to store determinants
    determinants = {}  

    # Iterate through the correlation matrices in the dictionary
    for date, matrix in correlation_series.items():
        # Calculate the determinant of the matrix
        determinant = np.linalg.det(matrix)
        # Store the determinant with the corresponding date
        determinants[date] = determinant

    return pd.Series(determinants)

# Check if everything is perfect with dates!
def plot_dates(table):
    # Convert the input table to a DataFrame
    df = pd.DataFrame(table)

    # Create a line plot with markers using Plotly
    fig = px.line(df, x='date', title='Date Plot', markers=True)

    # Show the plot
    fig.show()

def plot_ewma_correlation(df, asset1, asset2, diff=False):
    if diff:
        y_column = 'Correlation_Diff'
        title = f'First Difference of EWMA Correlation between {asset1.upper()} and {asset2.upper()}'
        y_label = 'Change in Correlation'
    else:
        y_column = 'Correlation'
        title = f'EWMA Correlation between {asset1.upper()} and {asset2.upper()}'
        y_label = 'Correlation'

    fig = px.line(df, x='date', y=y_column, 
                  title=title,
                  labels={y_column: y_label, 'date': 'Date'},
                  template='plotly_white')

    fig.update_layout(
        xaxis_title='Date',
        yaxis_title=y_label,
        hovermode='x unified'
    )

    # Add a horizontal line at y=0 for reference
    fig.add_hline(y=0, line_dash="dash", line_color="gray")

    # Add a dashed red line for the mean if diff is False, and include in legend
    if not diff:
        mean_value = df[y_column].mean()
        fig.add_trace(
            go.Scatter(
                x=[df['date'].min(), df['date'].max()],
                y=[mean_value, mean_value],
                mode="lines",
                line=dict(dash="dash", color="red"),
                name="Mean"
            )
        )

    # Improve the hover information
    fig.update_traces(
        hovertemplate=f'<b>Date</b>: %{{x}}<br><b>{y_label}</b>: %{{y:.4f}}<extra></extra>'
    )
    
    return fig

def extract_correlations(correlation_matrices, row_name, col_name):
    # Create an empty Series to store results
    result_series = pd.Series(dtype=float)
    
    # Iterate through the correlation matrices
    for date, matrix in correlation_matrices.items():
        # Check if the specified row and column names exist in the matrix
        if row_name in matrix.index and col_name in matrix.columns:
            # Get the correlation value
            correlation_value = matrix.loc[row_name, col_name]
            # Add to the Series with date as index
            result_series[date] = correlation_value
    
    return result_series


# span 33 is equal to ewma 94.
def calculate_ewma_correlation(data1, data2, span=33):
    # Log returns
    data1["Log_Return"] = np.log(data1["C"] / data1["C"].shift(1))
    data2["Log_Return"] = np.log(data2["C"] / data2["C"].shift(1))

    # Initialize covariance with zeros
    covariance = pd.Series(0, index=data1.index)

    # Calculate EWMA covariance step by step
    for i in range(1, len(data1)):
        covariance.iloc[i] = (1 - 2/(span+1)) * covariance.iloc[i-1] + \
                             (2/(span+1)) * data1["Log_Return"].iloc[i] * data2["Log_Return"].iloc[i]

    # Calculate EWMA variances
    var1 = data1["Log_Return"].ewm(span=span).var()
    var2 = data2["Log_Return"].ewm(span=span).var()

    # Calculate EWMA correlation
    correlation = covariance  / np.sqrt(var1 * var2)
    # Replace NaN values (resulting from initial calculations) with 0
    correlation = correlation.fillna(0)

    return correlation

def process_correlation_data(data1, data2, asset1, asset2):
    """
    Example:
        file_name1 = file_name1
        file_name2 = file_name2
        asset1 = assets[ativo_1]
        asset2 = assets[ativo_2]
    """
    current_dir = os.path.dirname(os.path.abspath(__file__))

    signal_data_dir = os.path.join(current_dir, "..", "output_data", "signal_data")
    correlation_data_path = os.path.join(signal_data_dir, f"{asset1}_{asset2}_ewma_corr.csv")

    # Check if the files exist before proceeding
    if not os.path.exists(price_data_path1) or not os.path.exists(price_data_path2):
        print(f"One or both files not found in price_data directory.")
        return

    # Ensure the dates are aligned
    merged_data = pd.merge(data1, data2, on="date", suffixes=('_1', '_2'))

    # Calculate EWMA correlation
    correlation = calculate_ewma_correlation(
        merged_data[["date", "C_1"]].rename(columns={"C_1": "C"}),
        merged_data[["date", "C_2"]].rename(columns={"C_2": "C"})
    )

    # Ensure the output directory exists
    if not os.path.exists(signal_data_dir):
        os.makedirs(signal_data_dir)

    # Save to CSV in the specified path
    result_df = pd.DataFrame({"date": merged_data["date"], "Correlation": correlation})
    result_df.to_csv(correlation_data_path, index=False)

    print(f"CSV file '{correlation_data_path}' has been created with EWMA correlation.")
    return result_df

def calculate_ewma_varcovar_matrix(data, span=33):
    """
    Calculate the EWMA variance-covariance matrix for the columns of the input DataFrame.

    Parameters:
    data (pd.DataFrame): Input DataFrame with return series as columns.
    span (int): The span for EWMA calculation. Default is 33.

    Returns:
    pd.DataFrame: EWMA Variance-Covariance matrix of the input DataFrame.
    """
    # Initialize a DataFrame to store the EWMA variance-covariance matrix
    varcovar_matrix = pd.DataFrame(index=data.columns, columns=data.columns)

    # Calculate the EWMA covariance between each pair of columns
    for i in range(len(data.columns)):
        for j in range(i, len(data.columns)):
            if i == j:
                # EWMA variance (diagonal elements)
                varcovar_matrix.iloc[i, j] = data.iloc[:, i].ewm(span=span, adjust=False).var().iloc[-1]
            else:
                # EWMA covariance (off-diagonal elements)
                ewma_covariance = data.iloc[:, i].ewm(span=span, adjust=False).cov(data.iloc[:, j])
                varcovar_matrix.iloc[i, j] = ewma_covariance.iloc[-1]
                varcovar_matrix.iloc[j, i] = ewma_covariance.iloc[-1]

    return varcovar_matrix

def ewma_cov_matrix(returns, lambda_=0.94):
    # Ensure we're working with numeric columns only
    numeric_returns = returns.select_dtypes(include=[np.number])
    
    # Initialize the covariance matrix with zeros
    n_assets = numeric_returns.shape[1]
    cov_matrix = np.zeros((n_assets, n_assets))
    
    # Dictionary to store daily covariance matrices
    daily_cov_matrices = {}
    
    # Iterate through each day
    for i in range(len(numeric_returns)):
        # Get the current day's returns
        current_returns = numeric_returns.iloc[i].values
        
        # Handle NaN values by replacing them with zeros
        current_returns = np.nan_to_num(current_returns, nan=0.0)
        
        # Update the covariance matrix using EWMA formula
        cov_matrix = lambda_ * cov_matrix + (1 - lambda_) * np.outer(current_returns, current_returns)
        
        # Get the date from the 'date' column and store the covariance matrix
        date = returns['date'].iloc[i]
        daily_cov_matrices[date] = pd.DataFrame(cov_matrix, index=numeric_returns.columns, columns=numeric_returns.columns)
    
    return daily_cov_matrices

def cov_to_corr(cov_matrix):
    # Convert to numpy array for calculations
    cov_array = cov_matrix.values
    std_devs = np.sqrt(np.diag(cov_array))
    corr_array = cov_array / np.outer(std_devs, std_devs)
    np.fill_diagonal(corr_array, 1)
    # Convert back to DataFrame with original index and columns
    return pd.DataFrame(corr_array, index=cov_matrix.index, columns=cov_matrix.columns)

# %%
if __name__ == "__main__":
    # -------------------------- get merged data -------------------------- 

    current_dir = os.path.dirname(os.path.abspath(__file__))
    market_anomaly_measures_dir = os.path.join(current_dir, "..", "output_data", "market_anomaly_measures")

    image_path = os.path.join(
                        current_dir, "..", "output_data", "graphs","measures"
                    )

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

    # -------------------------- get merged data -------------------------- 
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

            this_image_path_cor = os.path.join(image_path,"correlation",f"{assets[ativo_1]}_{assets[ativo_2]}_cor.png")

            fig.write_image(this_image_path_cor)

            corr_diff = result_df['Correlation'].diff()

            # Calculate first difference and add it to the DataFrame
            result_df['Correlation_Diff'] = result_df['Correlation'].diff()
            # Plot first difference of correlation
            fig_diff = plot_ewma_correlation(result_df, assets[ativo_1], assets[ativo_2], diff=True)

            # fig_diff.show()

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

        pio.show(fig)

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
    determinant_series = determinant_series['determinant']

    fig = plotly_plot_series(determinant_series, 
                    title='Determinants of Correlation Matrices Over Time', 
                    x_label='Date', 
                    y_label='Determinant')

    this_image_path_der = os.path.join(image_path,"determinant",f"determinant.png")
    fig.write_image(this_image_path_der)

    # %% ------------------------ generate mahalanobis distance ----------------------

    # Calculate Mahalanobis distance for each date
    def calculate_mahalanobis(returns_df, correlation_dict):
        """
        returns_df = returns_same_days
        correlation_dict = correlation_matrices
        """
        distances = []
        
        for index, row in returns_df.iterrows():
            # row = next(returns_df.iterrows())[1]
            date = pd.to_datetime(row['date'])
            returns = row[['di.C', 'ibov.C', 'usdbrl.C']].values
            cov_matrix = correlation_dict[date]

            print(cov_matrix)
            print(returns)

            try:
                inv_cov_matrix = np.linalg.inv(cov_matrix.values)
                mean_returns = np.zeros(len(returns))  # Assuming mean is zero for Mahalanobis distance calculation
                
                dist = mahalanobis(returns, mean_returns, inv_cov_matrix)
            except np.linalg.LinAlgError:  # Handle singular matrix
                dist = np.nan
            
            distances.append({'date': row['date'], 'mahalanobis_distance': dist})
        
        return pd.DataFrame(distances)

    mahalanobis_distances = calculate_mahalanobis(returns_same_days, correlation_matrices)
    mahalanobis_distances_series = pd.Series(mahalanobis_distances.set_index('date').iloc[:, 0])
    mahalanobis_distances_series = mahalanobis_distances_series.iloc[4:]
    mahalanobis_distances_series_sqrt = mahalanobis_distances_series.pow(0.5)

    fig = plotly_plot_series(mahalanobis_distances_series_sqrt, 
                    title='Mahalanobis Distance', 
                    x_label='Date', 
                    y_label='Mahalanobis Distance')
    pio.show(fig)

    this_image_path_mah = os.path.join(image_path,"mahalanobis",f"mahalanobis.png")
    fig.write_image(this_image_path_mah)

    moving_avg_series = mahalanobis_distances_series_sqrt.rolling(window=21).mean()

    fig = plotly_plot_series(moving_avg_series, 
                    title='Mahalanobis Distance', 
                    x_label='Date', 
                    y_label='Mahalanobis Distance')
    pio.show(fig)

    fig = plot_both_maha(mahalanobis_distances_series_sqrt,
                    moving_avg_series,
                    title='Mahalanobis Distance Measure', 
                    x_label='', 
                    y_label='Mahalanobis Distance')

    this_image_path_mah = os.path.join(image_path,"mahalanobis",f"mahalanobis.png")
    fig.write_image(this_image_path_mah)

