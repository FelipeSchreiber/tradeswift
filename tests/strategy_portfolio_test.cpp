#include "../cpp/strategy_portfolio.hpp"

#include <cassert>
#include <cmath>
#include <filesystem>
#include <iostream>
#include <stdexcept>

int main() {
  using namespace tradeswift;
  const std::vector<StrategyJson> signals = {
      {{"date","d1"},{"C",100.0},{"signal",0.0}},
      {{"date","d2"},{"C",110.0},{"signal",1.0}},
      {{"date","d3"},{"C",nullptr},{"signal",0.0}},
      {{"date","d4"},{"C",121.0},{"signal",-1.0}},
      {{"date","d5"},{"C",110.0},{"signal",0.0}},
  };
  const auto returns = compute_returns_from_signal(signals);
  assert(returns.size() == 5);
  assert(returns[0]["returns"].get<double>() == 0.0);
  assert(std::abs(returns[1]["returns"].get<double>() - .1) < 1e-12);
  assert(returns[2]["returns"].get<double>() == 0.0);
  assert(std::abs(returns[3]["returns"].get<double>() + .1) < 1e-12);
  assert(std::abs(returns[4]["returns"].get<double>() - 1.0/11.0) < 1e-12);

  Portfolio portfolio("p", {{{"date","d1"},{"returns",.1}},
                              {{"date","d2"},{"returns",nullptr}},
                              {{"date","d3"},{"returns",.2}}},
                      {{"asset","X"}});
  const auto cumulative = portfolio.cumulative_returns();
  assert(std::abs(cumulative[0].get<double>() - .1) < 1e-12);
  assert(cumulative[1].is_null());
  assert(std::abs(cumulative[2].get<double>() - .32) < 1e-12);

  Strategy strategy;
  strategy.name = "s"; strategy.asset = "X"; strategy.indicator = "trend";
  strategy.portfolio = portfolio; strategy.params = {{"window",3}};
  strategy.signals = signals;
  const auto path = std::filesystem::temp_directory_path() / "tradeswift-strategy-roundtrip.json";
  strategy.save(path.string());
  const auto restored = Strategy::load(path.string());
  assert(restored.name == strategy.name && restored.portfolio.data == portfolio.data);
  assert(restored.params["window"] == 3 && restored.signals->size() == signals.size());
  std::filesystem::remove(path);

  bool rejected = false;
  try { Portfolio bad("bad", {{{"returns",.1}}}); } catch (const std::invalid_argument&) { rejected = true; }
  assert(rejected);
  std::cout << "Strategy and portfolio domain tests passed\n";
}
