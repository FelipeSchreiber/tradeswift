#include "backtest_engine.hpp"

#include <cmath>
#include <optional>
#include <unordered_map>

namespace tradeswift::backtest {

std::vector<BacktestPoint> run(const std::vector<PricePoint>& prices,
                               const std::vector<SignalPoint>& signals) {
  std::unordered_map<std::string, double> signal_by_date;
  for (const auto& point : signals) signal_by_date[point.date] = point.signal;

  std::vector<BacktestPoint> result;
  std::optional<double> previous_close;
  std::optional<double> previous_signal;
  double equity = 1.0;
  for (const auto& price : prices) {
    std::optional<double> effective_close = std::isfinite(price.close)
                                                ? std::optional<double>(price.close)
                                                : previous_close;
    std::optional<double> market_return;
    if (previous_close && effective_close)
      market_return = *effective_close / *previous_close - 1.0;

    if (market_return && !std::isnan(*market_return) && previous_signal && std::isfinite(*previous_signal)) {
      const double strategy_return = *market_return * *previous_signal;
      if(!std::isnan(strategy_return)){equity *= 1.0 + strategy_return;result.push_back({price.date, price.close, *previous_signal, *market_return,strategy_return, equity});}
    }

    previous_close = effective_close;
    const auto signal = signal_by_date.find(price.date);
    previous_signal = signal == signal_by_date.end()
                          ? std::nullopt
                          : std::optional<double>(signal->second);
  }
  return result;
}

std::vector<BacktestPoint> run_joined(const std::vector<JoinedPoint>& rows) {
  std::vector<BacktestPoint> result;
  std::optional<double> previous_close,previous_signal;double equity=1.0;
  for(const auto& row:rows){const auto close=std::isfinite(row.close)?std::optional<double>(row.close):previous_close;std::optional<double> market_return;if(previous_close&&close)market_return=*close/ *previous_close-1.0;
    if(market_return&&!std::isnan(*market_return)&&previous_signal&&std::isfinite(*previous_signal)){const double strategy_return=*market_return* *previous_signal;if(!std::isnan(strategy_return)){equity*=1.0+strategy_return;result.push_back({row.date,row.close,*previous_signal,*market_return,strategy_return,equity});}}
    previous_close=close;previous_signal=row.has_signal?std::optional<double>(row.signal):std::nullopt;
  }
  return result;
}

}  // namespace tradeswift::backtest
