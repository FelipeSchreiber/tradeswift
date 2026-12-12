#include "../cpp/local_vol_surface.hpp"
#include "../cpp/log_spot_simulation.hpp"
#include "../cpp/volatility_models.hpp"

#include <cassert>
#include <cmath>
#include <cstdlib>
#include <iostream>
#include <stdexcept>

namespace {
void check(double actual, double expected) {
  if (!std::isfinite(actual) || std::abs(actual - expected) > 1e-10) {
    std::cerr << "Expected " << expected << ", got " << actual << '\n';
    std::exit(1);
  }
}
}

int main() {
  using namespace tradeswift;
  const volatility_models::SviParams p1{.01, .12, -.3, 0, .1};
  const volatility_models::SviParams p2{.025, .15, -.2, .01, .12};
  const volatility_models::SviParams p3{.055, .18, -.15, .02, .15};
  const LocalVolSurface surface({
      {.25, [=](double k) { return volatility_models::svi_total_variance(k, p1); }},
      {1, [=](double k) { return volatility_models::svi_total_variance(k, p2); }},
      {2, [=](double k) { return volatility_models::svi_total_variance(k, p3); }}},
      5.4, .105, .05);
  const std::vector<std::vector<double>> draws{{.2, -.4, .7}, {-.3, 1.1, -.8}, {.5, -.2, .3}};
  const auto volatility = [&](double s, double t) { return surface.local_vol_from_spot(s, t); };
  const auto result = evolve_log_spot(5.4, .105, .05, .5, draws, true, volatility);
  const double expected[][3] = {
      {1.6863989535702288, 1.6863989535702288, 1.6863989535702288},
      {1.7116699557957995, 1.6446310584805934, 1.7675357035584711},
      {1.6945665344103968, 1.757814670290049, 1.7019785078320213},
      {1.7301289989587207, 1.7538567488560959, 1.7261658570642517}};
  const double grid[] = {0, 1.0 / 6, 1.0 / 3, .5};
  if (result.paths.size() != 4 || result.time_grid.size() != 4 || result.terminal.size() != 3)
    return 1;
  for (int i = 0; i < 4; ++i) {
    check(result.time_grid[i], grid[i]);
    if (result.paths[i].size() != 3) return 1;
    for (int j = 0; j < 3; ++j) check(result.paths[i][j], expected[i][j]);
  }
  const auto no_paths = evolve_log_spot(5.4, .105, .05, .5, draws, false, volatility);
  if (!no_paths.paths.empty()) return 1;
  for (int j = 0; j < 3; ++j) {
    check(result.terminal[j], expected[3][j]);
    check(no_paths.terminal[j], expected[3][j]);
  }
  const auto low = evolve_log_spot(5.4, .105, .05, .5, draws, false,
                                   [](double, double) { return 0.; });
  const auto high = evolve_log_spot(5.4, .105, .05, .5, draws, false,
                                    [](double, double) { return 10.; });
  const double low_expected[] = {1.7140620028864149, 1.7141028277154609, 1.7139803532283218};
  const double high_expected[] = {-3.7196044655020444, -3.5154803202701124, -4.1278527559659075};
  for (int j = 0; j < 3; ++j) {
    check(low.terminal[j], low_expected[j]);
    check(high.terminal[j], high_expected[j]);
  }
  const double seeded_expected[][3] = {
      {1.6863989535702288, 1.6863989535702288, 1.6863989535702288},
      {1.7171123322805397, 1.607317940207108, 1.7535063704564717},
      {1.7997424531213413, 1.4538499174598876, 1.6530171922790815},
      {1.8160139116637257, 1.4338621512539953, 1.657478716846627}};
  const auto seeded = evolve_seeded_log_spot(5.4, .105, .05, .5, 3, 3, 42, true,
                                              [](double, double) { return .2; });
  const auto seeded_terminal = evolve_seeded_log_spot(5.4, .105, .05, .5, 3, 3, 42, false,
                                                       [](double, double) { return .2; });
  assert(seeded_terminal.paths.empty());
  for (int i = 0; i < 4; ++i)
    for (int j = 0; j < 3; ++j) check(seeded.paths[i][j], seeded_expected[i][j]);
  for (int j = 0; j < 3; ++j) check(seeded_terminal.terminal[j], seeded_expected[3][j]);
  try {
    evolve_log_spot(5.4, .105, .05, .5, {{1, 2}, {3}}, false, volatility);
    std::cerr << "Inconsistent draw counts were accepted\n";
    return 1;
  } catch (const std::invalid_argument&) {
  }
  std::cout << "Local-volatility simulation reference tests passed\n";
}
