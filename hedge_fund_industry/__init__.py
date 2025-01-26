# %% -------------- start code --------------------
import os
from datetime import datetime, timedelta

import numpy as np
import pandas as pd
import plotly.express as px
import plotly.graph_objs as go
import streamlit as st
# substitui todo log.info por print:
# substitui todo print por print:
# from aslib_utils.logging import logger as log
from bs4 import BeautifulSoup
# from aslib_utils.env_vars import envs
from itertools import cycle

from aslib.config import settings

from aslib.services.assets.exports import request_csv, request_resource
from aslib.services.oracle import exports

PATH = os.path.dirname(os.path.abspath(__file__))

# ------------------------------- function used ----------------------------------

import numpy as np
import pandas as pd
from scipy.optimize import minimize


def calculate_information_ratio_of_series(
    series1: pd.Series,
    series2: pd.Series,
    only_positive=False,
    only_negative=False,
    vs_series=None,
) -> float:
    """
    Calculate the Information Ratio of two financial series.

    Args:
    series1 (pd.Series): First series with datetime index.
    series2 (pd.Series): Second series with datetime index.

    Returns:
    float: The Information Ratio.

    Example:
        vs_series = ibov
    """
    # Ensure the input is correct
    if not isinstance(series1, pd.Series) or not isinstance(series2, pd.Series):
        raise ValueError("Both inputs must be pandas Series with a datetime index.")

    if vs_series is None:
        vs_series = pd.DataFrame()

    series1.index = pd.to_datetime(series1.index).normalize()
    series2.index = pd.to_datetime(series2.index).normalize()

    common_indices = series1.dropna().index.intersection(series2.dropna().index)
    series1_common = series1.dropna().loc[common_indices]
    series2_common = series2.dropna().loc[common_indices]

    # Merge the two series on the date index
    merged_data = pd.merge(
        series1_common,
        series2_common,
        left_index=True,
        right_index=True,
        suffixes=("_fund", "_index"),
    )

    # Calculate the difference between the two series
    merged_data["difference"] = merged_data.iloc[:, 0] - merged_data.iloc[:, 1]

    if only_positive:
        merged_data = merged_data[merged_data.iloc[:, 1] > 0]
    if only_negative:
        merged_data = merged_data[merged_data.iloc[:, 1] < 0]

    if not vs_series.empty:
        merged_data = pd.merge(
            merged_data,
            vs_series,
            left_index=True,
            right_on="price_date_43102",
            how="left",
        )
        merged_data = merged_data[merged_data["return"] < 0]

    # Annualized returns
    retorno_anual_nav = merged_data.iloc[:, 0].mean() * 252
    retorno_anual_indice = merged_data.iloc[:, 1].mean() * 252

    # Tracking error (standard deviation of the differences, annualized)
    tracking_error = merged_data["difference"].std() * (252**0.5)

    # Information ratio
    information_ratio = (retorno_anual_nav - retorno_anual_indice) / tracking_error

    return information_ratio


def ewma_covariance(returns, lambda_param=0.94):
    """Calculates the EWMA Covariance of all pairs of columns in a DataFrame."""
    # Compute product of returns for each pair
    pairs = [
        (col1, col2)
        for idx, col1 in enumerate(returns.columns)
        for col2 in returns.columns[idx + 1 :]
    ]
    cov_data = {
        f"{col1}.{col2}.cov": returns[col1] * returns[col2] for col1, col2 in pairs
    }
    cov_df = pd.DataFrame(cov_data, index=returns.index)

    # Initialize the EWMA Covariance DataFrame
    ewma_cov = pd.DataFrame(index=returns.index, columns=cov_df.columns)

    # Start the EWMA calculation from the first row
    ewma_cov.iloc[0] = cov_df.iloc[0]

    # Compute EWMA for each subsequent time point
    for i in range(1, len(returns)):
        ewma_cov.iloc[i] = (
            lambda_param * ewma_cov.iloc[i - 1] + (1 - lambda_param) * cov_df.iloc[i]
        )

    return ewma_cov


def ewma_risk_measure(
    returns, lambda_param=0.94, output_type="var", starting_vector=None
):
    """calculates ewma"""
    # remove first nan in case first row is nan.
    returns = (
        returns.dropna(subset=[returns.columns[0]]).reset_index(drop=True)
        if returns.iloc[0].isna().any()
        else returns
    )
    squared_returns = returns.pow(2)
    # Initialize an empty DataFrame with the same structure for EWMA volatility
    ewma_volatility = pd.DataFrame(index=returns.index, columns=returns.columns)

    # First term
    if starting_vector is None:
        assert not returns.iloc[0].isna().any(), "First row contains NaN"
        # Initialize EWMA with the first observation (since there's no prior)
        for col in returns.columns:
            ewma_volatility[col].iloc[0] = squared_returns[col].iloc[0]
    else:
        # It is common in the literature to, instead of using first return, apply a starting point for ewma.
        raise BrokenPipeError  # develop this part

    if output_type == "covariance":
        ewma_covariance_df = ewma_covariance(returns, lambda_param)
        return ewma_covariance_df

    # calculate var
    else:
        for i in range(1, len(returns)):
            for col in returns.columns:
                ewma_volatility[col].iloc[i] = (
                    lambda_param * ewma_volatility[col].iloc[i - 1]
                    + (1 - lambda_param) * squared_returns[col].iloc[i]
                )

        # give output format
        if output_type == "var":
            return ewma_volatility
        elif output_type == "vol":
            ewma_volatility = ewma_volatility.applymap(np.sqrt)
        elif output_type == "daily_to_anual_vol":
            ewma_volatility = ewma_volatility.applymap(np.sqrt) * np.sqrt(252)
        elif output_type == "weekly_to_anual_vol":
            ewma_volatility = ewma_volatility.applymap(np.sqrt) * np.sqrt(52)
        elif output_type == "montly_to_anual_vol":
            ewma_volatility = ewma_volatility.applymap(np.sqrt) * np.sqrt(12)
        return ewma_volatility


def compute_daily_ewma_cov_matrices(
    returns: pd.DataFrame, lambda_param=0.94, run_asserts=False
):
    """
    Compute daily EWMA covariance matrices for each date in the log returns DataFrame.
    """
    ewma_cov_matrices = {}
    # Initialize the covariance matrix using data up to the first available date

    if run_asserts:
        ewma_var = ewma_risk_measure(returns, lambda_param)
        ewma_cov = ewma_risk_measure(
            returns,
            lambda_param,
            output_type="covariance",
        )

    for current_date in returns.index:
        if current_date == returns.index[0]:
            first_row = returns.iloc[0]  # Get the first row of the returns data
            num_columns = len(first_row)

            # Initialize an empty DataFrame for the covariance matrix
            cov_matrix = pd.DataFrame(index=returns.columns, columns=returns.columns)

            # Fill the covariance matrix with the product of returns
            for i in range(num_columns):
                for j in range(num_columns):
                    cov_matrix.iloc[i, j] = first_row[i] * first_row[j]
            ewma_cov_matrices[current_date] = cov_matrix
        else:
            returns_today = returns.loc[current_date]
            returns_today_df = pd.DataFrame(returns_today).transpose()
            # Calculate the mean of returns up to the current date (inclusive)
            returns_mean = returns.loc[:current_date].mean()
            # Calculate the deviation from the mean
            delta = returns_today_df - returns_mean
            # Calculate the outer product of delta
            outer_product = delta.transpose().dot(delta)
            # Update the EWMA covariance matrix using the last available covariance matrix
            cov_matrix = lambda_param * cov_matrix + (1 - lambda_param) * outer_product
            ewma_cov_matrices[current_date] = cov_matrix

        if run_asserts:
            for col in returns.columns:
                assert round(
                    ewma_cov_matrices[current_date].loc[col, col], 10
                ) == round(
                    ewma_var.loc[ewma_var.index == current_date, col].values[0], 10
                )
            for col in ewma_cov.columns:
                assert round(
                    ewma_cov_matrices[current_date].loc[
                        col.split(".")[0] + ".C", col.split(".")[2] + ".C"
                    ],
                    10,
                ) == round(
                    ewma_cov.loc[ewma_cov.index == current_date, col].values[0], 10
                )

    return ewma_cov_matrices


