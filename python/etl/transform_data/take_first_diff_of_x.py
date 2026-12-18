import os
import pandas as pd

# %% ------------------------------
if __name__ == "__main__":

    current_dir = os.path.dirname(os.path.abspath(__file__))

    assets = ["di", "ibov", "usdbrl"]

    for asset in assets:
        x_data_path = os.path.join(
            current_dir, "..", "output_data", "gathered_data", f"{asset}_x_data.csv"
        )

        # Load the CSV file
        x = pd.read_csv(x_data_path)

        # Compute the first difference of all columns except 'date'
        x_diff = x.set_index('date').diff().reset_index()

        # Save the resulting DataFrame with _diff suffix
        diff_data_path = os.path.join(
            current_dir, "..", "output_data", "gathered_data", f"{asset}_x_data_diff.csv"
        )
        x_diff.to_csv(diff_data_path, index=False)
