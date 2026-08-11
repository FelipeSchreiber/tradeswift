import os
import numpy as np
import pandas as pd


def generate_and_save_price_data(file_suffix, mu, sigma, seed):
    # Parameters
    start_date = "2010-01-01"
    end_date = "2023-12-31"
    initial_price = 100.0  # Starting price

    # Set random seed for reproducibility
    np.random.seed(seed)

    # Generate business dates from start to end
    dates = pd.bdate_range(start=start_date, end=end_date)

    # Time increment in years (assuming 252 trading days per year)
    dt = 1 / 252

    # Random component of the Geometric Brownian Motion
    random_component = np.random.normal(0, np.sqrt(dt), len(dates))

    # Generate price data using Geometric Brownian Motion
    prices = [initial_price]
    for i in range(1, len(dates)):
        price = prices[i - 1] * np.exp(
            (mu - 0.5 * sigma**2) * dt + sigma * random_component[i]
        )
        prices.append(price)

    # Calculate log returns from the prices
    log_returns = np.diff(np.log(prices))

    # Construct DataFrame
    prices = np.array(prices)
    returns = np.append([None], log_returns)
    data = pd.DataFrame({"date": dates, "C": prices, "returns": returns})

    # Define the file paths
    current_dir = os.path.dirname(os.path.abspath(__file__))
    price_data_path = os.path.join(current_dir, "..", "output_data", "price_data")

    # Ensure the directory exists
    if not os.path.exists(price_data_path):
        os.makedirs(price_data_path)

    # File name
    file_name = os.path.join(price_data_path, f"price_data_{file_suffix}.csv")

    # Save to CSV
    data.to_csv(file_name, index=False)
    print(f"CSV file '{file_name}' has been created.")


# Generate and save data for 3 different files with varying mu and sigma
generate_and_save_price_data("usdbrl", mu=0.05, sigma=0.2, seed=42)
generate_and_save_price_data("ibov", mu=0.07, sigma=0.25, seed=43)
generate_and_save_price_data("di", mu=0.06, sigma=0.22, seed=44)