def calculate_risk_budget_weights(
    cov_matrix: pd.DataFrame, risk_budget_weights: list
) -> list:
    # garantee that list is not empty
    if not risk_budget_weights:
        raise ValueError("risk_budget_weights list cannot be empty")

    # Ensure all elements in risk_budget_weights are greater than zero
    assert all(
        w > 0 for w in risk_budget_weights
    ), "All values in risk_budget_weights must be greater than zero"

    # risk budgeting approach optimisation object function
    def obj_fun(x, p_cov, rb):
        return np.sum(
            (x * np.dot(p_cov, x) / np.dot(x.transpose(), np.dot(p_cov, x)) - rb) ** 2
        )

    # constraint on sum of weights equal to one
    def cons_sum_weight(x):
        return np.sum(x) - 1.0

    # constraint on weight larger than zero
    def cons_long_only_weight(x):
        return x

    # calculate risk budgeting portfolio weight give risk budget
    def rb_p_weights(asset_rets, rb):
        # number of ARP series
        num_arp = asset_rets.shape[1]
        # covariance matrix of asset returns
        p_cov = asset_rets
        # initial weights
        w0 = 1.0 * np.ones((num_arp, 1)) / num_arp
        w0 = w0.flatten()
        # constraints
        cons = (
            {"type": "eq", "fun": cons_sum_weight},
            {"type": "ineq", "fun": cons_long_only_weight},
        )
        # portfolio optimisation
        return minimize(obj_fun, w0, args=(p_cov, rb), method="SLSQP", constraints=cons)

    return rb_p_weights(cov_matrix, risk_budget_weights).x.tolist()


def generate_trend_strength(close_prices, window):
    # Create a DataFrame to store the trend strength results
    trend_strength = pd.DataFrame(
        index=close_prices.index, columns=close_prices.columns
    )

    # Compute the difference of the current price with the price `lag` days ago
    # and check if it is positive (true = 1, false = 0)
    sinal_table = pd.DataFrame(index=close_prices.index, columns=close_prices.columns)
    for lag in range(1, window + 1):
        sinal_table_marginal = (close_prices - close_prices.shift(lag)).apply(np.sign)
        counter_marginal = sinal_table_marginal.notna().astype(int)
        # This will not make nan from beginning go to zero.
        sinal_table_marginal = sinal_table_marginal.fillna(0)
        if lag == 1:
            sinal_table = sinal_table_marginal
            counter = counter_marginal
        else:
            sinal_table = sinal_table + sinal_table_marginal
            counter = counter + counter_marginal

    # Calculate the sum of positive differences over the specified window
    # and convert it to percentage
    trend_strength = sinal_table / counter

    trend_strength.columns = [f"{col}.trend_strength" for col in trend_strength.columns]

    return trend_strength


def make_same_base_index(
    data_frame_to_transform,
    column_to_transform: str,
    date_base=None,
    column_date="date",
    remove_before_base_date=True,
    base_100=True,
):
    """_summary_

    Args:
        data_frame_to_transform (_type_): _description_
        column_to_transform (str): _description_
        date_base (_type_, optional): _description_. Defaults to None.
        column_date (str, optional): _description_. Defaults to "date".
        remove_before_base_date (bool, optional): _description_. Defaults to True.
        base_100 (bool, optional): _description_. Defaults to True.

    Returns:
        _type_: _description_

    Example:
        data_frame_to_transform = ihfa_data
        column_to_transform="indice"
        date_base=start_date
        column_date="DT_COMPTC"
        remove_before_base_date=True
        base_100=False
    """
    data_frame_to_transform = data_frame_to_transform.copy()
    data_frame_to_transform.sort_values(column_date, inplace=True)

    if date_base is None:
        date_base = data_frame_to_transform.iloc[0][column_date]

    if remove_before_base_date:
        data_frame_to_transform = data_frame_to_transform[
            data_frame_to_transform[column_date] >= date_base
        ]
        initial_value = data_frame_to_transform.iloc[0][column_to_transform]
    else:
        initial_value = data_frame_to_transform.loc[
            data_frame_to_transform[column_date] == date_base, column_to_transform
        ].values[0]

    data_frame_to_transform.loc[:, "same_base_" + column_to_transform] = (
        data_frame_to_transform[column_to_transform] / initial_value
    ) * 100
    if not base_100:
        data_frame_to_transform.loc[:, "same_base_" + column_to_transform] = (
            data_frame_to_transform["same_base_" + column_to_transform] - 100
        ) / 100

    return data_frame_to_transform


# Function to filter for the current month
def filter_cdi_funds_for_month(cdi_benchmark_funds, start_date):
    return cdi_benchmark_funds[
        (cdi_benchmark_funds["DT_COMPTC"] >= start_date)
        & (cdi_benchmark_funds["DT_COMPTC"] < start_date + pd.DateOffset(months=1))
    ]


# Function to filter for the current month
def filter_cdi_funds_for_date(cdi_benchmark_funds, start_date):
    return cdi_benchmark_funds[(cdi_benchmark_funds["DT_COMPTC"] >= start_date)]


def add_asq_into_cnpj_list(list_cnpjs):
    print("Adding ASQ into the list of CNPJs")
    if "45.121.833/0001-49" not in list_cnpjs:  # Add ASQ in the plot
        list_cnpjs = list(list_cnpjs) + ["45.121.833/0001-49"]
    return list_cnpjs


def load_filtered_data(file_path, df_filter, column_name, filter_column_name):
    # Use dtype str for CNPJ numbers to ensure no numerical conversion
    print(f"Loading filtered data from {file_path}")
    dtype_spec = {column_name: str}

    # List of unique CNPJs to filter by
    cnpjs_to_filter = df_filter[filter_column_name].unique()

    # Read the CSV in chunks, and filter based on the CNPJ_FUNDO column
    chunk_size = 50000  # Adjust the chunk size based on available memory
    filtered_chunks = []
    for chunk in pd.read_csv(file_path, chunksize=chunk_size, dtype=dtype_spec):
        filtered_chunk = chunk[chunk[column_name].isin(cnpjs_to_filter)]
        filtered_chunks.append(filtered_chunk)

    # Concatenate all filtered chunks into a single DataFrame
    return pd.concat(filtered_chunks, ignore_index=True)


def calculate_3_month_variation(filtered_funds):
    filtered_funds["DT_COMPTC"] = pd.to_datetime(filtered_funds["DT_COMPTC"])
    filtered_funds.sort_values(by=["CNPJ_FUNDO_CLASSE", "DT_COMPTC"], inplace=True)
    variations = pd.DataFrame()
    for _, group in filtered_funds.groupby("CNPJ_FUNDO_CLASSE"):
        group_sorted = group.sort_values("DT_COMPTC")
        group_sorted["3M_Variation"] = (
            group_sorted["VL_PATRIM_LIQ"]
            .rolling(window=21 * 3, min_periods=1)
            .apply(lambda x: x.iloc[-1] - x.iloc[0], raw=False)
        )
        variations = pd.concat([variations, group_sorted])
    variations.reset_index(drop=True, inplace=True)

    return variations


def find_predecessor_date(df, target_date):
    target_date = pd.to_datetime(target_date)
    # Filter the DataFrame for dates greater than or equal to the target date
    filtered_df = df[df["DT_COMPTC"] < target_date]
    if not filtered_df.empty:
        return filtered_df.iloc[-1]["DT_COMPTC"]
    else:
        return None  # Or appropriate action if no future date is available


