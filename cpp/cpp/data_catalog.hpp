#pragma once

#include "evaluation.hpp"

#include <string>
#include <string_view>
#include <chrono>
#include <cstdint>
#include <optional>
#include <vector>

namespace tradeswift {
struct BinanceKline {
  std::string symbol, interval;
  std::int64_t open_time_ms{};
  double open{}, high{}, low{}, close{}, volume{};
  std::int64_t close_time_ms{};
  double quote_volume{};
  std::int64_t trades{};
  double taker_buy_base{}, taker_buy_quote{};
};
struct BinanceKlinesRequest {
  std::string symbol = "BTCUSDT", interval = "1d";
  std::optional<std::string> start, end;
  std::optional<std::int64_t> start_time_ms, end_time_ms;
  std::optional<std::int64_t> limit = 1000;
  std::chrono::milliseconds pause{200};
  std::string api_base;
};
std::vector<BinanceKline> fetch_binance_klines(const BinanceKlinesRequest& request);
bool is_data_catalog_path(std::string_view path);
EvaluationResponse data_catalog_route(const std::string& method,
                                      std::string_view path,
                                      std::string_view query,
                                      const std::string& body);
}
