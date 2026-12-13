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
std::vector<double> project_portfolio_simplex(const std::vector<double>& values);
}
