#include "../cpp/black_scholes.hpp"
#include "../third_party/nlohmann/json.hpp"

#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <fstream>
#include <iostream>
#include <iomanip>
#include <stdexcept>

namespace {

void check(const char* label, double actual, double expected, double tolerance) {
  if (!std::isfinite(actual) ||
      std::abs(actual - expected) > tolerance * std::max(std::abs(expected), 1e-60)) {
    std::cerr << std::setprecision(17) << label << ": expected " << expected << ", got " << actual << ", absolute error " << std::abs(actual - expected) << '\n';
    std::exit(1);
  }
}

void check_case(double strike, double time, double volatility, const char* option,
                double expected_forward, double expected_price, double expected_delta,
                double expected_vega, double expected_gamma, double expected_theta,
                double expected_rho, bool iv_is_nan) {
  constexpr double spot = 5.4;
  constexpr double domestic_rate = 0.105;
  constexpr double foreign_rate = 0.05;
  using namespace tradeswift::black_scholes;
  check("forward", forward(spot, domestic_rate, foreign_rate, time), expected_forward, 1e-12);
  const double price = gk_price(spot, strike, time, domestic_rate, foreign_rate, volatility, option);
  check("price", price, expected_price, 1e-10);
  check("delta", gk_delta(spot, strike, time, domestic_rate, foreign_rate, volatility, option), expected_delta, 1e-10);
  check("vega", gk_vega(spot, strike, time, domestic_rate, foreign_rate, volatility), expected_vega, 1e-10);
  check("gamma", gk_gamma(spot, strike, time, domestic_rate, foreign_rate, volatility), expected_gamma, 1e-10);
  check("theta", gk_theta(spot, strike, time, domestic_rate, foreign_rate, volatility, option), expected_theta, 1e-10);
  check("rho", gk_rho(spot, strike, time, domestic_rate, foreign_rate, volatility, option), expected_rho, 1e-10);
  const double iv = implied_vol(price, spot, strike, time, domestic_rate, foreign_rate, option);
  if (iv_is_nan) {
    if (!std::isnan(iv)) {
      std::cerr << "implied volatility should be NaN\n";
      std::exit(1);
    }
  } else if (!std::isfinite(iv) || std::abs(iv - volatility) > 1e-8) {
    std::cerr << "implied volatility differs: " << iv << '\n';
    std::exit(1);
  }
}

}  // namespace

