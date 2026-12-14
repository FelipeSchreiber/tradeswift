#include "market_surface.hpp"

#include "black_scholes.hpp"
#include "numpy_random.hpp"
#include "volatility_models.hpp"

#include <algorithm>
#include <cmath>
#include <limits>
#include <map>
#include <set>
#include <stdexcept>
#include <utility>

namespace tradeswift {

const MarketTenors &market_tenors() {
  static const MarketTenors tenors{
      {"1W", 1.0 / 52},   {"2W", 2.0 / 52}, {"1M", 1.0 / 12},
      {"2M", 2.0 / 12},   {"3M", 3.0 / 12}, {"6M", 6.0 / 12},
      {"9M", 9.0 / 12},   {"1Y", 1},        {"15M", 15.0 / 12},
      {"18M", 18.0 / 12}, {"2Y", 2},        {"3Y", 3},
      {"4Y", 4},          {"5Y", 5},        {"7Y", 7},
      {"10Y", 10},        {"15Y", 15},      {"20Y", 20}};
  return tenors;
}

const MarketTenors &options_tenors() {
  const auto &all = market_tenors();
  static const MarketTenors short_grid(all.begin(), all.begin() + 8);
  return short_grid;
}

std::vector<MarketPoint>
simulate_market_surface(const MarketParameters &parameters, int strike_count,
                        const MarketTenors &tenors) {
  if (!std::isfinite(parameters.spot) ||
      !std::isfinite(parameters.domestic_rate) ||
      !std::isfinite(parameters.foreign_rate) ||
      !std::isfinite(parameters.noise_bps))
    throw std::invalid_argument("market inputs must be finite");
  if (parameters.noise_bps < 0)
    throw std::invalid_argument("noise scale must be non-negative");
  if (strike_count < 0)
    throw std::invalid_argument("number of strikes must be non-negative");
  NumpyRandom random(parameters.seed);
  std::vector<MarketPoint> points;
  points.reserve(tenors.size() * strike_count);
  const double step = strike_count > 1 ? .44 / (strike_count - 1) : 0;
  for (const auto &[name, time] : tenors) {
    const double forward =
        black_scholes::forward(parameters.spot, parameters.domestic_rate,
                               parameters.foreign_rate, time);
    if (!std::isfinite(forward))
      throw std::overflow_error("market forward is non-finite");
    for (int i = 0; i < strike_count; ++i) {
      const double k = i > 0 && i == strike_count - 1 ? .22 : -.22 + i * step;
      const double iv =
          std::max(.02, volatility_models::market_volatility(k, time) +
                            random.normal() * (parameters.noise_bps / 10000));
      const double strike = forward * std::exp(k);
      if (!std::isfinite(iv) || !std::isfinite(strike))
        throw std::overflow_error("market surface is non-finite");
      points.push_back({name, time, forward, k, strike, iv});
    }
  }
  return points;
}

std::vector<MarketPoint>
simulate_options_surface(const MarketParameters &parameters, int strike_count) {
  return simulate_market_surface(parameters, strike_count, options_tenors());
}

SurfacePivot surface_pivot(const std::vector<MarketPoint> &points,
                           const MarketTenors &order) {
  SurfacePivot result;
  std::map<std::string, double> maturity;
  for (const auto &entry : order)
    maturity.insert(entry);
  std::set<double> columns;
  struct Mean {
    double sum = 0;
    size_t count = 0;
  };
  std::map<std::string, std::map<double, Mean>> groups;
  for (const auto &point : points) {
    auto [row, first] = groups.try_emplace(point.tenor);
    if (first) {
      result.tenors.push_back(point.tenor);
      maturity.try_emplace(point.tenor, 0);
    }
    if (std::isnan(point.log_moneyness) || std::isnan(point.implied_volatility))
      continue;
    double k = point.log_moneyness;
    columns.insert(k);
    auto &cell = row->second[k];
    cell.sum += point.implied_volatility;
    ++cell.count;
  }
  // Unknown tenors have order zero. Stable sorting retains first appearance.
  std::stable_sort(result.tenors.begin(), result.tenors.end(),
                   [&](const auto &a, const auto &b) {
                     return maturity.at(a) < maturity.at(b);
                   });
  result.log_moneyness.assign(columns.begin(), columns.end());
  for (const auto &tenor : result.tenors) {
    const auto &cells = groups.at(tenor);
    auto &row = result.volatility.emplace_back();
    for (double k : columns) {
      auto it = cells.find(k);
      row.push_back(it == cells.end() ? std::numeric_limits<double>::quiet_NaN()
                                      : it->second.sum / it->second.count);
    }
  }
  return result;
}

} // namespace tradeswift
