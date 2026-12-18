#include "../cpp/smile_interpolation.hpp"
#include "../third_party/nlohmann/json.hpp"

#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <fstream>
#include <iostream>
#include <limits>
#include <stdexcept>
#include <string>
#include <vector>

namespace {
using tradeswift::smile_interpolation::Smile;

void check(const std::string& label, double actual, double expected, double tolerance = 2e-10) {
  if (!std::isfinite(actual) || std::abs(actual - expected) > tolerance * std::max(1.0, std::abs(expected))) {
    std::cerr << label << ": expected " << expected << ", got " << actual << '\n';
    std::exit(1);
  }
}

template <typename F>
void rejects(const char* label, F fn) {
  try { fn(); }
  catch (const std::invalid_argument&) { return; }
  std::cerr << label << ": expected invalid_argument\n";
  std::exit(1);
}
}

int main() {
  std::ifstream input("tests/fixtures/interpolation-reference.json");
  if (!input) throw std::runtime_error("interpolation fixture not found");
  nlohmann::json cases;
  input >> cases;
  if (!cases.is_array() || cases.size() != 25)
    throw std::runtime_error("unexpected interpolation fixture");
  for (const auto& test : cases) {
    const auto k = test.at("k").get<std::vector<double>>();
    const auto iv = test.at("iv").get<std::vector<double>>();
    const auto queries = test.at("query").get<std::vector<double>>();
    for (const std::string method : {"linear", "spline", "poly"}) {
      const Smile curve(k, iv, method);
      const auto& reference = test.at("methods").at(method);
      for (std::size_t i = 0; i < queries.size(); ++i)
        check(method, curve(queries[i]), reference.at("values").at(i).get<double>());
      if (method != "poly")
        for (std::size_t i = 0; i < k.size(); ++i)
          check(method + " knot", curve(k[i]), iv[i]);
      if (method == "poly") {
        const auto params = curve.params().value();
        check("c2", params.c2, reference["params"]["c2"].get<double>());
        check("c1", params.c1, reference["params"]["c1"].get<double>());
        check("c0", params.c0, reference["params"]["c0"].get<double>());
      } else if (curve.params()) {
        throw std::runtime_error("unexpected parameters");
      }
    }
  }
  const Smile single({1}, {.2}, "linear");
  check("single point", single(-100), .2);
  const Smile flat({0, 1}, {.2, .4}, "linear");
  check("left flat extrapolation", flat(-std::numeric_limits<double>::infinity()), .2);
  check("right flat extrapolation", flat(std::numeric_limits<double>::infinity()), .4);
  const Smile line({1, 3}, {.2, .4}, "spline");
  check("two point spline extrapolation", line(5), .6);
  check("two point spline interpolation", line(2), .3);
  const Smile quadratic({2, -1, 0, 1, 1}, {9, 0, 1, 4, 4}, "poly");
  check("unordered duplicate quadratic", quadratic(3), 16);
  check("quadratic coefficient", quadratic.params()->c2, 1);
  if (!std::isnan(line(std::numeric_limits<double>::quiet_NaN())))
    throw std::runtime_error("NaN query not propagated");
  rejects("unknown", [] { Smile({0, 1}, {.2, .3}, "unknown"); });
  rejects("unsupported SVI", [] { Smile({0, 1}, {.2, .3}, "svi"); });
  rejects("unsupported SABR", [] { Smile({0, 1}, {.2, .3}, "sabr"); });
  rejects("empty", [] { Smile({}, {}, "linear"); });
  rejects("mismatched", [] { Smile({0, 1}, {.2}, "linear"); });
  rejects("unordered", [] { Smile({1, 0}, {.2, .3}, "linear"); });
  rejects("duplicate", [] { Smile({0, 0}, {.2, .3}, "spline"); });
  rejects("one spline point", [] { Smile({0}, {.2}, "spline"); });
  rejects("two polynomial points", [] { Smile({0, 1}, {.2, .3}, "poly"); });
  rejects("rank deficient polynomial", [] { Smile({0, 0, 1}, {.2, .3, .4}, "poly"); });
  rejects("nonfinite", [] { Smile({0, 1}, {.2, std::numeric_limits<double>::infinity()}, "linear"); });
  std::cout << "Smile interpolation: " << cases.size() << " SciPy/NumPy reference cases passed\n";
}
