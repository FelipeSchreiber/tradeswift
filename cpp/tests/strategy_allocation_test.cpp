#include "../cpp/strategy_allocation.hpp"

#include <cassert>
#include <cmath>
#include <iostream>

namespace {
tradeswift::Strategy make_strategy(const std::string& name,
    std::initializer_list<std::pair<std::string, double>> data) {
  std::vector<tradeswift::StrategyJson> rows;
  for (const auto& [date, value] : data) rows.push_back({{"date", date}, {"returns", value}});
  tradeswift::Portfolio portfolio(name, std::move(rows));
  return {name, "TEST", "test", std::move(portfolio), tradeswift::StrategyJson::object(), std::nullopt};
}
void check_weights(const tradeswift::NamedWeights& weights) {
  double sum = 0;
  for (const auto& [name, weight] : weights) { (void)name; assert(weight >= 0); sum += weight; }
  assert(std::abs(sum - 1.0) < 1e-9);
}
}

int main() {
  const auto strategies = std::vector<tradeswift::Strategy>{
      make_strategy("A", {{"2025-01-01", .1}, {"2025-01-02", 0.0}, {"2025-01-03", .2}}),
      make_strategy("B", {{"2025-01-02", -.1}, {"2025-01-03", .1}, {"2025-01-04", 0.0}})};
  const auto matrix = tradeswift::strategy_returns_matrix(strategies);
  assert(matrix.dates == std::vector<std::string>({"2025-01-02", "2025-01-03"}));
  assert(matrix.names == std::vector<std::string>({"A", "B"}));
  const auto equal = tradeswift::equal_weight(strategies);
  assert(equal.size() == 2 && equal[0].second == .5);
  const auto markowitz = tradeswift::markowitz(strategies, 0, .001, 100);
  check_weights(markowitz);
  assert(markowitz[0].second > .95);
  const auto parity = tradeswift::risk_parity(strategies);
  check_weights(parity);
  assert(std::abs(parity[0].second - .5) < 1e-8);
  tradeswift::Portfolio missing_portfolio("C", {{{"date", "2025-01-02"}, {"returns", nullptr}}, {{"date", "2025-01-03"}, {"returns", .3}}});
  tradeswift::Strategy missing_strategy{"C", "TEST", "test", std::move(missing_portfolio), tradeswift::StrategyJson::object(), std::nullopt};
  const auto complete = tradeswift::strategy_returns_matrix({strategies[0], missing_strategy});
  assert(complete.dates == std::vector<std::string>({"2025-01-03"}));
  bool no_common = false;
  try { tradeswift::strategy_returns_matrix({make_strategy("A", {{"d1", .1}}), make_strategy("B", {{"d2", .2}})}); }
  catch (const std::invalid_argument&) { no_common = true; }
  assert(no_common);
  std::cout << "Strategy allocation tests passed\n";
}
