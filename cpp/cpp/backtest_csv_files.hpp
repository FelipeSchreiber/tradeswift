#pragma once

#include "backtest_engine.hpp"

#include <filesystem>

namespace tradeswift::backtest {
std::vector<BacktestPoint> run_csv(const std::filesystem::path& price_csv,const std::filesystem::path& signal_csv);
void write_csv(const std::filesystem::path& output_csv,const std::vector<BacktestPoint>& rows);
}