int main() {
  using namespace tradeswift::black_scholes;
  std::ifstream fixture("tests/fixtures/black-scholes-grid.json");
  if (!fixture) throw std::runtime_error("missing Python Black-Scholes fixture grid");
  const auto cases = nlohmann::json::parse(fixture);
  if (cases.size() != 288) throw std::runtime_error("unexpected Black-Scholes fixture count");
  for (const auto& reference : cases) {
    const auto& input = reference.at("input");
    const double spot = input.at("S").get<double>();
    const double strike = input.at("K").get<double>();
    const double time = input.at("T").get<double>();
    const double rd = input.at("rd").get<double>();
    const double rf = input.at("rf").get<double>();
    const double volatility = input.at("sigma").get<double>();
    const auto option = input.at("option").get<std::string>();
    check("Python grid forward", forward(spot, rd, rf, time),
          reference.at("forward").get<double>(), 1e-9);
    const double price = gk_price(spot, strike, time, rd, rf, volatility, option);
    check("Python grid price", price, reference.at("price").get<double>(), 1e-9);
    check("Python grid delta", gk_delta(spot, strike, time, rd, rf, volatility, option),
          reference.at("delta").get<double>(), 1e-9);
    check("Python grid vega", gk_vega(spot, strike, time, rd, rf, volatility),
          reference.at("vega").get<double>(), 1e-9);
    check("Python grid gamma", gk_gamma(spot, strike, time, rd, rf, volatility),
          reference.at("gamma").get<double>(), 1e-9);
    check("Python grid theta", gk_theta(spot, strike, time, rd, rf, volatility, option),
          reference.at("theta").get<double>(), 1e-9);
    check("Python grid rho", gk_rho(spot, strike, time, rd, rf, volatility, option),
          reference.at("rho").get<double>(), 1e-9);
    const double implied = implied_vol(price, spot, strike, time, rd, rf, option);
    if (reference.at("implied_vol").is_null()) {
      if (!std::isnan(implied)) throw std::runtime_error("Python grid IV should be NaN");
    } else {
      check("Python grid implied volatility", implied,
            reference.at("implied_vol").get<double>(), 1e-8);
    }
  }

  check_case(5.4, .5, .2, "call", 5.550560721579165, .3698062347754591,
             .5896322276223411, 1.4343769590976942, .49189881999235036,
             -.423166508771951, 1.4071038971925918, false);
  check_case(5.4, .5, .2, "put", 5.550560721579165, .22694604352378864,
             -.38567768440599154, 1.4343769590976942, .49189881999235036,
             -.14849978498096142, -1.1548027696580718, false);
  check_case(7.0, 2.0, .35, "call", 6.027901580477906, .6837893810966966,
             .43272960873525906, 2.7525975279908237, .13485192670932897,
             -.29757509247841585, 3.3059010121474053, false);
  check_case(3.0, .1, .12, "put", 5.429781824943616, 2.0379570341561496e-57,
             -1.5655867128346343e-55, 4.201802534070844e-54, 1.2007894759004467e-53,
             -2.4743696095827314e-54, -8.47454781964859e-56, true);
  using namespace tradeswift::black_scholes;
  check("zero volatility price", gk_price(5.4, 5.4, .5, .105, .05, 0, "call"),
        .14286019125167002, 1e-12);
  check("zero volatility gamma", gk_gamma(5.4, 5.4, .5, .105, .05, 0), 0, 1e-12);
  check("zero time price", gk_price(5.4, 5.5, 0, .105, .05, .2, "put"),
        .09999999999999964, 1e-12);
  check("non-call option", gk_price(5.4, 5.4, .5, .105, .05, .2, "unexpected"),
        .22694604352378864, 1e-12);
  check("negative volatility delta", gk_delta(5.4, 5.4, .5, .105, .05, -.2, "call"),
        .38567768440599154, 1e-12);
  check("SciPy IV short put", implied_vol(.01, 5.4, 4.8, .1, .105, .05, "put"),
        .24892411058313726, 1e-10);
  check("SciPy IV long call", implied_vol(.7, 5.4, 7, 2, .105, .05, "call"),
        .35588781420743104, 1e-10);
  check("SciPy IV low price", implied_vol(.001, 5.4, 5.8, .08, .105, .05, "call"),
        .11065276788769032, 1e-10);
  check("SciPy IV high price", implied_vol(1, 5.4, 5.4, .5, .105, .05, "call"),
        .63780666778654, 1e-10);
  const double upper_price = gk_price(5.4, 5.4, .5, .105, .05, 5, "call");
  check("upper bracket root", implied_vol(upper_price, 5.4, 5.4, .5, .105, .05, "call"),
        5, 1e-15);
  const double lower_price = gk_price(5.4, forward(5.4, .105, .05, .5), .5,
                                     .105, .05, 1e-4, "call");
  check("lower bracket root", implied_vol(lower_price, 5.4, forward(5.4, .105, .05, .5),
                                          .5, .105, .05, "call"), 1e-4, 1e-15);
  if (!std::isnan(implied_vol(0, 5.4, 5.4, .5, .105, .05, "call"))) {
    std::cerr << "price below intrinsic should produce NaN\n";
    return 1;
  }
  if (!std::isnan(tradeswift::black_scholes::implied_vol(100.0, 5.4, 5.4, .5, .105, .05, "call"))) {
    std::cerr << "unbracketed price should produce NaN\n";
    return 1;
  }
  const auto broadcast = gk_price(
      Array{{2, 1}, {5.4, 5.5}}, Array{{1, 3}, {5.1, 5.4, 5.8}},
      Array{{}, {.5}}, .105, .05, Array{{2, 1}, {.2, .25}});
  if (broadcast.shape != std::vector<std::size_t>{2, 3} || broadcast.values.size() != 6)
    throw std::runtime_error("multidimensional broadcast shape differs");
  const double spots[] = {5.4, 5.5}, strikes[] = {5.1, 5.4, 5.8}, vols[] = {.2, .25};
  for (std::size_t i = 0; i < 2; ++i) for (std::size_t j = 0; j < 3; ++j) {
    check("multidimensional broadcast",
          broadcast.values[i * 3 + j], gk_price(spots[i], strikes[j], .5, .105, .05, vols[i]), 1e-13);
  }
  bool incompatible = false;
  try {
    (void)gk_price(Array{{2}, {5.4, 5.5}}, Array{{3}, {5.1, 5.4, 5.8}},
                   Array{{}, {.5}}, .105, .05, Array{{}, {.2}});
  } catch (const std::invalid_argument&) { incompatible = true; }
  if (!incompatible) throw std::runtime_error("incompatible broadcast shapes were accepted");
  std::cout << "Black-Scholes reference tests passed\n";
}
