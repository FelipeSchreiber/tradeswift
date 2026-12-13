#include "../cpp/evaluation.hpp"

#include <cassert>
#include <cmath>
#include <vector>

int main() {
  const std::vector<double> returns{0.1, -0.05, 0.02, -0.03};
  const auto equity = tradeswift::equity_curve(returns);
  const auto drawdown = tradeswift::drawdown_series(returns);
  assert(equity.size() == 4 && std::abs(equity.back() - 1.033923) < 1e-14);
  assert(drawdown.size() == 4 && std::abs(drawdown.back() + 0.06007) < 1e-14);
  assert(std::abs(tradeswift::total_return(returns) - 0.033923) < 1e-14);
  assert(std::abs(tradeswift::value_at_risk(returns) + 0.047) < 1e-14);
  assert(std::abs(tradeswift::conditional_var(returns) + 0.05) < 1e-14);
  assert(std::abs(tradeswift::worst_return(returns) + 0.05) < 1e-14);
  assert(std::abs(tradeswift::hit_ratio(returns) - 0.5) < 1e-14);
  assert(std::abs(tradeswift::omega_ratio(returns) - 1.5) < 1e-14);
  const auto metrics = tradeswift::compute_metrics(returns);
  assert(metrics["n"] == 4);
  assert(tradeswift::compute_metrics({}).is_null());
  const std::vector<std::string> dates{"2024-12-31", "2025-01-01", "2024-12-30"};
  const std::vector<double> dated_returns{0.1, 0.2, -0.05};
  const auto range = tradeswift::metrics_for_range(dates, dated_returns, "2024-12-31", "2025-01-01");
  assert(std::abs(range["total_return"].get<double>() - 0.32) < 1e-14);
  const auto periods = tradeswift::metrics_by_period(dates, dated_returns);
  assert(periods.size() == 3 && periods[0]["period"] == "2024" && periods[0]["metrics"]["n"] == 2);
  const auto episodes = tradeswift::drawdown_episodes({1, .9, .95, 1, .9},
      {"2025-01-01", "2025-01-02", "2025-01-03", "2025-01-04", "2025-01-05"});
  assert(episodes.first.size() == 2 && episodes.first[0]["duration_days"] == 2);
}