def treat_cdi(cdi_table, baseline_date, remove_after_date=None):
    """_summary_

    cdi_table = cdi
    baseline_date = baseline_date
    """
    print(f"Treating CDI data for {baseline_date = } with cdi_table=\n{cdi_table}")
    cdi = cdi_table
    cdi["data_90200"] = pd.to_datetime(cdi["data_90200"])

    filtered_cdi = make_same_base_index(
        cdi,
        column_to_transform="indice_di_90200",
        date_base=baseline_date,
        column_date="data_90200",
        base_100=False,
    )

    if remove_after_date:
        remove_after_date = pd.to_datetime(remove_after_date)
        filtered_cdi = filtered_cdi[filtered_cdi["data_90200"] <= remove_after_date]

    return filtered_cdi


def treat_ihfa(ihfa_data, start_date):
    """_summary_

    Args:
        ihfa_data (_type_): _description_
        start_date (_type_): _description_

    Returns:
        _type_: _description_
    Tests:
        ihfa_data = ihfa
        start_date = baseline_date
    """
    print(f"Treating IHFA data for {start_date = } with ihfa_data=\n{ihfa_data}")
    # turn polars to dataframe
    ihfa_data.rename(columns={"data_referencia": "DT_COMPTC"}, inplace=True)
    ihfa_data.rename(columns={"numero_indice": "indice"}, inplace=True)
    ihfa_data["DT_COMPTC"] = pd.to_datetime(ihfa_data["DT_COMPTC"])

    filtered_ihfa = make_same_base_index(
        ihfa_data,
        column_to_transform="indice",
        date_base=start_date,
        column_date="DT_COMPTC",
        base_100=False,
    )

    # Calculate the percentage change in the same base quota
    filtered_ihfa["pct_change"] = filtered_ihfa["indice"].pct_change()

    return filtered_ihfa


def calculate_excess_return(table_with_returns, df_cdi):
    """
    Merges the provided dataframes and calculates the excess return over the benchmark per date.
    Asserts that all dates in table_with_returns have corresponding CDI rates in df_cdi.

    Parameters:
    - table_with_returns: DataFrame containing 'DT_COMPTC' and 'returns' columns.
    - df_cdi: DataFrame containing 'data_90200' and 'cdi_diario_90200' columns.

    Returns:
    - DataFrame with 'DT_COMPTC' and 'excess_return' columns.
    Example:
        table_with_returns = df_asq_selected
        df_cdi = df_cdi
    """
    # Merging the dataframes on the date columns
    merged_df = pd.merge(
        table_with_returns,
        df_cdi[["data_90200", "cdi_diario_90200"]],
        left_on="DT_COMPTC",
        right_on="data_90200",
        how="left",
    )

    # Assert that there are no rows in table_with_returns without a corresponding CDI rate
    assert (
        merged_df["cdi_diario_90200"].notnull().all()
    ), "There are dates in table_with_returns without corresponding CDI rates"

    # Calculating excess return over the benchmark
    merged_df["excess_return"] = merged_df["pct_change"] - merged_df["cdi_diario_90200"]

    # Selecting relevant columns for the output
    result = merged_df[["data_90200", "excess_return"]].rename(
        columns={"data_90200": "date"}
    )

    return result


def asq_vs_summary_for_client(
    df_cdi, df_asq, df_index, df_index_2, df_index_3, baseline_date, ibov
):
    print(f"Calculating summary for ASQ vs IHFA with {baseline_date = }")
    df_asq_selected = df_asq[["DT_COMPTC", "pct_change"]].set_index("DT_COMPTC")[
        "pct_change"
    ]
    df_index_selected = df_index[["DT_COMPTC", "pct_change"]].set_index("DT_COMPTC")[
        "pct_change"
    ]

    # in case it was retrieved in cache, turn str in datetime
    df_index_2["DT_COMPTC"] = pd.to_datetime(df_index_2["DT_COMPTC"])

    df_index_2_selected = df_index_2[["DT_COMPTC", "pct_change"]].set_index(
        "DT_COMPTC"
    )["pct_change"]
    cumulative_return_2 = (1 + df_index_2_selected).cumprod()
    cumulative_return_2 = cumulative_return_2 - 1
    df_index_3_selected = df_index_3[["DT_COMPTC", "pct_change"]].set_index(
        "DT_COMPTC"
    )["pct_change"]
    cumulative_return_3 = (1 + df_index_3_selected).cumprod()
    cumulative_return_3 = cumulative_return_3 - 1

    information_ratio = calculate_information_ratio_of_series(
        df_asq_selected, df_index_selected
    )
    information_ratio_2 = calculate_information_ratio_of_series(
        df_asq_selected, df_index_2_selected
    )

    information_ratio_negative = calculate_information_ratio_of_series(
        df_asq_selected, df_index_selected, only_negative=True
    )
    information_ratio_2_negative = calculate_information_ratio_of_series(
        df_asq_selected, df_index_2_selected, only_negative=True
    )

    information_ratio_positive = calculate_information_ratio_of_series(
        df_asq_selected, df_index_selected, only_positive=True
    )
    information_ratio_2_positive = calculate_information_ratio_of_series(
        df_asq_selected, df_index_2_selected, only_positive=True
    )

    # vs ibov
    ir_neg_ibov_index = calculate_information_ratio_of_series(
        df_asq_selected, df_index_selected, vs_series=ibov
    )
    ir_neg_ibov_index_2 = calculate_information_ratio_of_series(
        df_asq_selected, df_index_2_selected, vs_series=ibov
    )

    # Calculus
    correlation = df_asq_selected.corr(df_index_selected)
    correlation_2 = df_asq_selected.corr(df_index_2_selected)

    volatility_asq = df_asq_selected.std() * np.sqrt(252)
    volatility_index = df_index_selected.std() * np.sqrt(252)
    volatility_index_2 = df_index_2_selected.std() * np.sqrt(252)
    volatility_index_3 = df_index_3_selected.std() * np.sqrt(252)

    # Format
    information_ratio = round(information_ratio, 2)
    information_ratio_2 = round(information_ratio_2, 2)
    information_ratio_negative = round(information_ratio_negative, 2)
    information_ratio_2_negative = round(information_ratio_2_negative, 2)
    information_ratio_positive = round(information_ratio_positive, 2)
    information_ratio_2_positive = round(information_ratio_2_positive, 2)
    ir_neg_ibov_index = round(ir_neg_ibov_index, 2)
    ir_neg_ibov_index_2 = round(ir_neg_ibov_index_2, 2)
    correlation = f"{round(correlation * 100, 0)}%"
    correlation_2 = f"{round(correlation_2 * 100, 0)}%"

    volatility_asq = f"{round(volatility_asq * 100, 1)}%"
    volatility_index = f"{round(volatility_index * 100, 1)}%"
    volatility_index_2 = f"{round(volatility_index_2 * 100, 1)}%"
    volatility_index_3 = f"{round(volatility_index_3 * 100, 1)}%"

    df_asq_excess = calculate_excess_return(df_asq_selected, df_cdi)
    df_index_excess = calculate_excess_return(df_index_selected, df_cdi)
    df_index_2_excess = calculate_excess_return(df_index_2_selected, df_cdi)
    df_index_3_excess = calculate_excess_return(df_index_3_selected, df_cdi)

    neg_volatility_asq = df_asq_selected[df_asq_selected < 0].std() * np.sqrt(252)
    neg_volatility_index = df_index_selected[df_index_selected < 0].std() * np.sqrt(252)
    neg_volatility_index_2 = df_index_2_selected[
        df_index_2_selected < 0
    ].std() * np.sqrt(252)
    neg_volatility_index_3 = df_index_3_selected[
        df_index_3_selected < 0
    ].std() * np.sqrt(252)

    sortino_asq = (252 * np.mean(df_asq_excess["excess_return"])) / neg_volatility_asq
    sortino_index = (
        252 * np.mean(df_index_excess["excess_return"])
    ) / neg_volatility_index
    sortino_index_1 = (
        252 * np.mean(df_index_2_excess["excess_return"])
    ) / neg_volatility_index_2
    sortino_index_2 = (
        252 * np.mean(df_index_3_excess["excess_return"])
    ) / neg_volatility_index_3

    sortino_asq = "neg" if sortino_asq < 0 else f"{round(sortino_asq, 1)}"
    sortino_index = "neg" if sortino_index < 0 else f"{round(sortino_index, 1)}"
    sortino_index_1 = "neg" if sortino_index_1 < 0 else f"{round(sortino_index_1, 1)}"
    sortino_index_2 = "neg" if sortino_index_2 < 0 else f"{round(sortino_index_2, 1)}"

    # --------------- fig 1 ----------------------

    measures_data = {
        "Measure": [
            "IHFA",
            "Quant Index (AUM Master)",
        ],
        "Information Ratio (IR)": [information_ratio, information_ratio_2],
        "IR (neg ibov)": [ir_neg_ibov_index, ir_neg_ibov_index_2],
        "Correlation": [correlation, correlation_2],
    }

    df_measures = pd.DataFrame(measures_data)

    fig1 = df_measures.to_html(index=False, header=True)

    # Use BeautifulSoup to modify the HTML
    soup = BeautifulSoup(fig1, "html.parser")

    # Apply CSS to center-align text in table headers and data cells
    for th in soup.find_all("th"):
        th["style"] = "text-align: center;"
    for td in soup.find_all("td"):
        td["style"] = "text-align: center;"

    # Convert back to HTML string
    fig1 = str(soup)
    # fig1.show()

    # --------------- fig 2 ----------------------
    performance_data = {
        "Fund/Measure": ["ASQ", "IHFA", "Quant Index", "Kadima II"],
        "Return": [
            f"{round(df_asq['same_base_VL_QUOTA'].iloc[-1]*100, 1)}%",
            f"{round(df_index['same_base_indice'].iloc[-1]*100,1)}%",
            f"{round(cumulative_return_2.iloc[-1]*100, 1)}%",
            f"{round(cumulative_return_3.iloc[-1]*100,1)}%",
        ],
        "Vol": [
            volatility_asq,
            volatility_index,
            volatility_index_2,
            volatility_index_3,
        ],
    }

    df_table = pd.DataFrame(performance_data)

    fig2 = df_table.to_html(index=False, header=True)

    # fig2.show()

    # --------------- fig 3 ----------------------
    # Graphs
    common_dates = pd.Series(list(set(df_asq["DT_COMPTC"])))

    df_asq_common = df_asq[df_asq["DT_COMPTC"].isin(common_dates)]
    df_cdi_common = df_cdi[df_cdi["data_90200"].isin(common_dates)]
    df_index_common = df_index[df_index["DT_COMPTC"].isin(common_dates)]
    df_index_common_2 = df_index_2[df_index_2["DT_COMPTC"].isin(common_dates)]
    df_index_common_3 = df_index_3[df_index_3["DT_COMPTC"].isin(common_dates)]

    cdi_line = go.Scatter(
        x=df_cdi_common["data_90200"],
        y=df_cdi_common["same_base_indice_di_90200"],
        mode="lines",
        name="CDI",
        line={"color": "black"},
        opacity=0.4,
    )

    index_line = go.Scatter(
        x=df_index_common["DT_COMPTC"],
        y=df_index_common["same_base_indice"],
        mode="lines",
        name="IHFA",
        line={"color": "green"},
    )

    index_line_2 = go.Scatter(
        x=df_index_common_2["DT_COMPTC"],
        y=df_index_common_2["same_base_indice"],
        mode="lines",
        name="Quant Index",
        line={"color": "red"},
    )

    index_line_3 = go.Scatter(
        x=df_index_common_3["DT_COMPTC"],
        y=df_index_common_3["same_base_VL_QUOTA"],
        mode="lines",
        name="Kadima II",
        line={"color": "orange"},
    )

    asq_line = go.Scatter(
        x=df_asq_common["DT_COMPTC"],
        y=df_asq_common["same_base_VL_QUOTA"],
        mode="lines",
        name="ASQ",
        line={"color": "blue"},
    )

    fig3 = go.Figure(data=[cdi_line, index_line, index_line_2, index_line_3, asq_line])
    # fig3.show()
    fig3.update_layout(
        title="Cumulative Performance Since "
        + pd.to_datetime(baseline_date).strftime("%Y-%m-%d")
        + "<br>Last Available CVM Data: "
        + pd.to_datetime(df_asq["DT_COMPTC"].max()).strftime("%Y-%m-%d"),
        xaxis_title="Date",
        yaxis_title="Cumulative Performance (%)",
        yaxis_tickformat=".0%",
        width=800,
    )
    return fig1, fig2, fig3


