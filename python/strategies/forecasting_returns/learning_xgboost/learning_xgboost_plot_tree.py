# plot decision tree
from numpy import loadtxt
from xgboost import XGBClassifier
from xgboost import plot_tree
from matplotlib import pyplot
import os

dataset = loadtxt(
    os.path.join(os.path.dirname(__file__), "pima-indians-diabetes.csv"), delimiter=","
)

# split data into X and y
X = dataset[:, 0:8]
y = dataset[:, 8]

# fit model on training data
model = XGBClassifier()
model.fit(X, y)

# plot single tree
plot_tree(model, num_trees=1)
pyplot.show()
