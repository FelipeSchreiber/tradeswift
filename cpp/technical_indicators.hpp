#pragma once

#include <vector>
#include <map>

namespace tradeswift::technical_indicators {

struct Band { std::vector<double> upper, lower; };
struct BollingerResult {
  std::vector<double> middle, rolling_std, upper, lower, bb_signal;
  std::map<double,Band> bands;
};
struct MovingAverageResult { std::vector<double> fast, slow, difference; };

std::vector<double> rsi(const std::vector<double>& close, std::size_t window = 14);
std::vector<int> rsi_signals(const std::vector<double>& rsi,
                             double low_threshold = 30,
                             double high_threshold = 70);
BollingerResult bollinger(const std::vector<double>& close, std::size_t window = 20,
                          double num_std = 2);
std::vector<int> bollinger_signals(const std::vector<double>& close,
                                   const std::vector<double>& upper,
                                   const std::vector<double>& lower);
MovingAverageResult moving_average(const std::vector<double>& close,
                                   std::size_t fast_window, std::size_t slow_window);
std::vector<int> moving_average_signals(std::size_t size);

}  // namespace tradeswift::technical_indicators
