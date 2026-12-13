#pragma once

#include <functional>
#include <cstdint>
#include <vector>

namespace tradeswift {

struct LogSpotSimulation {
  std::vector<double> terminal;
  std::vector<double> time_grid;
  std::vector<std::vector<double>> paths;
};

LogSpotSimulation evolve_log_spot(double spot, double domestic_rate, double foreign_rate,
    double time, const std::vector<std::vector<double>>& normal_draws, bool keep_full,
    const std::function<double(double, double)>& local_volatility);

LogSpotSimulation evolve_seeded_log_spot(double spot, double domestic_rate, double foreign_rate,
    double time, std::size_t steps, std::size_t count, std::uint64_t seed, bool keep_full,
    const std::function<double(double, double)>& local_volatility);

}  // namespace tradeswift