def asq_vs_index(df_cdi, df_asq, df_index, baseline_date, index_name):
    print(f"Calculating ASQ vs {index_name} with {baseline_date = }")

    df_asq_selected = df_asq[["DT_COMPTC", "pct_change"]].set_index("DT_COMPTC")[
        "pct_change"
    ]
    df_index_selected = df_index[["DT_COMPTC", "pct_change"]].set_index("DT_COMPTC")[
        "pct_change"
    ]

    information_ratio = calculate_information_ratio_of_series(
        df_asq_selected, df_index_selected
    )

    # Calculus
    correlation = df_asq_selected.corr(df_index_selected)

    volatility_asq = df_asq_selected.std() * np.sqrt(252)
    volatility_index = df_index_selected.std() * np.sqrt(252)

    # Format
    information_ratio = round(information_ratio, 2)
    correlation = f"{round(correlation * 100, 0)}%"
    volatility_asq = f"{round(volatility_asq * 100, 2)}%"
    volatility_index = f"{round(volatility_index * 100, 2)}%"

    # Create tables
    measures_data = {
        "Measure": [
            "Information Ratio ASQ vs " + index_name,
            "Correlation ASQ vs " + index_name,
        ],
        "Value": [information_ratio, correlation],
    }

    performance_data = {
        "Measure": ["Return", "Vol"],
        "ASQ": [
            f"{round(df_asq['same_base_VL_QUOTA'].iloc[-1]*100, 1)}%",
            volatility_asq,
        ],
        index_name: [
            f"{round(df_index['same_base_indice'].iloc[-1]*100,1)}%",
            volatility_index,
        ],
    }
    df_table = pd.DataFrame(performance_data).set_index("Measure")
    fig2 = go.Figure(
        data=[
            go.Table(
                header={"values": ["", "ASQ", index_name]},
                cells={
                    "values": [
                        df_table.index,
                        df_table["ASQ"],
                        df_table[index_name],
                    ]
                },
            )
        ]
    )

    df_measures = pd.DataFrame(measures_data)

    # Convert date columns to datetime and normalize using .loc to avoid SettingWithCopyWarning
    df_asq.loc[:, "DT_COMPTC"] = pd.to_datetime(
        df_asq.loc[:, "DT_COMPTC"]
    ).dt.normalize()
    df_cdi.loc[:, "data_90200"] = pd.to_datetime(
        df_cdi.loc[:, "data_90200"]
    ).dt.normalize()
    df_index.loc[:, "DT_COMPTC"] = pd.to_datetime(
        df_index.loc[:, "DT_COMPTC"]
    ).dt.normalize()

    # Graphs
    common_dates = pd.Series(
        list(
            set(df_asq["DT_COMPTC"])
            & set(df_cdi["data_90200"])
            & set(df_index["DT_COMPTC"])
        )
    )

    df_asq_common = df_asq[df_asq["DT_COMPTC"].isin(common_dates)]
    df_cdi_common = df_cdi[df_cdi["data_90200"].isin(common_dates)]
    df_ihfa_common = df_index[df_index["DT_COMPTC"].isin(common_dates)]

    cdi_line = go.Scatter(
        x=df_cdi_common["data_90200"],  # Make sure the dates are correctly formatted
        y=df_cdi["same_base_indice_di_90200"],
        mode="lines",
        name="CDI",
        line={"color": "black"},
    )
    index_line = go.Scatter(
        x=df_ihfa_common["DT_COMPTC"],  # Make sure the dates are correctly formatted
        y=df_index["same_base_indice"],
        mode="lines",
        name=index_name,
        line={"color": "blue"},
    )

    asq_line = go.Scatter(
        x=df_asq_common["DT_COMPTC"],  # Make sure the dates are correctly formatted
        y=df_asq["same_base_VL_QUOTA"],
        mode="lines",
        name="ASQ",
        line={"color": "green"},
    )

    # Creating Plotly tables
    fig1 = go.Figure(
        data=[
            go.Table(
                header={"values": ["Measure", "Value"]},
                cells={"values": [df_measures.Measure, df_measures.Value]},
            )
        ]
    )

    fig1.update_layout(title="Table 1: Information Ratio and Correlation")
    fig2.update_layout(title="Table 2: Cumulative Returns and Volatility")

    fig3 = go.Figure()

    fig3.add_trace(cdi_line)
    fig3.add_trace(index_line)
    fig3.add_trace(asq_line)

    fig3.update_layout(
        title="Cumulative Performance Since "
        + pd.to_datetime(baseline_date).strftime("%Y-%m-%d")
        + "<br>Last Available CVM Data: "
        + pd.to_datetime(df_asq["DT_COMPTC"].max()).strftime("%Y-%m-%d"),
        xaxis_title="Date",
        yaxis_title="Cumulative Performance (%)",
        yaxis_tickformat=".0%",
        width=800,
    )
    # fig3.show()
    return fig1, fig2, fig3


