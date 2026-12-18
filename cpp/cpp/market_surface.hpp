#pragma once

#include <cstdint>
#include <string>
#include <utility>
#include <vector>

namespace tradeswift {

struct MarketParameters {
  double spot = 5.4;
  double domestic_rate = .105;
  double foreign_rate = .05;
  std::uint64_t seed = 42;
  double noise_bps = 15;
};

struct MarketPoint {
  std::string tenor;
  double time;
  double forward;
  double log_moneyness;
  double strike;
  double implied_volatility;
};

using MarketTenors = std::vector<std::pair<std::string, double>>;
const MarketTenors &market_tenors();
const MarketTenors &options_tenors();

std::vector<MarketPoint>
simulate_market_surface(const MarketParameters &parameters,
                        int strike_count = 9,
                        const MarketTenors &tenors = market_tenors());
std::vector<MarketPoint>
simulate_options_surface(const MarketParameters &parameters,
                         int strike_count = 9);

struct SurfacePivot {
  std::vector<std::string> tenors;
  std::vector<double> log_moneyness;
  std::vector<std::vector<double>> volatility;
};

SurfacePivot surface_pivot(const std::vector<MarketPoint> &points,
                           const MarketTenors &order = market_tenors());

} // namespace tradeswift
