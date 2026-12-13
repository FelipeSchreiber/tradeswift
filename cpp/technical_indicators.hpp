#pragma once

#include <vector>
#include <map>
#include <string>

namespace tradeswift::technical_indicators {

struct Band { std::vector<double> upper, lower; };
struct BollingerResult {
  std::vector<double> middle, rolling_std, upper, lower, bb_signal;
  std::map<double,Band> bands;
};
struct MovingAverageResult { std::vector<double> fast, slow, difference; };
struct MacdResult { std::vector<double> fast_ema, slow_ema, line, signal_line, histogram; };
struct StochasticResult { std::vector<double> percent_k, percent_d, stochastic_signal; };
struct CciResult { std::vector<double> typical_price, cci; };
struct AdxResult { std::vector<double> plus_di, minus_di, adx, signal; };
struct PsarResult { std::vector<double> psar, signal; std::vector<int> trend; };
struct IchimokuResult {
  std::vector<double> tenkan, kijun, senkou_a, senkou_b, chikou, s1, s2, s3, score;
};
struct CarryResult { std::vector<double> indicator, signal; };
struct TrendStrengthResult {
  std::vector<std::string> columns;
  std::vector<std::vector<double>> values;
};
std::vector<int> create_signal_column(const std::vector<double>& values,
                                      double threshold,
                                      double distance_to_zero = 0.0);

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
MacdResult macd(const std::vector<double>& close, std::size_t short_window = 12,
                std::size_t long_window = 26, std::size_t signal_window = 9);
std::vector<int> macd_signals(const std::vector<double>& histogram);
StochasticResult stochastic(const std::vector<double>& high, const std::vector<double>& low,
                            const std::vector<double>& close, std::size_t k_window = 14,
                            std::size_t d_window = 3);
std::vector<int> stochastic_signals(const std::vector<double>& percent_k,
                                    const std::vector<double>& percent_d);
CciResult cci(const std::vector<double>& high, const std::vector<double>& low,
              const std::vector<double>& close, std::size_t window = 20);
std::vector<int> cci_signals(const std::vector<double>& cci, double threshold = 100);
AdxResult adx(const std::vector<double>& high, const std::vector<double>& low,
              const std::vector<double>& close, std::size_t window = 14);
std::vector<int> adx_signals(const std::vector<double>& plus_di,
                             const std::vector<double>& minus_di,
                             const std::vector<double>& adx_signal,
                             double threshold = 25);
PsarResult parabolic_sar(const std::vector<double>& high, const std::vector<double>& low,
                         const std::vector<double>& close, double step = .02,
                         double max_step = .2);
std::vector<int> psar_signals(const std::vector<double>& close,
                              const std::vector<double>& psar);
IchimokuResult ichimoku(const std::vector<double>& high, const std::vector<double>& low,
                        const std::vector<double>& close);
std::vector<int> ichimoku_signals(const std::vector<double>& close,
                                  const std::vector<double>& senkou_a,
                                  const std::vector<double>& senkou_b);
CarryResult carry_signal(const std::vector<double>& cdi,
                         const std::vector<double>& volatility);
TrendStrengthResult trend_strength(const std::vector<std::vector<double>>& close_prices,
                                   const std::vector<std::string>& columns,
                                   std::size_t window);
std::vector<double> moving_mode(const std::vector<double>& values,
                                std::size_t window);
std::vector<double> ewma_correlation(const std::vector<double>& close1,
                                     const std::vector<double>& close2,
                                     int span = 33);
std::vector<std::vector<std::vector<double>>> ewma_covariance_sequence(
    const std::vector<std::vector<double>>& returns, double lambda = .94);
std::vector<std::vector<double>> covariance_to_correlation(
    const std::vector<std::vector<double>>& covariance);
std::vector<std::vector<double>> ewma_variance_covariance(
    const std::vector<std::vector<double>>& observations, std::size_t span);

}  // namespace tradeswift::technical_indicators
