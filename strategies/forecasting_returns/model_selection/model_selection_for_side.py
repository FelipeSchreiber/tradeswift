# %% --------------------

import os
import pandas as pd
import xgboost as xgb
import plotly.express as px
from sklearn.model_selection import (
    KFold,
    cross_val_score,
    train_test_split,
    GridSearchCV,
    cross_val_predict
)
from sklearn.linear_model import LinearRegression, Lasso
import numpy as np
from xgboost import plot_tree
from matplotlib import pyplot as plt
from sklearn.metrics import mean_squared_error
import plotly.graph_objects as go
from sklearn.metrics import roc_curve, auc
import webbrowser
import pickle

# import statsmodels.api as sm
import numpy as np

def return_x_y_data(asset, current_dir, shift_for_oos=False):
    # shift_for_oos=False

    x_data_path = os.path.join(
        current_dir, "..", "..", "output_data", "gathered_data", f"{asset}_x_data.csv"
    )
    y_data_path = os.path.join(
        current_dir, "..", "..", "output_data", "price_data", f"returns_data_{asset}.csv"
    )

    # Load dataset0
    x = pd.read_csv(x_data_path)
    y = pd.read_csv(y_data_path)

    if shift_for_oos:
        y['return'] = y['return'].shift(-1)

    return x,y

def assert_train_test_data(y_train,x, X_train,fold):
    # Check training data variability
    if y_train.nunique() == 1:
        print(
            f"Warning: The target variable y_train has a constant value in fold {fold + 1}."
        )

    assert X_train.shape[0] == y_train.shape[0]
    assert X_train.map(lambda x: isinstance(x, float)).all().all()
    assert y_train.map(lambda x: isinstance(x, float)).all()
    assert (
        y_train.nunique() != 1
    ), f"Warning: The target variable y_train has a constant value in fold {fold + 1}."
    assert not (
        x.nunique() == 1
    ).any(), "Warning: Some columns in x have constant values."


def plot_test_and_prediction(y_test,predictions):
    # Scatter plot of true vs predicted values
    fig = go.Figure()

    fig.add_trace(go.Scatter(x=y_test, y=predictions, mode='markers', name='Predictions', marker=dict(color='blue')))
    fig.add_trace(go.Scatter(x=y_test, y=y_test, mode='lines', name='Perfect Fit', line=dict(color='gray', dash='dash')))
    # Calculate regression line
    slope, intercept = np.polyfit(y_test, predictions, 1)
    regression_line = slope * np.array(y_test) + intercept

    # Add regression line to plot
    fig.add_trace(go.Scatter(x=y_test, y=regression_line, mode='lines', name='Regression Line', line=dict(color='red')))

    fig.update_layout(
        title=f'Model Performance (MSE = {mse:.2f})',
        xaxis_title='True Values',
        yaxis_title='Predicted Values',
        showlegend=True
    )

    # Save plot to HTML file
    fig.write_html("model_performance.html")
    webbrowser.open("model_performance.html")
    # fig.show()