def cache_dataframe(retrieve_func, dataframe_path_and_name, **kwargs):
    """
    Manages a DataFrame by checking if a locally saved version is up-to-date. If not, it retrieves a new version.

    Args:
    retrieve_func (function): A function that retrieves the DataFrame when called.
    dataframe_path_and_name (str): The name and path of the DataFrame to manage.

    Returns:
    DataFrame: The up-to-date DataFrame.

    Examples:
        retrieve_func=load_filtered_data
        dataframe_path_and_name=hedge_fund_filtered_data
        file_path=file_path
        df_filter=hedge_funds_brasil
        column_name="CNPJ_FUNDO_CLASSE"
        filter_column_name="cnpj_fundo_42000"
    """

    print(f"Retrieving DataFrame from {dataframe_path_and_name}")

    # if path does not exist, will generate it
    # os.makedirs(os.path.dirname(dataframe_path_and_name), exist_ok=True)

    filename = os.path.basename(dataframe_path_and_name)

    # Check if file exists and is up-to-date
    if os.path.exists(filename):
        print(f"File {filename} exists")
        # Get the last modified date of the file
        last_modified_date = datetime.fromtimestamp(os.path.getmtime(filename)).date()

        # Check if the file was updated today
        if last_modified_date == datetime.today().date():
            retrieve_cached_data = pd.read_csv(filename)
            return retrieve_cached_data
    else:
        print(f"File {filename} does not exist")

    # If not up-to-date, retrieve and save the new DataFrame
    df = retrieve_func(**kwargs)
    df.to_csv(filename, index=False)

    return df


def generate_index(table_funds, start_day, list_of_cnpjs=None, equal_risk=False):
    print(
        f"Generating index with {start_day = }, {list_of_cnpjs = }, {equal_risk = }"
    )
    if list_of_cnpjs is None:
        list_of_cnpjs = []
    # Filter for all days after start_day
    filtered_funds = table_funds[table_funds["DT_COMPTC"] > start_day].copy()

    # Filter table_funds for list_of_cnpjs
    if list_of_cnpjs:
        filtered_funds = filtered_funds[
            filtered_funds["CNPJ_FUNDO_CLASSE"].isin(list_of_cnpjs)
        ].copy()

    # Calculate return of each day of VL_QUOTA for each unique CNPJ_FUNDO
    filtered_funds["pct_change"] = filtered_funds.groupby("CNPJ_FUNDO_CLASSE")[
        "VL_QUOTA"
    ].pct_change()

    if not equal_risk:
        # Calculate return of the index weighted by VL_PATRIM_LIQ
        filtered_funds["WEIGHTED_RETURN"] = (
            filtered_funds["pct_change"] * filtered_funds["VL_PATRIM_LIQ"]
        )
        index_return = filtered_funds.groupby("DT_COMPTC").apply(
            lambda x: x["WEIGHTED_RETURN"].sum() / x["VL_PATRIM_LIQ"].sum()
        )
        return index_return
    elif equal_risk:
        # Placeholder for equal_risk = True is under development
        raise BrokenPipeError


def return_funds_compared(funds_database, list_of_cnpj):
    # Here we will normalize performance of funds filtered
    print(f"Returning funds compared with {list_of_cnpj = }")
    same_performance_start = pd.DataFrame()

    for cnpj in list_of_cnpj:
        fund_data = funds_database[funds_database["CNPJ_FUNDO_CLASSE"] == cnpj]

        fund_data = make_same_base_index(
            fund_data,
            column_to_transform="VL_QUOTA",
            column_date="DT_COMPTC",
            base_100=False,
        )

        # Calculate the percentage change in the same base quota
        fund_data["pct_change"] = fund_data["VL_QUOTA"].pct_change()

        # Store the same base cumulative performance
        same_performance_start = pd.concat(
            [
                same_performance_start,
                fund_data[
                    [
                        "CNPJ_FUNDO_CLASSE",
                        "DT_COMPTC",
                        "nome_fundo_simples_42000",
                        "pct_change",
                        "same_base_VL_QUOTA",
                    ]
                ],
            ]
        )

    same_performance_start.rename(
        columns={"nome_fundo_simples_42000": "fund_name"}, inplace=True
    )
    same_performance_start.reset_index(drop=True, inplace=True)

    return same_performance_start


def plot_fund_table(df):
    print(f"Plotting fund table with {df = }")
    # Filter out rows where liquidacao_fundo_42000 is NaN
    df_filtered = df[df["liquidacao_fundo_42000"].isna()]

    # Get the last available date for each fund
    last_dates = (
        df_filtered.groupby("nome_fundo_simples_42000")["DT_COMPTC"].max().reset_index()
    )

    # Merge to get the rows with the last available date
    df_last_date = pd.merge(
        df_filtered, last_dates, on=["nome_fundo_simples_42000", "DT_COMPTC"]
    )

    # Calculate the percentage of total VL_PATRIM_LIQ
    total_vl_patrim_liq = df_last_date["VL_PATRIM_LIQ"].sum()
    df_last_date["Percentage_of_Total"] = (
        df_last_date["VL_PATRIM_LIQ"] / total_vl_patrim_liq * 100
    ).round(0).astype(int).astype(str) + "%"

    # Change VL_PATRIM_LIQ to (AUM) (in MM R$) and divide by 1000000
    df_last_date["(AUM) (in MM R$)"] = (df_last_date["VL_PATRIM_LIQ"] / 1000000).astype(
        int
    )

    # Rename columns
    df_last_date = df_last_date.rename(columns={"nome_fundo_simples_42000": "Fundo"})

    # Order by (AUM) (in MM R$)
    df_last_date = df_last_date.sort_values(by="(AUM) (in MM R$)", ascending=False)

    # Create the table
    table = go.Figure(
        data=[
            go.Table(
                header={
                    "values": ["Fundo", "(AUM) (in MM R$)", "Percentage of Total"],
                    "fill_color": "white",
                    "align": "center",
                    "font": {"family": "Arial Black", "size": 12, "color": "black"},
                    "line_color": "black",
                    "height": 30,
                },
                cells={
                    "values": [
                        df_last_date["Fundo"],
                        df_last_date["(AUM) (in MM R$)"],
                        df_last_date["Percentage_of_Total"],
                    ],
                    "fill_color": "white",
                    "align": "center",
                    "font": {"family": "Arial", "size": 11, "color": "black"},
                    "line_color": "lightgray",
                    "height": 25,
                },
            )
        ]
    )

    # Update layout to make the box bigger
    table.update_layout(width=800, height=600)

    # Show the table
    # table.show()
    return table


