# %%
import pandas as pd
import os
import numpy as np

# Importing Plotly for plotting
import plotly.graph_objs as go
import matplotlib.pyplot as plt

from pathlib import Path

# TODO - aqui falta fazer uma seleção maior dos índices de hedge fund
# TODO - é necessário colocar

# Function to calculate NAV returns for each CNPJ_FUNDO
def calculate_nav_returns(df):
    df["NAV_Returns"] = df.groupby("CNPJ_FUNDO")["VL_QUOTA"].pct_change().fillna(0)
    return df

# Modified function to handle potential reindexing issues
def calculate_ewma_volatility(df, lambda_value=0.94):
    # Ensuring CNPJ_FUNDO is sorted for groupby operations
    df = df.sort_values(by=["CNPJ_FUNDO", "DT_COMPTC"])

    # Calculating daily returns
    df["Daily_Returns"] = df.groupby("CNPJ_FUNDO")["VL_QUOTA"].pct_change()

    # Calculating squared returns
    df["Squared_Returns"] = df["Daily_Returns"] ** 2

    # Calculating EWMA Volatility
    ewma_volatility = df.groupby("CNPJ_FUNDO")["Squared_Returns"].transform(
        lambda x: x.ewm(alpha=1 - lambda_value).mean().pow(0.5)
    )
    df["EWMA_Volatility"] = ewma_volatility

    return df


def plot_cnpj_fundo_days(dataframe):
    """
    Plots the amount of unique days per CNPJ_FUNDO in the dataframe.

    Parameters:
    dataframe (pd.DataFrame): DataFrame containing columns 'CNPJ_FUNDO' and 'DT_COMPTC'.
    """
    # Count unique days for each CNPJ_FUNDO
    unique_days_count = dataframe.groupby("CNPJ_FUNDO")["DT_COMPTC"].nunique()

    # Plotting
    unique_days_count.plot(kind="bar", figsize=(10, 6), color="skyblue")
    plt.xlabel("CNPJ_FUNDO")
    plt.ylabel("Number of Unique Days")
    plt.title("Amount of Unique Days per CNPJ_FUNDO")
    plt.xticks(rotation=45)
    plt.show()

# Modified function to avoid SettingWithCopyWarning
def create_risk_parity_index(df):

    # Create a copy to avoid modifying the original DataFrame
    df_copy = df.copy()

    # Drop rows with NaN in EWMA_Volatility or Daily_Returns
    df_copy = df_copy.dropna(subset=["EWMA_Volatility", "Daily_Returns"])

    # Calculate inverse volatility for each CNPJ_FUNDO
    df_copy["Inverse_Volatility"] = 1 / df_copy["EWMA_Volatility"]

    # Calculate sum of inverse volatility for each date
    sum_inverse_volatility = df_copy.groupby("DT_COMPTC")[
        "Inverse_Volatility"
    ].transform("sum")

    # Calculate the weight of each CNPJ_FUNDO based on inverse volatility
    df_copy["Weight"] = df_copy["Inverse_Volatility"] / sum_inverse_volatility

    # Calculate weighted returns
    df_copy["Weighted_Returns"] = df_copy["Daily_Returns"] * df_copy["Weight"]

    # Sum weighted returns for each date to get the risk parity index returns
    risk_parity_index_returns = df_copy.groupby("DT_COMPTC")["Weighted_Returns"].sum()

    return risk_parity_index_returns