# %% Evaluate error ------------------
if __name__ == "__main__":

    # %% Evaluate error ------------------
    # Assets to train and evaluate models for
    assets = ["di", "ibov", "usdbrl"]
    plot_flag=False
    make_tests=False
    make_grid_search=False
    classification = True

    for asset in assets:
        # asset = assets[0]

        print(asset)

        current_dir = os.path.dirname(os.path.abspath(__file__))
        output_data = os.path.join(current_dir, "..", "output_data", "market_anomaly_measures")
        output_model_path = os.path.join(output_data, f"market_forecast_{asset}.csv")

        x,y = return_x_y_data(asset,current_dir,shift_for_oos=True)

        # Remove na
        y_dates_clean = y.dropna()
        x_dates_clean = x.dropna()

        # Save dates for error calculation
        dates = x_dates_clean[["date"]].copy()

        # Make sure amount of rows is same
        x_dates_clean = x_dates_clean[x_dates_clean["date"].isin(y_dates_clean["date"])]
        y_dates_clean = y_dates_clean[y_dates_clean["date"].isin(x_dates_clean["date"])]
        dates = dates[dates["date"].isin(y_dates_clean["date"])]

        # Lets remove dates for running in xgboost
        x = x_dates_clean.drop(columns=["date"])
        y = y_dates_clean.drop(columns=["date"])

        # plt.scatter(x.iloc[:, 1], y)
        # plt.show()
        if make_tests:
            import plotly.express as px

            fig = px.scatter(x=x.iloc[:, 8], y=y.iloc[:, 0], trendline="ols")
            fig.write_html("plot.html")

            webbrowser.open("plot.html")

        # Ensure y is a 1D array, not a DataFrame with multiple columns
        if len(y.columns) > 1:
            y = y.iloc[:, 0]  # Assuming the target variable is the first column

        # Convert y to a Series if it's a DataFrame
        if isinstance(y, pd.DataFrame):
            y = y.squeeze()

        # Check for constant columns in x
        assert not (x.nunique() == 1).any(), "Warning: Some columns in x have constant values."

        # Check for constant target
        assert y.nunique() != 1, "Warning: The target variable y has a constant value."

        y = (y > 0).astype(int)

        # THIS OUTPUT IS CONSTANT - THIS MODEL HAS AN ERROR!
        xgb_model_wrong = xgb.XGBRegressor(
            objective="reg:squarederror",
            colsample_bytree=0.3,
            learning_rate=0.05,
            max_depth=7,
            alpha=10,
            n_estimators=100,
            # early_stopping_rounds=10,
        )

        # Setup for cross-validation
        kf = KFold(n_splits=5, shuffle=True, random_state=7)
        # Initialize the OLS regression model
        ols_model = LinearRegression()

        # Initialize the Lasso regression model
        # lasso_model = Lasso(alpha=1.0)  # You can adjust the alpha parameter as needed

        default_xgb_model = xgb.XGBClassifier() if classification else xgb.XGBRegressor()

        model_used = default_xgb_model

        # results = cross_val_score(lasso_model, x, y, cv=kf)
        results = cross_val_score(default_xgb_model, x, y, cv=kf)
        print(results)

        # Prepare a DataFrame to store percentage errors for each date
        errors_per_date = pd.DataFrame(dates["date"])
        errors_per_date["percentage_error"] = np.nan

        # Temporary DataFrame to accumulate errors
        temp_errors = []

        # %% ----- test in one fold! -----------
        X_train, X_test, y_train, y_test = train_test_split(x, y, test_size=0.33)

        # fit model on training data - random model!
        model_used.fit(X_train, y_train)
        # make predictions for test data
        predictions = model_used.predict(X_test)

        if not classification:
            # Calculate mean squared error
            mse = mean_squared_error(y_test, predictions)*10000

            # this will plot the prediction
            plot_test_and_prediction(y_test,predictions)

        if plot_flag:
            # Set the figure size
            plt.figure(figsize=(200, 100))
            plot_tree(model_used, num_trees=2, rankdir='LR')
            plt.show()

        # %% ----- k-fold cv! -----------
        # split data into X and y
        kfold = KFold(n_splits=10, shuffle=True, random_state=7)
        results = cross_val_score(model_used, x, y, cv=kfold)
        print("Accuracy: %.2f%% (%.2f%%)" % (results.mean()*100, results.std()*100))

        # Use prediction with cross validation!
        y_pred = cross_val_predict(model_used, x, y, cv=kfold)

        y_pred_df = pd.DataFrame({'signal': y_pred})

        # Ensure the length of y_pred matches the number of rows in y_dates_clean
        if len(y_dates_clean) != len(y_pred_df):
            raise ValueError("The length of y_pred must match the number of rows in y_dates_clean.")

        # Step: Combine both DataFrames using the index
        final_results = pd.concat([y_dates_clean[['date']].reset_index(drop=True), y_pred_df.reset_index(drop=True)], axis=1)
        # Save to CSV in the specified path
        final_results.to_csv(output_model_path, index=False)

        # %% ---- make Grid Search! -------
        if make_grid_search:
            import plotly.express as px

            fig = px.scatter(x=X_train.iloc[:, 8], y=y_train, trendline="ols")
            fig.write_html("plot.html")
            webbrowser.open("plot.html")

            # Perform grid search for hyperparameter tuning
            param_grid = {
                "learning_rate": [x / 100 for x in range(1, 21)],  # 0.01 to 0.2 in steps of 0.01
                "max_depth": list(range(3, 12, 2)),  # 3, 5, 7, 9, 11
                "n_estimators": list(range(50, 501, 50)),  # 50, 100, 150, ..., 500
                "colsample_bytree": [x / 10 for x in range(3, 11)],  # 0.3, 0.4, ..., 1.0
            }

            grid_search = GridSearchCV(
                estimator=model_used,
                param_grid=param_grid,
                scoring="neg_mean_squared_error",
                cv=5,
                n_jobs=-1,
                verbose=1,
            )
            grid_search.fit(X_train, y_train)

            results = grid_search.cv_results_
            params = results['params']
            mean_test_score = results['mean_test_score']

            from plotly.subplots import make_subplots
            def plot_grid_search_results(param_grid, params, mean_test_score):
                fig = make_subplots(rows=len(param_grid), cols=1, subplot_titles=list(param_grid.keys()))
                
                for idx, (param_name, values) in enumerate(param_grid.items()):
                    scores = []
                    for value in values:
                        score = np.mean([mean_test_score[i] for i in range(len(params)) if params[i][param_name] == value])
                        scores.append(-score)  # converting negative MSE to positive for visualization
                        
                    fig.add_trace(
                        go.Bar(
                            x=[str(value) for value in values],
                            y=scores,
                            name=param_name
                        ),
                        row=idx + 1, col=1
                    )
                    fig.update_yaxes(title_text="Mean Squared Error", row=idx + 1, col=1)
                
                fig.update_layout(height=400 * len(param_grid), showlegend=False)
                fig.write_html("plot.html")

                webbrowser.open("plot.html")

            plot_grid_search_results(param_grid, params, mean_test_score)

            # Get the best model from grid search
            best_model = grid_search.best_estimator_

            # Fit the best model with early stopping
            best_model.fit(
                X_train,
                y_train,
                eval_set=[(X_test, y_test)],
                eval_metric="rmse",
                early_stopping_rounds=10,
                verbose=True,
            )

            # Predict
            y_pred = best_model.predict(X_test)

            # plot single tree
            # plot_tree(model)
            # plt.show()

            model_used = best_model

            # %% ----------- Make Grid search ---------
            eval_set = [(X_train, y_train), (X_test, y_test)]
            # model_used.fit(X_train, y_train, eval_metric="rmse", eval_set=eval_set, verbose=True)
            # eval_set = [(X_test, y_test)]
            # model_used.fit(X_train, y_train, early_stopping_rounds=10, eval_metric="logloss",eval_set=eval_set, verbose=True)

            max_depth = range(1, 11, 2)
            print(max_depth)
            param_grid = dict(max_depth=max_depth)
            from sklearn.model_selection import StratifiedKFold
            kfold = StratifiedKFold(n_splits=10, shuffle=True, random_state=7)
            grid_search = GridSearchCV(model_used, param_grid, scoring="neg_log_loss", n_jobs=-1, cv=kfold,
            verbose=1)
            grid_result = grid_search.fit(x, y)

        # %% --------- continue code ---------
        if not classification:
            y_pred = model_used.predict(X_test)

            # Calculate and store percentage errors for this fold
            y_pred_series = pd.Series(y_pred, index=y_test.index)

            assert not len(set(y_pred)) == 1, "output of model is same..."

            y_test_series = y_test.reset_index(drop=True)

            # Ensure sizes match
            assert y_pred_series.size == y_test.size, "Prediction and test size mismatch"

            # Check if predictions are constant
            if y_pred_series.nunique() == 1:
                print(
                    f"Warning: The predictions y_pred_series have a constant value in fold {fold + 1}."
                )

            fold_percentage_errors = (
                100 * abs(y_test_series - y_pred_series) / y_test_series
            )

            # %% Evaluate error in regression
            # Concatenate all temporary errors and group by date to calculate the mean percentage error per date
            all_errors = pd.concat(temp_errors)
            mean_errors_per_date = all_errors.groupby("date").mean().reset_index()

            if plot_flag:
                # Plot average mean percentage error of each date
                fig = px.line(
                    mean_errors_per_date,
                    x="date",
                    y="percentage_error",
                    title=f"Average Mean Percentage Error Over Time for {asset}",
                )
                fig.update_xaxes(title_text="Date")
                fig.update_yaxes(title_text="Mean Percentage Error")
                fig.show()

            # Save to CSV in the specified path
            # mean_errors_per_date.to_csv(output_model_path, index=False)

    # Were dwe dump the model
    pickle.dump(model_used, open("model.pickle.dat", "wb"))
