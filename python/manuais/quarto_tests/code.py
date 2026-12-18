import os
import pandas as pd
import numpy as np

if __name__ == "__main__":

    # Defines the current directory where the Python script is located
    current_dir = os.path.dirname(os.path.abspath(__file__))

    # Data processing in Python
    # Example: Generate fictitious sales data by month for three products
    months = pd.date_range(start="2024-01-01", periods=12, freq='M')
    products = ["Product A", "Product B", "Product C"]
    sales = pd.DataFrame({
        "Month": np.tile(months, len(products)),
        "Product": np.repeat(products, len(months)),
        "Sales": np.random.randint(50, 200, size=len(months) * len(products))
    })

    # Save the data to a CSV file to be read in Quarto (optional)
    sales.to_csv(os.path.join(current_dir, "sales_data.csv"), index=False)

    # Define the full path to the .qmd file and the output .html file
    qmd_file = os.path.join(current_dir, "my_report.qmd")
    output_dir = current_dir  # Set the output directory as the current directory

    json_str = sales.to_json(orient='records')  # converte para JSON

    # Command to run the Quarto file with the full path and output in the current directory
    os.system(
        f"quarto render {qmd_file} "
        f"--execute "
        f"--to html "
        f"--output-dir {output_dir} "
        f"--self-contained "
    )