#pragma once
#include "daily_returns.hpp"
#include <filesystem>
#include <vector>
namespace tradeswift::etl {
std::vector<OhlcBar> aggregate_daily_ohlc_csv(const std::filesystem::path& input,
                                             const std::filesystem::path& output);
}
