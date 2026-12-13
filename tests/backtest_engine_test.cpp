#include "../cpp/backtest_engine.hpp"

#include <cmath>
#include <stdexcept>

int main() {
  const auto result = tradeswift::backtest::run(
      {{"2025-01-01", 100}, {"2025-01-02", 110}, {"2025-01-03", 99}},
      {{"2025-01-01", 1}, {"2025-01-02", -1}, {"2025-01-03", 0}});
  if (result.size() != 2 || result[0].date != "2025-01-02" ||
      result[0].position != 1 || std::abs(result[0].strategy_return - .1) > 1e-14 ||
      std::abs(result[0].cumulative_return - 1.1) > 1e-14 || result[1].position != -1 ||
      std::abs(result[1].strategy_return - .1) > 1e-14 ||
      std::abs(result[1].cumulative_return - 1.21) > 1e-14)
    throw std::runtime_error("backtest signal lag or compounding differs");

  const auto missing_close = tradeswift::backtest::run(
      {{"2025-01-01", 100}, {"2025-01-02", 110},
       {"2025-01-03", NAN}, {"2025-01-04", 121}},
      {{"2025-01-01", 1}, {"2025-01-02", 0}, {"2025-01-03", 1}});
  if (missing_close.size() != 3 || missing_close[1].market_return != 0 ||
      !std::isnan(missing_close[1].close) ||
      std::abs(missing_close[2].cumulative_return - 1.21) > 1e-14)
    throw std::runtime_error("backtest missing-close behavior differs");
}
