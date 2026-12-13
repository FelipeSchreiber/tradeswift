#pragma once
#include <vector>

namespace tradeswift::anomaly_measures {
double determinant(const std::vector<std::vector<double>>& matrix);
double mahalanobis_from_zero(const std::vector<double>& values,
                             const std::vector<std::vector<double>>& covariance);
}
