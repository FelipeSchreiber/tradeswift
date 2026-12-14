#pragma once
#include <cstddef>
#include <cstdint>
#include <map>
#include <utility>
#include <string>
#include <vector>

namespace tradeswift {
struct PortfolioOptimizationResult {
  std::vector<double> weights;
  std::map<std::string, double> metrics;
  std::size_t evaluations;
  std::vector<std::pair<std::size_t, double>> history;
};
std::map<std::string, double> portfolio_metrics(const std::vector<double>& returns);
PortfolioOptimizationResult optimize_portfolio(
    const std::vector<std::vector<double>>& returns,
    const std::string& metric, const std::string& direction,
    const std::string& algorithm, std::uint64_t seed = 7,
    std::size_t iterations = 4000);
PortfolioOptimizationResult optimize_markowitz(
    const std::vector<std::vector<double>>& returns, double risk_free,
    double l2_regularization, std::size_t max_iterations = 1000);
std::vector<double> project_portfolio_simplex(const std::vector<double>& values);
std::vector<double> risk_parity_weights(const std::vector<std::vector<double>>& covariance);
std::vector<double> calculate_risk_budget_weights(
    const std::vector<std::vector<double>>& covariance, const std::vector<double>& risk_budget);
}
