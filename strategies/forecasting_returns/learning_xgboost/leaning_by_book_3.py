# train-test split evaluation of xgboost model
from numpy import loadtxt
from xgboost import XGBClassifier
from sklearn.model_selection import train_test_split
from sklearn.metrics import accuracy_score
from sklearn.model_selection import KFold
from sklearn.model_selection import cross_val_score
import os

# load data
dataset = loadtxt(
    os.path.join(os.path.dirname(__file__), "pima-indians-diabetes.csv"), delimiter=","
)

# split data into X and y
X = dataset[:, 0:8]
Y = dataset[:, 8]
# split data into train and test sets
X_train, X_test, y_train, y_test = train_test_split(
    X, Y, test_size=0.33, random_state=7
)
# fit model on training data
model = XGBClassifier()
kfold = KFold(n_splits=10, shuffle=True, random_state=7)
results = cross_val_score(model, X, Y, cv=kfold)
# evaluate predictions
print("Accuracy: %.2f%% (%.2f%%)" % (results.mean() * 100, results.std() * 100))
