import numpy as np
import pandas as pd
from xgboost import XGBRegressor
from sklearn.model_selection import train_test_split, TimeSeriesSplit, cross_val_score
from sklearn.metrics import mean_squared_error
import plotly.graph_objs as go
from plotly.subplots import make_subplots

# Generate sample time series data
np.random.seed(42)
dates = pd.date_range(start="2020-01-01", periods=100, freq="D")
data = np.sin(np.linspace(0, 20, 100)) + np.random.normal(scale=0.1, size=100)
df = pd.DataFrame({"date": dates, "value": data})


# Prepare data for supervised learning
def create_features(df, label=None):
    df["date"] = pd.to_datetime(df["date"])
    df["year"] = df["date"].dt.year
    df["month"] = df["date"].dt.month
    df["day"] = df["date"].dt.day
    df["dayofweek"] = df["date"].dt.dayofweek
    df["dayofyear"] = df["date"].dt.dayofyear
    df["weekofyear"] = df["date"].dt.isocalendar().week
    df["quarter"] = df["date"].dt.quarter

    X = df[["year", "month", "day", "dayofweek", "dayofyear", "weekofyear", "quarter"]]
    if label:
        y = df[label]
        return X, y
    return X


X, y = create_features(df, label="value")

# Split data into training and test sets
X_train, X_test, y_train, y_test = train_test_split(X, y, test_size=0.2, shuffle=False)

# Initialize TimeSeriesSplit
tscv = TimeSeriesSplit(n_splits=5)

# Perform cross-validation
model = XGBRegressor(objective="reg:squarederror", n_estimators=1000)
cv_scores = cross_val_score(
    model, X_train, y_train, cv=tscv, scoring="neg_mean_squared_error"
)
cv_rmse_scores = np.sqrt(-cv_scores)

print(f"Cross-Validation RMSE Scores: {cv_rmse_scores}")
print(f"Mean Cross-Validation RMSE: {cv_rmse_scores.mean()}")

# Train the final model
model.fit(X_train, y_train)

# Make predictions
y_pred = model.predict(X_test)

# Plot the forecast
fig = make_subplots(rows=1, cols=1)

fig.add_trace(go.Scatter(x=df["date"], y=df["value"], mode="lines", name="Actual"))
fig.add_trace(
    go.Scatter(x=df["date"][len(X_train) :], y=y_pred, mode="lines", name="Forecast")
)

fig.update_layout(
    title="Time Series Forecast using XGBoost", xaxis_title="Date", yaxis_title="Value"
)
fig.show()

# Calculate and print RMSE
rmse = np.sqrt(mean_squared_error(y_test, y_pred))
print(f"Root Mean Squared Error: {rmse:.4f}")
