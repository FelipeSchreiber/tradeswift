#include "../cpp/market_surface.hpp"

#include <cassert>
#include <cmath>
#include <stdexcept>

int main() {
  const auto points = tradeswift::simulate_market_surface({});
  assert(points.size() == 162);
  assert(points[0].tenor == "1W");
  assert(std::abs(points[0].strike - 4.338187550861116) < 1e-13);
  assert(std::abs(points[0].implied_volatility - .09288333678120164) < 1e-13);
  assert(std::abs(points[4].implied_volatility - .10692707393399001) < 1e-13);
  assert(std::abs(points[81].implied_volatility - .13162058381641556) < 1e-13);
  assert(points[161].tenor == "20Y");
  assert(std::abs(points[161].implied_volatility - .2921169193281862) < 1e-13);
  const auto no_noise = tradeswift::simulate_market_surface({6.1, .08, .03, 7, 0});
  assert(std::abs(no_noise[161].implied_volatility - .29320475842498983) < 1e-13);
  bool rejected = false;
  try { tradeswift::simulate_market_surface({5.4, .105, .05, 42, -1}); }
  catch (const std::invalid_argument&) { rejected = true; }
  assert(rejected);
}
