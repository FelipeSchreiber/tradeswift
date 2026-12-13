#include "strategy_allocation.hpp"

#include "portfolio_optimizer.hpp"

#include <algorithm>
#include <cmath>
#include <map>
#include <numeric>
#include <limits>
#include <set>
#include <stdexcept>

namespace tradeswift {
StrategyReturnsMatrix strategy_returns_matrix(const std::vector<Strategy>& strategies) {
  if (strategies.empty()) throw std::invalid_argument("Lista de estrategias vazia.");
  StrategyReturnsMatrix result;
  std::vector<std::map<std::string, std::optional<double>>> series;
  std::set<std::string> common;
  bool first = true;
  for (const auto& strategy : strategies) {
    std::string name = strategy.name;
    if (std::find(result.names.begin(), result.names.end(), name) != result.names.end())
      name += "_" + std::to_string(result.names.size());
    result.names.push_back(std::move(name));
    std::map<std::string, std::optional<double>> values;
    for (const auto& row : strategy.portfolio.data) {
      if (!row.contains("date") || row["date"].is_null()) throw std::invalid_argument("Strategy return date is missing");
      const auto date = row["date"].is_string() ? row["date"].get<std::string>() : row["date"].dump();
      std::optional<double> value;
      if (row.contains("returns") && !row["returns"].is_null()) {
        if (!row["returns"].is_number()) throw std::invalid_argument("Strategy returns must be numeric");
        value = row["returns"].get<double>();
      }
      if (!values.emplace(date, value).second) throw std::invalid_argument("Duplicate strategy return date: " + date);
    }
    if (first) { for (const auto& [date, value] : values) { (void)value; common.insert(date); } first = false; }
    else {
      std::set<std::string> intersection;
      for (const auto& [date, value] : values) { (void)value; if (common.find(date) != common.end()) intersection.insert(date); }
      common = std::move(intersection);
    }
    series.push_back(std::move(values));
  }
  for (const auto& date : common) {
    std::vector<double> row;
    row.reserve(series.size());
    bool complete = true;
    for (const auto& values : series) {
      const auto found = values.find(date);
      if (found == values.end() || !found->second || std::isnan(*found->second)) { complete = false; break; }
      row.push_back(*found->second);
    }
    if (complete) { result.dates.push_back(date); result.values.push_back(std::move(row)); }
  }
  if (result.values.empty()) throw std::invalid_argument("Sem datas em comum entre as estrategias apos alinhamento.");
  return result;
}

NamedWeights equal_weight(const std::vector<Strategy>& strategies) {
  const auto matrix = strategy_returns_matrix(strategies);
  NamedWeights result;
  for (const auto& name : matrix.names) result.emplace_back(name, 1.0 / matrix.names.size());
  return result;
}

NamedWeights markowitz(const std::vector<Strategy>& strategies, double risk_free,
                       double l2_regularization, std::size_t max_iterations) {
  const auto matrix = strategy_returns_matrix(strategies);
  const auto result = optimize_markowitz(matrix.values, risk_free, l2_regularization, max_iterations);
  NamedWeights weights;
  for (std::size_t i = 0; i < matrix.names.size(); ++i) weights.emplace_back(matrix.names[i], result.weights[i]);
  return weights;
}

NamedWeights risk_parity(const std::vector<Strategy>& strategies) {
  const auto matrix = strategy_returns_matrix(strategies);
  if (matrix.values.size() < 2) throw std::invalid_argument("risk parity requires at least two common dates");
  const std::size_t n = matrix.names.size();
  std::vector<double> means(n, 0.0);
  for (const auto& row : matrix.values) for (std::size_t i = 0; i < n; ++i) means[i] += row[i] / matrix.values.size();
  std::vector<std::vector<double>> covariance(n, std::vector<double>(n, 0.0));
  for (const auto& row : matrix.values) for (std::size_t i = 0; i < n; ++i) for (std::size_t j = 0; j < n; ++j)
    covariance[i][j] += (row[i] - means[i]) * (row[j] - means[j]) / (matrix.values.size() - 1);
  std::vector<double> budgets(n, 1.0 / n);
  double variance = 0;
  for (std::size_t i = 0; i < n; ++i) for (std::size_t j = 0; j < n; ++j) variance += budgets[i] * covariance[i][j] * budgets[j];
  const auto raw = variance <= 1e-18 ? budgets : calculate_risk_budget_weights(covariance, budgets);
  NamedWeights weights;
  for (std::size_t i = 0; i < n; ++i) weights.emplace_back(matrix.names[i], raw[i]);
  return weights;
}

std::map<std::string, double> allocation_portfolio_metrics(const StrategyReturnsMatrix& matrix,
                                                            const NamedWeights& weights) {
  std::vector<double> values(matrix.values.size(), 0.0);
  for (const auto& [name, weight] : weights) {
    const auto found = std::find(matrix.names.begin(), matrix.names.end(), name);
    if (found == matrix.names.end()) throw std::invalid_argument("Unknown strategy weight: " + name);
    const std::size_t column = static_cast<std::size_t>(found - matrix.names.begin());
    for (std::size_t row = 0; row < values.size(); ++row) values[row] += matrix.values[row][column] * weight;
  }
  const double mean = std::accumulate(values.begin(), values.end(), 0.0) / values.size();
  double variance = 0;
  for (double value : values) variance += (value - mean) * (value - mean);
  const double annual_return = mean * 252.0;
  const double annual_volatility = values.size() > 1 ? std::sqrt(variance / (values.size() - 1)) * std::sqrt(252.0) : std::numeric_limits<double>::quiet_NaN();
  return {{"ret_anual", annual_return}, {"vol_anual", annual_volatility},
          {"sharpe", annual_volatility > 0 ? annual_return / annual_volatility : std::numeric_limits<double>::quiet_NaN()}};
}
}
