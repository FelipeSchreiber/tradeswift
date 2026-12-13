#pragma once

#include <cstdint>
#include <string>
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

std::vector<MarketPoint> simulate_market_surface(const MarketParameters& parameters);
std::vector<MarketPoint> simulate_options_surface(const MarketParameters& parameters);

}  // namespace tradeswift
