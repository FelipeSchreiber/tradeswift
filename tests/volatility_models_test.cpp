#include "../cpp/volatility_models.hpp"

#include <cmath>
#include <cstdlib>
#include <iostream>

namespace {
void check(const char* label, double actual, double expected, double tolerance = 1e-14) {
  if (!std::isfinite(actual) || std::abs(actual - expected) > tolerance) {
    std::cerr << label << ": expected " << expected << ", got " << actual << '\n';
    std::exit(1);
  }
}
}

int main() {
  using namespace tradeswift::volatility_models;
  check("market short tenor", market_volatility(-.22, 1.0 / 52), .09242626116156999);
  check("market ATM", market_volatility(0, .5), .12974873734152917);
  check("market long tenor", market_volatility(.22, 20), .29320475842498983);
  check("market wide strike", market_volatility(-1, .01), .873954179263406);
  check("market zero tenor", market_volatility(.12, 0), .15924);
  const SviParams svi{.02, .15, -.3, .01, .1};
  check("SVI total variance", svi_total_variance(-.2, svi), .06433911004883902);
  check("SVI low strike", svi_implied_vol(-.2, .5, svi), .35871746555984424);
  check("SVI ATM", svi_implied_vol(0, 1, svi), .188480273322386);
  check("SVI high strike", svi_implied_vol(.2, 2, svi), .1477436391699755);
  check("SVI floor", svi_implied_vol(0, 1, {-1, 0, 0, 0, .1}), 1e-5, 1e-16);

  const SabrParams sabr{.3, .5, -.3, .6};
  check("SABR ATM", sabr_vol(5.4, 5.4, .5, sabr), .13059821671984942);
  check("SABR near ATM", sabr_vol(5.4, 5.40000001, .5, sabr), .13059821665946372);
  check("SABR low strike", sabr_vol(5.4, 4, 1, sabr), .18847246807146734);
  check("SABR high strike", sabr_vol(5.4, 7, 2, sabr), .1340359993061976);
  check("SABR beta one", sabr_vol(1, 1, 1, {.2, 1, 0, .1}), .20016666666666666);
  std::cout << "Volatility model reference tests passed\n";
}