def plot_funds_nav_curves(funds_data, cdi_table, title_to_plot):
    # Custom color for ASQ Capital
    custom_color_mapping = {"ASQ Capital": "blue"}

    # Define base colors and a fallback color generator
    base_colors = ["green", "orange", "cyan", "brown", "red", "magenta"]
    fallback_colors = cycle(["purple", "yellow", "grey", "pink", "teal", "lime"])

    # Extract the unique fund names, ensuring order is preserved
    unique_funds = funds_data["fund_name"].unique()

    # Assign colors to funds
    fund_colors = []
    for fund in unique_funds:
        if fund in custom_color_mapping:
            fund_colors.append(custom_color_mapping[fund])
        elif base_colors:
            fund_colors.append(base_colors.pop(0))
        else:
            fund_colors.append(next(fallback_colors))

    # Create the plot
    fig_to_plot = px.line(
        funds_data,
        x="DT_COMPTC",
        y="same_base_VL_QUOTA",
        color="fund_name",
        title="Fund Performance Over Time",
        color_discrete_sequence=fund_colors,
    )

    # Add CDI data to the plot
    fig_to_plot.add_trace(
        go.Scatter(
            x=cdi_table["data_90200"],
            y=cdi_table["same_base_indice_di_90200"],
            mode="lines",
            name="CDI",
            line={"color": "black"},
        )
    )

    # Update layout
    fig_to_plot.update_layout(
        title=title_to_plot,
        xaxis_title="Date",
        yaxis_title="Value",
    )
    return fig_to_plot


def calculate_quant_index_master_aum(
    cdi_funds_start_asq, baseline_date, only_return_list=False
):
    cdi_quant_master_and_feeder_funds = cdi_funds_start_asq[
        (
            cdi_funds_start_asq["id_42000"].isin(
                cdi_funds_start_asq["fk_master_referencia_42000_42000"]
            )
        )
        | (cdi_funds_start_asq["flag_fundo_quant_42000"])
    ]

    for idx, row in cdi_quant_master_and_feeder_funds.iterrows():
        # iterate inside feeders
        if not pd.isna(row["fk_master_referencia_42000_42000"]):
            master_id = row["fk_master_referencia_42000_42000"]
            master_row = cdi_quant_master_and_feeder_funds[
                (cdi_quant_master_and_feeder_funds["id_42000"] == master_id)
                & (cdi_quant_master_and_feeder_funds["DT_COMPTC"] == row["DT_COMPTC"])
            ]
            if not master_row.empty:
                cdi_quant_master_and_feeder_funds.at[idx, "VL_PATRIM_LIQ"] = master_row[
                    "VL_PATRIM_LIQ"
                ].values[0]
            else:
                # MAY HAPPEN! When a fund start without master and get a master afterwards, it will appear here.
                pass

    # delete master funds, now that all VL_PATRIM_LIQ is inside the feeders rows.
    cdi_quant_feeder_with_master_aum = cdi_quant_master_and_feeder_funds[
        ~(
            cdi_quant_master_and_feeder_funds["id_42000"].isin(
                cdi_funds_start_asq["fk_master_referencia_42000_42000"]
            )
        )
    ]
    if only_return_list:
        return cdi_quant_feeder_with_master_aum

    index_master_aum_weighted_pct = generate_index(
        table_funds=cdi_quant_feeder_with_master_aum,
        start_day=baseline_date,
        list_of_cnpjs=[],
        equal_risk=False,
    )
    index_master_aum_weighted_pct = index_master_aum_weighted_pct.to_frame(
        name="pct_change"
    )
    index_master_aum_weighted_pct["same_base_indice"] = (
        index_master_aum_weighted_pct["pct_change"].add(1).cumprod().subtract(1)
    )
    index_master_aum_weighted_pct = index_master_aum_weighted_pct.reset_index()
    return index_master_aum_weighted_pct


def calculate_quant_index_feeder_aum(cdi_quant_feeder_funds, baseline_date):
    index_feeder_aum_weighted_pct = generate_index(
        table_funds=cdi_quant_feeder_funds,
        start_day=baseline_date,
        list_of_cnpjs=[],
        equal_risk=False,
    )
    index_feeder_aum_weighted_pct = index_feeder_aum_weighted_pct.to_frame(
        name="pct_change"
    )
    index_feeder_aum_weighted_pct["same_base_indice"] = (
        index_feeder_aum_weighted_pct["pct_change"].add(1).cumprod().subtract(1)
    )
    index_feeder_aum_weighted_pct = index_feeder_aum_weighted_pct.reset_index()

    return index_feeder_aum_weighted_pct


