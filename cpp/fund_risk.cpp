#include "fund_risk.hpp"
#include <algorithm>
#include <cmath>
#include <stdexcept>

namespace tradeswift::funds {
namespace {
size_t validate(const RiskMatrix &returns) {
  if (returns.empty() || returns.front().empty())
    throw std::invalid_argument("fund returns must be nonempty");
  auto width = returns.front().size();
  for (auto &row : returns)
    if (row.size() != width)
      throw std::invalid_argument("ragged returns");
  return width;
}

bool missing(const std::vector<double> &row) {
  return std::any_of(row.begin(), row.end(),
                     [](double v) { return std::isnan(v); });
}
} // namespace

RiskMatrix ewma_covariance(const RiskMatrix &returns, double decay) {
  auto n = validate(returns);
  RiskMatrix result(returns.size(), std::vector<double>(n * (n - 1) / 2));
  for (size_t t = 0; t < returns.size(); ++t) {
    size_t k = 0;
    for (size_t i = 0; i < n; ++i)
      for (size_t j = i + 1; j < n; ++j) {
        double value = returns[t][i] * returns[t][j];
        result[t][k] =
            t ? decay * result[t - 1][k] + (1 - decay) * value : value;
        ++k;
      }
  }
  return result;
}

RiskMatrix ewma_risk_measure(const RiskMatrix &returns, double decay,
                             const std::string &output) {
  size_t n = validate(returns);
  RiskMatrix result = returns;
  if (missing(result.front())) {
    result.erase(
        std::remove_if(result.begin(), result.end(),
                       [](const auto &row) { return std::isnan(row.front()); }),
        result.end());
    if (result.empty() || missing(result.front()))
      throw std::invalid_argument("first row contains NaN");
  }
  if (output == "covariance")
    return ewma_covariance(result, decay);
  double factor = output == "vol"                   ? 1
                  : output == "daily_to_anual_vol"  ? 252
                  : output == "weekly_to_anual_vol" ? 52
                  : output == "montly_to_anual_vol" ? 12
                                                    : 0;
  for (size_t j = 0; j < n; ++j) {
    double variance = 0;
    for (size_t t = 0; t < result.size(); ++t) {
      double value = result[t][j] * result[t][j];
      variance = t ? decay * variance + (1 - decay) * value : value;
      result[t][j] =
          factor ? std::sqrt(variance) * std::sqrt(factor) : variance;
    }
  }
  return result;
}

std::vector<RiskMatrix> daily_ewma_covariances(const RiskMatrix &returns,
                                               double decay) {
  auto n = validate(returns);
  std::vector<RiskMatrix> result;
  std::vector<double> sums(n), delta(n);
  std::vector<size_t> counts(n);
  RiskMatrix state(n, std::vector<double>(n));
  for (size_t t = 0; t < returns.size(); ++t) {
    for (size_t j = 0; j < n; ++j) {
      double value = returns[t][j];
      if (!std::isnan(value)) {
        sums[j] += value;
        ++counts[j];
      }
      // The first day uses the observed returns. Later days use the expanding
      // mean including today.
      delta[j] = t && counts[j] ? value - sums[j] / counts[j] : value;
    }
    for (size_t i = 0; i < n; ++i)
      for (size_t j = 0; j < n; ++j) {
        double outer = delta[i] * delta[j];
        state[i][j] = t ? decay * state[i][j] + (1 - decay) * outer : outer;
      }
    result.push_back(state);
  }
  return result;
}
} // namespace tradeswift::funds
