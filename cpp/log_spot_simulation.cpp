#include "log_spot_simulation.hpp"

#include <algorithm>
#include <cmath>
#include <stdexcept>

namespace tradeswift {

LogSpotSimulation evolve_log_spot(double spot, double domestic_rate, double foreign_rate,
    double time, const std::vector<std::vector<double>>& normal_draws, bool keep_full,
    const std::function<double(double, double)>& local_volatility) {
  const std::size_t steps = normal_draws.size();
  if (steps == 0) throw std::invalid_argument("At least one time step is required");
  const std::size_t count = normal_draws.front().size();
  for (const auto& draws : normal_draws) {
    if (draws.size() != count) throw std::invalid_argument("Inconsistent draw counts");
  }
  const double dt = time / steps;
  const double sqrt_dt = std::sqrt(dt);
  const double drift = (domestic_rate - foreign_rate) * dt;
  LogSpotSimulation result;
  result.terminal.assign(count, std::log(spot));
  if (keep_full) result.paths.push_back(result.terminal);
  for (std::size_t i = 0; i < steps; ++i) {
    const double midpoint = i * dt + dt / 2;
    for (std::size_t j = 0; j < count; ++j) {
      const double sigma = std::clamp(local_volatility(std::exp(result.terminal[j]), midpoint), 1e-3, 5.0);
      result.terminal[j] += drift - .5 * sigma * sigma * dt + sigma * sqrt_dt * normal_draws[i][j];
    }
    if (keep_full) result.paths.push_back(result.terminal);
  }
  result.time_grid.resize(steps + 1);
  for (std::size_t i = 0; i < steps; ++i) result.time_grid[i] = i * dt;
  result.time_grid[steps] = time;
  return result;
}

}  // namespace tradeswift
