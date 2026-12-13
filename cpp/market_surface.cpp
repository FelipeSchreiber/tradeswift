#include "market_surface.hpp"

#include "black_scholes.hpp"
#include "numpy_random.hpp"
#include "volatility_models.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <stdexcept>
#include <utility>

namespace tradeswift {

std::vector<MarketPoint> simulate_market_surface(const MarketParameters& parameters) {
  if (!std::isfinite(parameters.spot) || !std::isfinite(parameters.domestic_rate) ||
      !std::isfinite(parameters.foreign_rate) || !std::isfinite(parameters.noise_bps))
    throw std::invalid_argument("market inputs must be finite");
  if (parameters.noise_bps < 0) throw std::invalid_argument("noise scale must be non-negative");
  static const std::array<std::pair<const char*, double>, 18> tenors{{
      {"1W", 1.0 / 52}, {"2W", 2.0 / 52}, {"1M", 1.0 / 12}, {"2M", 2.0 / 12},
      {"3M", 3.0 / 12}, {"6M", 6.0 / 12}, {"9M", 9.0 / 12}, {"1Y", 1},
      {"15M", 15.0 / 12}, {"18M", 18.0 / 12}, {"2Y", 2}, {"3Y", 3},
      {"4Y", 4}, {"5Y", 5}, {"7Y", 7}, {"10Y", 10}, {"15Y", 15}, {"20Y", 20}}};
  NumpyRandom random(parameters.seed);
  std::vector<MarketPoint> points;
  points.reserve(tenors.size() * 9);
  for (const auto& [name, time] : tenors) {
    const double forward = black_scholes::forward(
        parameters.spot, parameters.domestic_rate, parameters.foreign_rate, time);
    if (!std::isfinite(forward)) throw std::overflow_error("market forward is non-finite");
    for (int i = 0; i < 9; ++i) {
      const double k = i == 8 ? .22 : -.22 + i * (.44 / 8);
      const double iv = std::max(.02, volatility_models::market_volatility(k, time) +
                                           random.normal() * (parameters.noise_bps / 10000));
      const double strike = forward * std::exp(k);
      if (!std::isfinite(iv) || !std::isfinite(strike))
        throw std::overflow_error("market surface is non-finite");
      points.push_back({name, time, forward, k, strike, iv});
    }
  }
  return points;
}

std::vector<MarketPoint> simulate_options_surface(const MarketParameters& parameters) {
  auto result=simulate_market_surface(parameters);
  result.resize(8*9);
  return result;
}

}  // namespace tradeswift
