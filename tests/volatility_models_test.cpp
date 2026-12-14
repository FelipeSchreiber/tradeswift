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
  const std::vector<double> k={-.2,-.1,0,.1,.2}, iv={.32,.24,.20,.22,.29};
  const auto svi_fit=fit_svi_slice(k,iv,.5);
  if(svi_fit.rmse>.001 || svi_fit.params.a < -1 || svi_fit.params.a > 1) return 2;
  std::vector<double> strikes;for(double x:k)strikes.push_back(5.4*std::exp(x));
  const auto sabr_fit=fit_sabr_slice(5.4,strikes,iv,.5,.5);
  check("SABR fit alpha",sabr_fit.params.alpha,.3799886754887819,1e-5);
  check("SABR fit rho",sabr_fit.params.rho,-.0616366977079813,1e-5);
  check("SABR fit nu",sabr_fit.params.nu,2.1517430485196365,1e-4);
  check("SABR fit RMSE",sabr_fit.rmse,.004502284765169361,1e-6);
  // src/svi.py with the seed 42 10Y smile. Both b and rho reach upper bounds.
  const auto long_fit = fit_svi_slice(
      {-.22,-.165,-.11,-.05499999999999999,0,.05500000000000002,.11000000000000001,.165,.22},
      {.2018363347681935,.20509497782331776,.20835690057734466,.21377981074762437,
       .2200505118049043,.22240633596283685,.2276154183511276,.23442665983955396,.2477613001948652},10);
  check("10Y SVI b",long_fit.params.b,5,1e-5);
  check("10Y SVI rho",long_fit.params.rho,.999,1e-7);
  check("10Y SVI m",long_fit.params.m,.5043098316038671,1e-5);
  check("10Y SVI RMSE",long_fit.rmse,.0014720606700046786,1e-8);
  check("10Y SVI extrapolation",svi_implied_vol(.25,10,long_fit.params),.25278974096364304,1e-7);
  const auto right = fit_sabr_slice(5,{5.1,5.3,5.5,5.7,5.9},{.22,.19,.17,.16,.16},.5,.7);
  check("one-sided SABR alpha",right.params.alpha,.39215260432165416,1e-6);
  check("one-sided SABR nu",right.params.nu,1.9298055664411418,1e-5);
  check("one-sided SABR rho",right.params.rho,-.8046459535349328,1e-6);
  try {
    fit_svi_slice({0},{2},1);
    throw std::runtime_error("accepted infeasible initial variance");
  } catch (const std::invalid_argument&) {}
  const auto surface=fit_svi_surface({{"1Y",.5,.2,.29},{"6M",.5,0,.20},{"1Y",.5,-.2,.32},{"1Y",.5,0,.20},{"1Y",.5,-.1,.24},{"1Y",.5,.1,.22}});
  if(surface.size()!=2 || surface.at("1Y").b<=0) return 3;
  std::cout << "Volatility model reference tests passed\n";
}
