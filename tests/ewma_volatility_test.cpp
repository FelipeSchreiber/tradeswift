#include "../cpp/ewma_volatility.hpp"

#include <cmath>
#include <stdexcept>
#include <vector>

int main() {
  const auto result = tradeswift::indicators::ewma_volatility(
      {100, 102, 101, 104, NAN, 103, 107}, 3);
  const double expected[] = {NAN, NAN, .020969197671552114, .02264796938194503,
                             .02264796938194503, .02264796938194503,
                             .019565457695906507};
  if (result.size() != 7 || !std::isnan(result[0]) || !std::isnan(result[1]))
    throw std::runtime_error("EWMA warm-up behavior differs");
  for (std::size_t i = 2; i < result.size(); ++i)
    if (std::abs(result[i] - expected[i]) > 1e-14)
      throw std::runtime_error("EWMA volatility differs from pandas reference");
  bool rejected = false;
  try { (void)tradeswift::indicators::ewma_volatility({}, 0); }
  catch (const std::invalid_argument&) { rejected = true; }
  if (!rejected) throw std::runtime_error("invalid EWMA span was accepted");
}
