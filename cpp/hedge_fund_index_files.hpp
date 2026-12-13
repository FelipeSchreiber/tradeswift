#pragma once
#include "hedge_fund_index.hpp"
#include <filesystem>
#include <vector>
namespace tradeswift::funds {
std::vector<EquityPoint> run_hedge_fund_index_csv(const std::filesystem::path& nav_csv,
                                                  const std::filesystem::path& output_csv);
}
