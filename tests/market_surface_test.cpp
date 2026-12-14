#include "../cpp/market_surface.hpp"

#include <cassert>
#include <cmath>
#include <limits>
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
  const auto no_noise =
      tradeswift::simulate_market_surface({6.1, .08, .03, 7, 0});
  assert(std::abs(no_noise[161].implied_volatility - .29320475842498983) <
         1e-13);
  bool rejected = false;
  try {
    tradeswift::simulate_market_surface({5.4, .105, .05, 42, -1});
  } catch (const std::invalid_argument &) {
    rejected = true;
  }
  assert(rejected);

  // Seed 7, sparse and repeated cells compared with both Python surface_pivot
  // functions.
  auto grid = tradeswift::simulate_market_surface(
      {5.4, .105, .05, 7, 15}, 3,
      {{"1Y", 1}, {"custom", .6}, {"1W", 1. / 52}, {"3Y", 3}});
  assert(grid.size() == 12);
  assert(std::abs(grid[11].implied_volatility - .1984827586544173) < 1e-13);
  grid[8].implied_volatility = std::numeric_limits<double>::quiet_NaN();
  grid.erase(grid.begin() + 6);
  grid.erase(grid.begin() + 4);
  auto duplicate = grid[1];
  duplicate.implied_volatility = .2;
  grid.push_back(duplicate);
  const auto table = tradeswift::surface_pivot(grid);
  assert(table.tenors ==
         std::vector<std::string>({"custom", "1W", "1Y", "3Y"}));
  assert(table.log_moneyness == std::vector<double>({-.22, 0, .22}));
  assert(std::isnan(table.volatility[0][1]));
  assert(std::isnan(table.volatility[1][0]));
  assert(std::isnan(table.volatility[1][2]));
  assert(std::abs(table.volatility[1][1] - .11186394958530256) < 1e-13);
  assert(std::abs(table.volatility[2][1] - .17022405915313138) < 1e-13);
  assert(tradeswift::surface_pivot(grid, tradeswift::options_tenors()).tenors ==
         std::vector<std::string>({"custom", "3Y", "1W", "1Y"}));
  assert(tradeswift::simulate_market_surface({}, 0).empty());
  assert(tradeswift::simulate_options_surface({}, 1).size() == 8);
  assert(tradeswift::simulate_options_surface({}, 1)[0].log_moneyness == -.22);
  try {
    tradeswift::simulate_market_surface({}, -1);
    assert(false);
  } catch (const std::invalid_argument &) {
  }
}
