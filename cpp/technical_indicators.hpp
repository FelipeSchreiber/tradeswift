#pragma once

#include <vector>

namespace tradeswift::technical_indicators {

std::vector<double> rsi(const std::vector<double>& close, std::size_t window = 14);
std::vector<int> rsi_signals(const std::vector<double>& rsi,
                             double low_threshold = 30,
                             double high_threshold = 70);

}  // namespace tradeswift::technical_indicators