# Function to create a risk parity index considering correlations
def create_risk_parity_index_with_correlation(df):
    # Create a copy to avoid modifying the original DataFrame
    df_copy = df.copy()

    # Drop rows with NaN in EWMA_Volatility or Daily_Returns
    df_copy = df_copy.dropna(subset=["EWMA_Volatility", "Daily_Returns"])

    # Pivot DataFrame to have dates as index and CNPJ_FUNDO as columns with Daily_Returns as values
    pivot_returns = df_copy.pivot(
        index="DT_COMPTC", columns="CNPJ_FUNDO", values="Daily_Returns"
    )

    # Calculate the correlation matrix
    correlation_matrix = pivot_returns.corr()

    # Calculate the inverse volatility for each CNPJ_FUNDO
    inverse_volatility = 1 / df_copy.groupby("CNPJ_FUNDO")["EWMA_Volatility"].mean()

    # Adjusting inverse volatility by the correlation matrix
    # Take the square root of the diagonal of the correlation matrix (standard deviation)
    correlation_adjustment = np.sqrt(np.diag(correlation_matrix))

    # Adjust inverse volatility
    adjusted_inverse_volatility = inverse_volatility / correlation_adjustment

    # Calculate the sum of adjusted inverse volatility
    sum_adjusted_inverse_volatility = np.sum(adjusted_inverse_volatility)

    # Calculate weights for each CNPJ_FUNDO
    weights = adjusted_inverse_volatility / sum_adjusted_inverse_volatility

    # Apply weights to the returns
    weighted_returns = pivot_returns.multiply(weights, axis=1)

    # Sum weighted returns for each date to get the risk parity index returns
    risk_parity_index_returns = weighted_returns.sum(axis=1)

    return risk_parity_index_returns


def generate_equity_curve_with_column(risk_parity_returns, initial_value=100):
    """
    Function to generate the equity curve from risk parity returns and add it to the same DataFrame.

    Parameters:
    risk_parity_returns (pd.Series): Series of risk parity returns.
    initial_value (float): Starting value of the equity.

    Returns:
    pd.DataFrame: DataFrame containing the original returns and the equity curve.
    """
    # Validate input
    if not isinstance(risk_parity_returns, pd.Series):
        raise TypeError("The input should be a pandas Series.")

    # Calculate cumulative returns
    cumulative_returns = (1 + risk_parity_returns).cumprod()

    # Generate equity curve starting from the initial value
    equity_curve = initial_value * cumulative_returns

    # Add equity curve to the DataFrame
    df = risk_parity_returns.to_frame(name="Returns")
    df["EquityCurve"] = equity_curve

    return df



def save_indicator_data(data):
    # define the output path
    current_dir = os.path.dirname(os.path.abspath(__file__))
    indicator_data_path = os.path.join(
        current_dir, "..", "..", "output_data", "signal_data", "hedge_fund_index.csv"
    )
    
    # Create directory if it doesn't exist
    os.makedirs(os.path.dirname(indicator_data_path), exist_ok=True)
    
    data.reset_index(inplace=True)
    data.rename(columns={"DT_COMPTC": "date"}, inplace=True)

    # save to csV
    data[["date", "Returns", "EquityCurve"]].to_csv(indicator_data_path, index=False)
    print(
        f"csV file '{indicator_data_path}' has been created with the calculated indicator."
    )

# Function to create a Plotly graph of the equity curve
def plot_equity_curve(equity_curve):
    # Creating the plot
    fig = go.Figure()

    # Adding Equity Curve to the plot
    fig.add_trace(
        go.Scatter(
            x=equity_curve.date,
            y=equity_curve.EquityCurve,
            mode="lines",
            name="Equity Curve",
        )
    )

    # Setting plot layout
    fig.update_layout(
        title="Equity Curve",
        xaxis_title="Date",
        yaxis_title="Equity Value",
        template="plotly_dark",  # Change to 'plotly' or 'plotly_white' if a light theme is preferred
    )

    # Display the plot
    fig.show()

