#pragma once

#include "../third_party/nlohmann/json.hpp"

#include <string>
#include <vector>

namespace tradeswift::backtest {

struct PricePoint {
  std::string date;
  double close;
};

struct SignalPoint {
  std::string date;
  double signal;
};

struct JoinedPoint {
  std::string date;
  double close;
  bool has_signal;
  double signal;
};

struct BacktestPoint {
  std::string date;
  double close;
  double position;
  double market_return;
  double strategy_return;
  double cumulative_return;
  bool has_signal;
  double signal;
};

// Applies the previous price-row's signal to close-to-close returns.
// Inputs must have unique dates; duplicate-index pandas joins are not modeled.
std::vector<BacktestPoint> run(const std::vector<PricePoint>& prices,
                               const std::vector<SignalPoint>& signals);
std::vector<BacktestPoint> run_joined(const std::vector<JoinedPoint>& rows);
nlohmann::json plot_results(const std::vector<BacktestPoint>& rows,
                            const std::string& graph_title = "backtest Results",
                            bool shaded_area = false);

}  // namespace tradeswift::backtest
