#include "ewma_volatility.hpp"

#include <algorithm>
#include <cmath>
#include <limits>
#include <stdexcept>

namespace tradeswift::indicators {

std::vector<double> ewma_volatility(const std::vector<double>& closes, int span) {
  if (span < 1) throw std::invalid_argument("span must be positive");
  const double alpha = 2.0 / (span + 1.0);
  const double decay = 1.0 - alpha;
  double weight = 0.0, squared_weight = 0.0, weighted_sum = 0.0, weighted_squares = 0.0;
  const double nan = std::numeric_limits<double>::quiet_NaN();
  std::vector<double> volatility(closes.size(), nan);
  for (std::size_t i = 0; i < closes.size(); ++i) {
    double log_return = nan;
    if (i > 0 && !std::isnan(closes[i]) && !std::isnan(closes[i - 1]))
      log_return = std::log(closes[i] / closes[i - 1]);

    weight *= decay;
    squared_weight *= decay * decay;
    weighted_sum *= decay;
    weighted_squares *= decay;
    if (!std::isnan(log_return)) {
      weight += 1.0;
      squared_weight += 1.0;
      weighted_sum += log_return;
      weighted_squares += log_return * log_return;
    }
    if (weight > 0.0) {
      const double denominator = weight - squared_weight / weight;
      if (denominator > 0.0) {
        const double variance =
            (weighted_squares - weighted_sum * weighted_sum / weight) / denominator;
        volatility[i] = std::sqrt(std::max(variance, 0.0));
      }
    }
  }
  return volatility;
}

}  // namespace tradeswift::indicators