def load_all_quant_funds_aum_data():
    """
    Loads AUM data for ALL quantitative hedge funds (not just DI benchmark funds).
    This data should come from a separate process that captures all quant funds.
    """
    current_dir = os.path.dirname(os.path.abspath(__file__))
    
    # Try to load from a comprehensive AUM data file
    comprehensive_aum_path = os.path.join(
        current_dir, "..", "..", "raw_data", "fundos", "all_quant_funds_aum.csv"
    )
    
    if os.path.exists(comprehensive_aum_path):
        print(f"Loading comprehensive AUM data from: {comprehensive_aum_path}")
        return pd.read_csv(comprehensive_aum_path)
    
    # If comprehensive file doesn't exist, try to create it from the main data
    print("Comprehensive AUM file not found. Creating it from main data...")
    
    # Load the funds classification data
    input_data = pd.read_csv(Path(__file__).resolve().parent.parent.parent / 'raw_data/fundos/funds_csv.csv')
    
    # Get ALL quantitative funds (not just DI)
    quant_funds = input_data[input_data['flag_fundo_quant_42000']==True]
    quant_funds_master = quant_funds[quant_funds['fk_master_referencia_42000_42000'].isna()]
    filtered_quant_funds = quant_funds_master[~((quant_funds_master['flagship_42000'] == False) & (quant_funds_master['fk_economic_group_43002_42000'].notna()))]
    
    # Extract CNPJ numbers for ALL quant funds
    cnpjs_data = filtered_quant_funds[['cnpj_fundo_42000','liquidacao_fundo_42000']]
    filter_liquidation = cnpjs_data[cnpjs_data['liquidacao_fundo_42000'].notna()]
    cnpjs_list = cnpjs_data['cnpj_fundo_42000'].tolist()
    
    print(f"Processing AUM data for {len(cnpjs_list)} quantitative funds")
    
    # Load CVM data
    script_dir = os.path.dirname(os.path.abspath(__file__))
    file_path = os.path.join(
        script_dir, "cvm_funds_data", "extracted_files", "combined_data.csv"
    )
    
    # Read and filter data
    chunk_size = 50000
    filtered_rows = []
    
    for chunk in pd.read_csv(file_path, chunksize=chunk_size):
        filtered_chunk = chunk[chunk["CNPJ_FUNDO"].isin(cnpjs_list)]
        filtered_rows.append(filtered_chunk)
    
    all_quant_df = pd.concat(filtered_rows)
    
    # Apply liquidation date filtering
    funds_that_ended = pd.DataFrame()
    for _, row in filter_liquidation.iterrows():
        cnpj = row['cnpj_fundo_42000']
        liquidation_date = pd.to_datetime(row['liquidacao_fundo_42000'])
        
        filtered_subset = all_quant_df[
            (all_quant_df['CNPJ_FUNDO'] == cnpj) & 
            (pd.to_datetime(all_quant_df['DT_COMPTC']) <= liquidation_date)
        ]
        
        funds_that_ended = pd.concat([funds_that_ended, filtered_subset], ignore_index=True)
    
    filtered_df_removed = all_quant_df[~all_quant_df["CNPJ_FUNDO"].isin(filter_liquidation['cnpj_fundo_42000'])]
    final_aum_df = pd.concat([funds_that_ended, filtered_df_removed], ignore_index=True)
    
    # Save the comprehensive AUM data
    final_aum_df.to_csv(comprehensive_aum_path, index=False)
    print(f"Comprehensive AUM data saved to: {comprehensive_aum_path}")
    
    return final_aum_df

def plot_aum_volume(df=None):
    """
    Plots the AUM (Assets Under Management) volume over time for ALL quantitative hedge funds.
    
    Parameters:
    df (pd.DataFrame): Optional DataFrame. If None, loads comprehensive AUM data.
    """
    if df is None:
        # Load comprehensive AUM data for all quant funds
        df = load_all_quant_funds_aum_data()
    
    # Convert date column to datetime
    df['DT_COMPTC'] = pd.to_datetime(df['DT_COMPTC'])
    
    # Sum AUM by date across all funds
    aum_by_date = df.groupby('DT_COMPTC')['VL_PATRIM_LIQ'].sum().reset_index()
    aum_by_date.columns = ['DT_COMPTC', 'Total_AUM']
    
    # Create the plot
    fig = go.Figure()
    
    # Add total AUM trace
    fig.add_trace(
        go.Scatter(
            x=aum_by_date['DT_COMPTC'],
            y=aum_by_date['Total_AUM'],
            mode="lines",
            name="Total AUM (All Quant Funds)",
            line=dict(color='blue', width=2)
        )
    )
    
    # Update layout
    fig.update_layout(
        title="Quantitative Hedge Funds - Total AUM Over Time (All Funds)",
        xaxis_title="Date",
        yaxis_title="Total AUM (R$)",
        template="plotly_dark",
        height=600,
        hovermode='x unified'
    )
    
    # Save AUM data to CSV
    current_dir = os.path.dirname(os.path.abspath(__file__))
    aum_data_path = os.path.join(
        current_dir, "..", "..", "output_data", "signal_data", "quant_hedge_funds_aum.csv"
    )
    
    # Create directory if it doesn't exist
    os.makedirs(os.path.dirname(aum_data_path), exist_ok=True)
    
    aum_by_date.to_csv(aum_data_path, index=False)
    print(f"AUM data saved to: {aum_data_path}")
    
    # Print summary statistics
    print(f"\nAUM Summary Statistics (All Quantitative Funds):")
    print(f"Total AUM Range: R$ {aum_by_date['Total_AUM'].min():,.0f} - R$ {aum_by_date['Total_AUM'].max():,.0f}")
    
    fig.show()
    
    return aum_by_date

