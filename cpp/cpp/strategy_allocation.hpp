#pragma once

#include "strategy_portfolio.hpp"

#include <string>
#include <map>
#include <cstdint>
#include <utility>
#include <vector>

namespace tradeswift {
struct StrategyReturnsMatrix {
  std::vector<std::string> dates;
  std::vector<std::string> names;
  std::vector<std::vector<double>> values;
};
using NamedWeights = std::vector<std::pair<std::string, double>>;
std::vector<Strategy> simulate_allocation_strategies(std::uint64_t seed = 7, int periods = 756);

StrategyReturnsMatrix strategy_returns_matrix(const std::vector<Strategy>& strategies);
NamedWeights equal_weight(const std::vector<Strategy>& strategies);
NamedWeights markowitz(const std::vector<Strategy>& strategies, double risk_free = 0.0,
                       double l2_regularization = 0.0, std::size_t max_iterations = 1000);
NamedWeights risk_parity(const std::vector<Strategy>& strategies);
std::map<std::string, double> allocation_portfolio_metrics(
    const StrategyReturnsMatrix& matrix, const NamedWeights& weights);
}
