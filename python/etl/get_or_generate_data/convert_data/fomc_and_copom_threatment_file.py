import pandas as pd
import os


def main():
    # Setup directories and file paths
    current_dir = os.path.dirname(os.path.abspath(__file__))
    file_path = os.path.join(
        current_dir, "..", "..", "raw_data", "central_banks_monetary_policy.csv"
    )
    output_data = os.path.join(current_dir, "..", "..", "output_data", "signal_data")

    # Ensure the output directory exists
    os.makedirs(output_data, exist_ok=True)

    # Read data from CSV
    data = pd.read_csv(file_path)

    # Rename value columns to "signal"
    copom_data = data[["date", "copom"]].rename(columns={"copom": "signal"})
    fomc_data = data[["date", "fomc"]].rename(columns={"fomc": "signal"})

    # Define output file paths
    output_copom_path = os.path.join(output_data, "copom_data.csv")
    output_fomc_path = os.path.join(output_data, "fomc_data.csv")

    # Write the data to separate CSV files
    copom_data.to_csv(output_copom_path, index=False)
    fomc_data.to_csv(output_fomc_path, index=False)

if __name__ == "__main__":
    main()