def create_aum_summary_table(df):
    """
    Creates a summary table of AUM data by fund.
    
    Parameters:
    df (pd.DataFrame): DataFrame containing 'DT_COMPTC', 'CNPJ_FUNDO', and 'VL_PATRIM_LIQ' columns.
    
    Returns:
    pd.DataFrame: Summary table with fund statistics
    """
    # Convert date column to datetime
    df['DT_COMPTC'] = pd.to_datetime(df['DT_COMPTC'])
    
    # Calculate statistics by fund
    fund_stats = df.groupby('CNPJ_FUNDO').agg({
        'VL_PATRIM_LIQ': ['mean', 'max', 'min', 'std', 'count'],
        'DT_COMPTC': ['min', 'max']
    }).reset_index()
    
    # Flatten column names
    fund_stats.columns = ['CNPJ_FUNDO', 'Avg_AUM', 'Max_AUM', 'Min_AUM', 'Std_AUM', 'Days_Count', 'Start_Date', 'End_Date']
    
    # Calculate total days in the dataset
    total_days = (df['DT_COMPTC'].max() - df['DT_COMPTC'].min()).days
    
    # Calculate coverage percentage
    fund_stats['Coverage_Pct'] = (fund_stats['Days_Count'] / total_days * 100).round(2)
    
    # Sort by average AUM (descending)
    fund_stats = fund_stats.sort_values('Avg_AUM', ascending=False)
    
    # Format currency columns
    fund_stats['Avg_AUM_Formatted'] = fund_stats['Avg_AUM'].apply(lambda x: f"R$ {x:,.0f}")
    fund_stats['Max_AUM_Formatted'] = fund_stats['Max_AUM'].apply(lambda x: f"R$ {x:,.0f}")
    fund_stats['Min_AUM_Formatted'] = fund_stats['Min_AUM'].apply(lambda x: f"R$ {x:,.0f}")
    
    # Display top 10 funds
    print("\n" + "="*80)
    print("TOP 10 QUANTITATIVE HEDGE FUNDS BY AVERAGE AUM")
    print("="*80)
    
    top_10 = fund_stats.head(10)
    for idx, row in top_10.iterrows():
        print(f"{row['CNPJ_FUNDO']}: {row['Avg_AUM_Formatted']} (Coverage: {row['Coverage_Pct']}%)")
    
    # Save detailed fund statistics
    current_dir = os.path.dirname(os.path.abspath(__file__))
    fund_stats_path = os.path.join(
        current_dir, "..", "..", "output_data", "signal_data", "quant_hedge_funds_aum_by_fund.csv"
    )
    
    # Create directory if it doesn't exist
    os.makedirs(os.path.dirname(fund_stats_path), exist_ok=True)
    
    fund_stats.to_csv(fund_stats_path, index=False)
    print(f"\nDetailed fund statistics saved to: {fund_stats_path}")
    
    return fund_stats