# %% ----------- start code -----------------
if __name__ == "__main__":
    # %% ------------------------------- parameters ----------------------------------
    print("Starting Hedge Fund Industry report")
    from pathlib import Path

    amount_of_funds_evaluated = 5
    list_of_big_funds_of_industry = [
        "31.457.455/0001-64",  # NIMITZ SPX FIC FIM
        "22.187.946/0001-41",  # VERDE FIC FIM
        "12.105.992/0001-09",  # Kapitalo Zeta
        "35.726.908/0001-61",  # Capstone
    ]

    list_of_selected_quant_funds = [
        # "14.146.496/0001-10",  # Kadima HV
        "09.441.308/0001-47",  # Kadima HV
        "11.052.478/0001-81",  # GS Zara
        "34.702.572/0001-34",  # Daemon Nous
    ]

    # ------------------------------- get data ----------------------------------
    # service = "hedge_fund_industry" if envs.ASQ_ENV.is_prod else envs.ASQ_ENV.get()

    data_lake_path = Path(settings.pipes.root_path) / "data_lake"

    oracle_client = exports.get_client(service)

    print("Requesting data from Oracle")
    hedge_funds_obj = request.run(
        "get_market_funds", {"keep_original_names": "True"}
    )

    # Directory containing the extracted CSV files
    cdi_dir = os.path.join(
        os.path.dirname(os.path.abspath(__file__)),  "..", "..","..","..","..", "macroswift", "PROJETOS", "data_lake", "data_extracted", "data_base"
    )
    image_cdi = pd.read_csv(os.path.join(cdi_dir,"tbl_90200_indice_cdi_diario.csv"))
    cdi = image_cdi[["data_90200","indice_di_90200"]]

    ibov_obj = request.run("get_ibov_index")

    hedge_funds_brasil = hedge_funds_obj.data
    ibov = ibov_obj.data

    quant_funds = hedge_funds_brasil[
        ["cnpj_fundo_42000", "nome_fundo_42000"]
    ].values.tolist()

    # dictionary to call the columns above
    cnpj_to_name = dict(quant_funds)
    fund_names = list(cnpj_to_name.values())
    cnpjs_df = pd.DataFrame(quant_funds, columns=["CNPJ_FUNDO_CLASSE", "Nome"])
    print(f"Retrieved {cnpjs_df = } for {fund_names = }")

    hedge_fund_filtered_data = f"{data_lake_path}/hedge_funds/hedge_fund_data.csv"

    # Amazon S3 > Buckets > asq-data-lake > data_lake > open > primary > cvm >
    filepath = "open/primary/cvm/output_dados_consolidados/filtered_data.csv"
    # In case you want to update, use parameter fresh!
    # hedge_fund_data = request_csv(filepath, {}, fresh=True)
    hedge_fund_data = request_csv(filepath, {})

    # get asq data
    # hedge_fund_data[hedge_fund_data["CNPJ_FUNDO_CLASSE"]=="45.121.833/0001-49"]

    # ---------- Threatment that will be done for ALL funds:
    print("Treating data")
    hedge_fund_data["DT_COMPTC"] = pd.to_datetime(hedge_fund_data["DT_COMPTC"])

    # Gather funds registry with fund data in RDS
    merged_data = hedge_fund_data.merge(
        hedge_funds_brasil,
        left_on="CNPJ_FUNDO_CLASSE",
        right_on="cnpj_fundo_42000",
        how="left",
    )

    # Filter out rows where 'DT_COMPTC' is after 'liquidacao_fundo_42000'
    hedge_funds_removed_garbage = merged_data[
        (merged_data["liquidacao_fundo_42000"].isna())
        | (merged_data["DT_COMPTC"] <= merged_data["liquidacao_fundo_42000"])
    ]

    # ---------- diving funds in two parts, CDI and IBOV:

    # First we remove non CDI Benchmarks:
    cdi_benchmark_funds = hedge_funds_removed_garbage[
        hedge_funds_removed_garbage["fk_benchmark_43100_42000"] == 2
    ]
    # ibov_benchmark_funds = merged_data[merged_data["fk_benchmark_43100_42000"] == 1]

    # ------------------ get asq minimum date for filter ------------------------
    baseline_date = hedge_funds_removed_garbage[
        hedge_funds_removed_garbage["CNPJ_FUNDO_CLASSE"] == "45.121.833/0001-49"
    ]["DT_COMPTC"].min()
    baseline_date = baseline_date.to_pydatetime()
    cdi_funds_start_asq = cdi_benchmark_funds[
        cdi_benchmark_funds["DT_COMPTC"] >= baseline_date
    ]

    # Filter for the current month
    # Define the current month and last month
    current_month_start = datetime.now().replace(day=1)
    last_month_end = current_month_start - pd.DateOffset(days=1)
    last_month_start = last_month_end.replace(day=1)
    last_12_m_start = datetime.now() - timedelta(days=365)

    # Filter for the current month
    cdi_funds_current_month = filter_cdi_funds_for_month(
        cdi_benchmark_funds, current_month_start
    )

    # Filter for the current month
    cdi_funds_last_12_m = filter_cdi_funds_for_date(
        cdi_benchmark_funds, last_12_m_start
    )

    # If the current month DataFrame is empty, adjust to the previous month
    if cdi_funds_current_month.empty:
        current_month_start = last_month_start
        last_month_end = current_month_start - pd.DateOffset(days=1)
        last_month_start = last_month_end.replace(day=1)
        cdi_funds_current_month = filter_cdi_funds_for_month(
            cdi_benchmark_funds, current_month_start
        )

    # Filter for the last month
    cdi_funds_last_month = cdi_benchmark_funds[
        (cdi_benchmark_funds["DT_COMPTC"] >= last_month_start)
        & (cdi_benchmark_funds["DT_COMPTC"] <= last_month_end)
    ]

    # ---------------------------------------- Quant index AUM weighted ----------------------------------------
    print("Calculating Quant Index AUM weighted")

    cdi_quant_feeder_funds = cdi_funds_start_asq[
        cdi_funds_start_asq["flag_fundo_quant_42000"]
    ]
    cdi_quant_feeder_funds_current_month = cdi_funds_current_month[
        cdi_funds_current_month["flag_fundo_quant_42000"]
    ]
    cdi_quant_feeder_funds_last_month = cdi_funds_last_month[
        cdi_funds_last_month["flag_fundo_quant_42000"]
    ]

    cdi_quant_feeder_funds_last_12_m = cdi_funds_last_12_m[
        cdi_funds_last_12_m["flag_fundo_quant_42000"]
    ]

    # ------------------- feeder AUM ---------------------------

    # ------------------- Master AUM ---------------------------

    # ------------------- Quant ASSET AUM ---------------------------

    quant_funds = hedge_funds_removed_garbage[
        hedge_funds_removed_garbage["flag_fundo_quant_42000"]
    ]

    quant_funds_removed_feeders = quant_funds[
        quant_funds["fk_master_referencia_42000_42000"].isna()
    ]
    quants_aum = quant_funds_removed_feeders.groupby("DT_COMPTC")["VL_PATRIM_LIQ"].sum()

    # exclude wrong date
    quants_aum = quants_aum.drop(pd.Timestamp("2024-07-29"))

    # ---------------------------------------- Quant index Equal Volatility ----------------------------------------

    # index = generate_index(table_funds=cdi_quant_funds, start_day=baseline_date, list_of_cnpjs=[], equal_risk=False)
    # portfolio = index.add(1).cumprod().subtract(1)

    # ---------------------------------------- # 1 Quant Fund ----------------------------------------
    print("Calculating Quant Funds")
    top_quant_fund = return_funds_compared(
        funds_database=cdi_funds_start_asq,
        list_of_cnpj=["09.441.308/0001-47"],
    )

    # ---------------------------------------- BIGGEST QUANT FUNDS ----------------------------------------

    # ------- biggest quant funds -------
    # We will use flagship fund of biggest quant funds as performance measures.
    # While we will gather all masters funds to couting the AUM of this economic group
    print("Calculating Top Funds")
    unique_dates = cdi_quant_feeder_funds["DT_COMPTC"].unique()
    sorted_unique_dates = sorted(unique_dates, reverse=True)

    if len(sorted_unique_dates) >= 3:
        third_recent_date = sorted_unique_dates[2]
    else:
        # Handle the case when there are less than 3 unique dates
        third_recent_date = sorted_unique_dates[-1]

    top_funds_filtered_cnpj = (
        cdi_quant_feeder_funds[cdi_quant_feeder_funds["DT_COMPTC"] == third_recent_date]
        .nlargest(amount_of_funds_evaluated, "VL_PATRIM_LIQ")["CNPJ_FUNDO_CLASSE"]
        .unique()
    )

    top_funds_filtered_cnpj = add_asq_into_cnpj_list(top_funds_filtered_cnpj)
    top_funds_quant = return_funds_compared(
        funds_database=cdi_quant_feeder_funds, list_of_cnpj=top_funds_filtered_cnpj
    )

    # ------- biggest quant funds montly -------

    top_funds_quant_current_month = return_funds_compared(
        funds_database=cdi_quant_feeder_funds_current_month,
        list_of_cnpj=top_funds_filtered_cnpj,
    )
    top_funds_quant_last_month = return_funds_compared(
        funds_database=cdi_quant_feeder_funds_last_month,
        list_of_cnpj=top_funds_filtered_cnpj,
    )
    top_funds_quant_last_12_m = return_funds_compared(
        funds_database=cdi_quant_feeder_funds_last_12_m,
        list_of_cnpj=top_funds_filtered_cnpj,
    )

    # ------- Selected quant funds -------

    list_of_selected_quant_funds = add_asq_into_cnpj_list(list_of_selected_quant_funds)
    selected_funds_quant = return_funds_compared(
        funds_database=cdi_quant_feeder_funds, list_of_cnpj=list_of_selected_quant_funds
    )

    # ------- Selected quant funds montly -------

    selected_funds_quant_current_month = return_funds_compared(
        funds_database=cdi_quant_feeder_funds_current_month,
        list_of_cnpj=list_of_selected_quant_funds,
    )
    selected_funds_quant_last_month = return_funds_compared(
        funds_database=cdi_quant_feeder_funds_last_month,
        list_of_cnpj=list_of_selected_quant_funds,
    )

    # ------- Selected quant funds last12m -------

    selected_funds_quant_last_12_m = return_funds_compared(
        funds_database=cdi_quant_feeder_funds_last_12_m,
        list_of_cnpj=list_of_selected_quant_funds,
    )

    # ------ all Quant Funds
    all_funds_quant = return_funds_compared(
        funds_database=cdi_quant_feeder_funds,
        list_of_cnpj=cdi_quant_feeder_funds["CNPJ_FUNDO_CLASSE"].unique().tolist(),
    )

    # ---------------------------------------- TOP Industry FUNDS ----------------------------------------
    print("Calculating Top Industry Funds")
    list_of_big_funds_of_industry = add_asq_into_cnpj_list(
        list_of_big_funds_of_industry
    )
    top_funds_industry = return_funds_compared(
        funds_database=cdi_funds_start_asq,
        list_of_cnpj=list_of_big_funds_of_industry,
    )

    # -------------- threat data -------------------
    print("Treating data")
    df_asq = top_funds_quant[
        top_funds_quant["CNPJ_FUNDO_CLASSE"] == "45.121.833/0001-49"
    ]

    # Threat ibov
    ibov["price_date_43102"] = pd.to_datetime(ibov["price_date_43102"])
    ibov = ibov.sort_values(by="price_date_43102")
    ibov["return"] = ibov["value_43102"].pct_change()

    cdi_data = treat_cdi(cdi, baseline_date)
    cdi_data_current_month = treat_cdi(cdi, current_month_start)
    cdi_data_last_month = treat_cdi(cdi, last_month_start, last_month_end)
    cdi_data_last_12_m = treat_cdi(cdi, last_12_m_start)
    # ihfa = pd.read_csv(file_path_ihfa)
    # ihfa = request_resource("anbima_data", key="anbima_indices_resultados_ihfa_fechado")
    # ihfa_data = treat_ihfa(ihfa, baseline_date)

    # quant funds history
    cdi_quant_benchmark_funds = cdi_benchmark_funds[
        cdi_benchmark_funds["flag_fundo_quant_42000"]
    ]

    # Sidebar for selection
    st.sidebar.header("Select and Load")
    options = [
        "Summary",
        "ASQ Vs. Index",
        "Quant Funds",
        "Top Funds",
        "Quant AUM",
        "Absolute Variation",
    ]
    selected_option = st.sidebar.selectbox("Select a tab to load", options)
    load_button = st.sidebar.button("Load")

        if selected_option == "ASQ Vs. Index":
            with tab1:
                print("Loading ASQ Vs. Index")
                subtab2, subtab3, subtab4, subtab5 = st.tabs(
                    [
                        "Quant Index (AUM Feeder)",
                        "Quant Index (AUM Master)",
                        "Quant Index (AUM Asset)",
                        "Quant Index (Equal Risk)",
                    ]
                )
                # with subtab1:
                #     st.markdown("### IHFA vs. ASQ")
                #     fig1, fig2, fig3 = asq_vs_index(
                #         cdi_data, df_asq, ihfa_data, baseline_date, index_name="IHFA"
                #     )
                #     st.plotly_chart(fig1, use_container_width=True)
                #     st.plotly_chart(fig2, use_container_width=True)
                #     st.plotly_chart(fig3)
                with subtab2:
                    index_feeder = calculate_quant_index_feeder_aum(
                        cdi_funds_start_asq, baseline_date
                    )
                    fig1, fig2, fig3 = asq_vs_index(
                        cdi_data,
                        df_asq,
                        index_feeder,
                        baseline_date,
                        index_name="Quant Index (AUM Feeder)",
                    )
                    st.plotly_chart(fig1, use_container_width=True)
                    st.plotly_chart(fig2, use_container_width=True)
                    st.plotly_chart(fig3)
                    st.plotly_chart(plot_fund_table(cdi_quant_feeder_funds))
                with subtab3:
                    index_master_aum_weighted_pct = cache_dataframe(
                        calculate_quant_index_master_aum,
                        "quant_index_master_aum",
                        cdi_funds_start_asq=cdi_funds_start_asq,
                        baseline_date=baseline_date,
                    )
                    fig1, fig2, fig3 = asq_vs_index(
                        cdi_data,
                        df_asq,
                        index_master_aum_weighted_pct,
                        baseline_date,
                        index_name="Quant Index (AUM Master)",
                    )
                    st.plotly_chart(fig1, use_container_width=True)
                    st.plotly_chart(fig2, use_container_width=True)
                    st.plotly_chart(fig3, use_container_width=True)
                    list_master = calculate_quant_index_master_aum(
                        cdi_funds_start_asq, baseline_date, only_return_list=True
                    )
                    st.plotly_chart(plot_fund_table(list_master))
                with subtab4:
                    st.markdown("# UNDER DEVELOPMENT")
                with subtab5:
                    st.markdown("# UNDER DEVELOPMENT")

        elif selected_option == "Quant Funds":
            print("Loading Quant Funds")
            with tab2:
                subtab1, subtab2 = st.tabs(
                    [
                        "Top Funds",
                        "All Funds",
                    ]
                )
                with subtab1:
                    st.markdown(
                        f"### Performance of top {amount_of_funds_evaluated} funds (considering AUM) + ASQ"
                    )

                    fig_top_quants = plot_funds_nav_curves(
                        top_funds_quant,
                        cdi_data,
                        "Fund Performance and CDI Over Time",
                    )
                    fig_top_quants_current_month = plot_funds_nav_curves(
                        top_funds_quant_current_month,
                        cdi_data_current_month,
                        "Top AUM Quant Funds and CDI Over Time (This Month)",
                    )
                    fig_top_quants_last_month = plot_funds_nav_curves(
                        top_funds_quant_last_month,
                        cdi_data_last_month,
                        "Top AUM Quant Funds and CDI Over Time (Last Month)",
                    )
                    fig_top_quants_last_month = plot_funds_nav_curves(
                        top_funds_quant_last_12_m,
                        cdi_data_last_12_m,
                        "Top AUM Quant Funds and CDI Over Time (Last Month)",
                    )

                    # fig_top_quants.show()
                    st.plotly_chart(fig_top_quants, use_container_width=True)

                    # fig_top_quants_current_month.show()
                    st.plotly_chart(
                        fig_top_quants_current_month, use_container_width=True
                    )

                    # fig_top_quants_current_month.show()
                    st.plotly_chart(fig_top_quants_last_month, use_container_width=True)

                    st.markdown("### Performance of selected Quand funds + ASQ")

                    fig_selec_quants = plot_funds_nav_curves(
                        selected_funds_quant,
                        cdi_data,
                        "Fund Performance and CDI Over Time",
                    )
                    fig_selec_quants_current_month = plot_funds_nav_curves(
                        selected_funds_quant_current_month,
                        cdi_data_current_month,
                        "Selected Quant Funds and CDI Over Time (This Month)",
                    )
                    fig_selec_quants_last_month = plot_funds_nav_curves(
                        selected_funds_quant_last_month,
                        cdi_data_last_month,
                        "Selected Quant Funds and CDI Over Time (Last Month)",
                    )
                    fig_selec_quants_last_12_m = plot_funds_nav_curves(
                        selected_funds_quant_last_12_m,
                        cdi_data_last_12_m,
                        "Selected Quant Funds and CDI Over Time (Last Month)",
                    )

                    # fig_top_quants.show()
                    st.plotly_chart(fig_selec_quants, use_container_width=True)

                    # fig_top_quants_current_month.show()
                    st.plotly_chart(
                        fig_selec_quants_current_month, use_container_width=True
                    )

                    # fig_top_quants_current_month.show()
                    st.plotly_chart(
                        fig_selec_quants_last_month, use_container_width=True
                    )

                    # fig_top_quants_current_month.show()
                    st.plotly_chart(
                        fig_selec_quants_last_12_m, use_container_width=True
                    )

                with subtab2:
                    st.markdown("### All Quant Funds")

                    fig_selec_all_quants = plot_funds_nav_curves(
                        all_funds_quant,
                        cdi_data,
                        "All Quant Funds and CDI Over Time",
                    )

                    # fig_top_quants_current_month.show()
                    st.plotly_chart(fig_selec_all_quants, use_container_width=True)

        elif selected_option == "Top Funds":
            print("Loading Top Funds")
            with tab3:
                st.markdown("### Industry of top funds + ASQ")
                # Define a color palette for the lines

                fig_top_funds = plot_funds_nav_curves(
                    top_funds_industry, cdi_data, "Fund Performance and CDI Over Time"
                )
                # fig_top_funds.show()
                st.plotly_chart(fig_top_funds, use_container_width=True)
        elif selected_option == "Quant AUM":
            print("Loading Quant AUM")
            with tab4:
                st.markdown("### AUM Time Series Analysis")

                aum_fig = px.line(quants_aum, x=quants_aum.index, y="VL_PATRIM_LIQ")
                aum_fig.show()
                st.plotly_chart(aum_fig, use_container_width=True)
        elif selected_option == "Absolute Variation":
            print("Loading Absolute Variation")
            with tab5:
                st.markdown("### Absolute Variation")
    else:
        print("No tab selected")
        st.write("Please select a tab and click 'Load' to display the content.")

# %%
