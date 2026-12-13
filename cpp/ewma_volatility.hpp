#pragma once

#include <vector>

namespace tradeswift::indicators {

// Pandas ewm(span).var().sqrt() applied to log returns of closing prices.
std::vector<double> ewma_volatility(const std::vector<double>& closes, int span = 30);

}  // namespace tradeswift::indicators