def create_quant_hedge_fund_index():
    """
    Creates the quantitative hedge fund index and saves the data.
    Returns the processed data for further use.
    """
    print("Creating quantitative hedge fund index...")
    
    input_data = pd.read_csv(Path(__file__).resolve().parent.parent.parent / 'raw_data/fundos/funds_csv.csv')

    quant_funds = input_data[input_data['flag_fundo_quant_42000']==True]
    quant_funds_di = quant_funds[quant_funds['fk_benchmark_43100_42000']==2]

    quant_funds_di_master = quant_funds_di[quant_funds_di['fk_master_referencia_42000_42000'].isna()]
    # Remove funds of economic groups that are not flagship
    filtered_quant_funds = quant_funds_di_master[~((quant_funds_di_master['flagship_42000'] == False) & (quant_funds_di_master['fk_economic_group_43002_42000'].notna()))]

    # Extracting CNPJ numbers from the input data
    cnpjs_e_data = filtered_quant_funds[['cnpj_fundo_42000','liquidacao_fundo_42000']]
    filter = cnpjs_e_data[cnpjs_e_data['liquidacao_fundo_42000'].notna()]
    cnpjs = cnpjs_e_data['cnpj_fundo_42000'].tolist()

    # Reading the CSV file in chunks and filtering
    chunk_size = 50000  # Adjust based on your system's memory capacity
    filtered_rows = []

    # Getting the current script directory
    script_dir = os.path.dirname(os.path.abspath(__file__))

    # Create a directory for extracted files if it doesn't exist
    extract_dir = os.path.join(script_dir, "extracted_files")
    if not os.path.exists(extract_dir):
        os.makedirs(extract_dir)

    # File path for the CSV data
    file_path = os.path.join(
        script_dir, "cvm_funds_data", "extracted_files", "combined_data.csv"
    )

    # Reading data in chunks and filtering based on CNPJ
    for chunk in pd.read_csv(file_path, chunksize=chunk_size):
        filtered_chunk = chunk[chunk["CNPJ_FUNDO"].isin(cnpjs)]
        filtered_rows.append(filtered_chunk)

    # Concatenating the filtered chunks into a DataFrame
    filtered_df = pd.concat(filtered_rows)

    # Create a copy for AUM analysis (keeping VL_PATRIM_LIQ)
    aum_df = filtered_df.copy()

    # Removing specified columns from the DataFrame for returns analysis
    filtered_df.drop(
        ["CAPTC_DIA", "RESG_DIA", "NR_COTST", "TP_FUNDO", "VL_PATRIM_LIQ"],
        axis=1,
        inplace=True,
    )

    funds_that_ended = pd.DataFrame()
    for _, row in filter.iterrows():
        cnpj = row['cnpj_fundo_42000']
        liquidation_date = pd.to_datetime(row['liquidacao_fundo_42000'])
        
        filtered_subset = filtered_df[
            (filtered_df['CNPJ_FUNDO'] == cnpj) & 
            (pd.to_datetime(filtered_df['DT_COMPTC']) <= liquidation_date)
        ]
        
        funds_that_ended = pd.concat([funds_that_ended, filtered_subset], ignore_index=True)

    filtered_df_removed = filtered_df[~filtered_df["CNPJ_FUNDO"].isin(filter['cnpj_fundo_42000'])]
    filtered_df_added = pd.concat([funds_that_ended, filtered_df_removed], ignore_index=True)

    # Apply the same liquidation date filtering to AUM data
    aum_funds_that_ended = pd.DataFrame()
    for _, row in filter.iterrows():
        cnpj = row['cnpj_fundo_42000']
        liquidation_date = pd.to_datetime(row['liquidacao_fundo_42000'])
        
        aum_filtered_subset = aum_df[
            (aum_df['CNPJ_FUNDO'] == cnpj) & 
            (pd.to_datetime(aum_df['DT_COMPTC']) <= liquidation_date)
        ]
        
        aum_funds_that_ended = pd.concat([aum_funds_that_ended, aum_filtered_subset], ignore_index=True)

    aum_filtered_df_removed = aum_df[~aum_df["CNPJ_FUNDO"].isin(filter['cnpj_fundo_42000'])]
    aum_filtered_df_added = pd.concat([aum_funds_that_ended, aum_filtered_df_removed], ignore_index=True)

    # Applying the functions to the dataframe
    final_df = calculate_nav_returns(filtered_df_added)
    final_df = calculate_ewma_volatility(final_df)

    # Save quant hedge fund data
    df_to_save = final_df.drop(['Daily_Returns', 'Squared_Returns'], axis=1)
    df_to_save.to_csv(Path(__file__).resolve().parent.parent.parent / 'raw_data/fundos/quant_funds_returns.csv', index=False)

    # Apply function to the DataFrame
    risk_parity_index = create_risk_parity_index(final_df)

    # Generate equity curve from the given risk parity index returns
    equity_curve = generate_equity_curve_with_column(risk_parity_index)

    save_indicator_data(equity_curve)
    
    print("Quantitative hedge fund index created successfully!")
    
    return final_df, aum_filtered_df_added, equity_curve

