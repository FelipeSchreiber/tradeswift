#include "../cpp/local_vol_surface.hpp"
#include "../cpp/volatility_models.hpp"

#include <cmath>
#include <cstdlib>
#include <iostream>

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
  const volatility_models::SviParams short_svi{.01, .12, -.3, 0, .1};
  const volatility_models::SviParams mid_svi{.025, .15, -.2, .01, .12};
  const volatility_models::SviParams long_svi{.055, .18, -.15, .02, .15};
  LocalVolSurface surface({
      {2, [=](double k) { return volatility_models::svi_total_variance(k, long_svi); }},
      {.25, [=](double k) { return volatility_models::svi_total_variance(k, short_svi); }},
      {1, [=](double k) { return volatility_models::svi_total_variance(k, mid_svi); }}},
      5.4, .105, .05);
  const double cases[][13] = {
      {-.15, .05, .007406661530556787, .3848808005228836, -.027169112533975692,
       .04096325165701964, .148133230611137, -.5502299333219285, .050726678208645036,
       .02048162582850982, .5209783707152265, .2843366230497668, .5332322411949288},
      {0, .5, .029120797289396146, .2413329537771257, -.038152131805522724,
       1.2123368987003447, .02848318915758627, 0, -.012587070477847335,
       .6061684493501723, 1.593581378872325, .017873696025327547, .13369254289348956},
      {.2, 1.3, .06480041978192522, .22326324541967738, .10115987843350993,
       .22768986790433487, .03930704066852937, -.3122198244207253, -.015749427226131003,
       .11384493395216744, .7858756823053111, .05001686851185537, .22364451370837463},
      {.08, 4, .16491977991705264, .20305158206540316, .07969843550031941,
       1.9209805464104335, .04122994497926403, -.03866046173013532, -.009652014449814835,
       .9604902732052167, 1.9121777970252665, .02156177372386844, .14683927854585924}};
  for (const auto& expected : cases) {
    const auto d = surface.decompose(expected[0], expected[1]);
    const double actual[] = {d.k, d.time, d.w, d.implied_vol, d.dwdk, d.d2wdk2,
        d.dwdt, d.term_skew, d.term_quartic, d.term_curvature, d.denominator,
        d.local_variance, d.local_vol};
    for (int i = 0; i < 13; ++i) check(actual[i], expected[i]);
  }
  check(surface.total_variance(.08, .25), .02248749816983884);
  check(surface.total_variance(.08, 1), .04373866598417471);
  check(surface.total_variance(.08, 2), .08245988995852632);
  check(surface.local_vol_from_spot(5.8, .7), .13451675891969994);
  LocalVolSurface negative({{.25, [](double) { return -1.; }},
                            {1, [](double) { return -2.; }}}, 5.4, .105, .05);
  const auto floor = negative.decompose(.1, .5);
  check(floor.w, 1e-8);
  check(floor.denominator, 1e-6);
  check(floor.local_variance, .01);
  std::cout << "Local-volatility surface reference tests passed\n";
}