def create_plots_and_analysis(final_df, aum_filtered_df_added, equity_curve):
    """
    Creates all plots and analysis for the quantitative hedge fund data.
    """
    print("Creating plots and analysis...")
    
    # Plot fund days distribution
    # plot_cnpj_fundo_days(final_df)

    # Generate and plot the equity curve
    # plot_equity_curve(equity_curve)

    # Plot AUM volume for ALL quantitative hedge funds (not just DI funds)
    aum_data = plot_aum_volume()  # This will load comprehensive AUM data
    
    # Note: We skip the fund summary table since it requires raw data structure
    # and we're now using comprehensive AUM data
    fund_stats = None
    
    print("All plots and analysis completed!")
    
    return aum_data, fund_stats

def check_if_index_created_today():
    """
    Checks if the hedge fund index was created today.
    Returns True if the file exists and was modified today, False otherwise.
    """
    current_dir = os.path.dirname(os.path.abspath(__file__))
    hedge_fund_index_path = os.path.join(
        current_dir, "..", "..", "output_data", "signal_data", "hedge_fund_index.csv"
    )
    
    if not os.path.exists(hedge_fund_index_path):
        return False
    
    # Get file modification time
    file_mtime = os.path.getmtime(hedge_fund_index_path)
    file_date = pd.to_datetime(file_mtime, unit='s').date()
    today = pd.Timestamp.now().date()
    
    return file_date == today

# %% ------------------------------
if __name__ == "__main__":
    # Configuration flags
    CREATE_INDEX = False      # Set to False if you only want to create plots
    CREATE_PLOTS = True      # Set to False if you only want to create the index
    FORCE_RECREATE = False   # Set to True to force recreation even if file exists from today
    
    # Check if index was created today
    if CREATE_INDEX and not FORCE_RECREATE:
        if check_if_index_created_today():
            print("Hedge fund index was already created today. Skipping index creation and using existing file.")
            CREATE_INDEX = False
    
    if CREATE_INDEX:
        # Create the quantitative hedge fund index
        final_df, aum_filtered_df_added, equity_curve = create_quant_hedge_fund_index()
    else:
        # Load existing data if index creation is skipped
        print("Loading existing data...")
        
        # Load the hedge fund index data
        current_dir = os.path.dirname(os.path.abspath(__file__))
        hedge_fund_index_path = os.path.join(
            current_dir, "..", "..", "output_data", "signal_data", "hedge_fund_index.csv"
        )
        
        if os.path.exists(hedge_fund_index_path):
            equity_curve = pd.read_csv(hedge_fund_index_path)
            print(f"Loaded hedge fund index from: {hedge_fund_index_path}")
        else:
            print(f"Warning: Hedge fund index file not found at {hedge_fund_index_path}")
            equity_curve = None
        
        # Load the quant funds returns data
        quant_funds_returns_path = Path(__file__).resolve().parent.parent.parent / 'raw_data/fundos/quant_funds_returns.csv'
        
        if quant_funds_returns_path.exists():
            final_df = pd.read_csv(quant_funds_returns_path)
            print(f"Loaded quant funds returns from: {quant_funds_returns_path}")
        else:
            print(f"Warning: Quant funds returns file not found at {quant_funds_returns_path}")
            final_df = None
        
        # Load AUM data if available
        aum_data_path = os.path.join(
            current_dir, "..", "..", "output_data", "signal_data", "quant_hedge_funds_aum.csv"
        )
        
        if os.path.exists(aum_data_path):
            aum_data = pd.read_csv(aum_data_path)
            # We need to reconstruct the original AUM data structure for the plotting function
            # This is a simplified approach - you might need to adjust based on your needs
            aum_filtered_df_added = None  # We'll handle this in the plotting function
            print(f"Loaded AUM data from: {aum_data_path}")
        else:
            print(f"Warning: AUM data file not found at {aum_data_path}")
            aum_filtered_df_added = None
    
    if CREATE_PLOTS and final_df is not None:
        # Create plots and analysis
        aum_data, fund_stats = create_plots_and_analysis(final_df, aum_filtered_df_added, equity_curve)
    
    print("Process completed!")
