#pragma once

#include <filesystem>
#include <string>
#include <vector>

namespace tradeswift::funds {
bool modified_today(const std::filesystem::path& path);
struct IndustryCountPoint { std::string date; long long active_funds; };
std::vector<IndustryCountPoint> build_fund_industry_series(const std::filesystem::path& registry_csv);
bool update_fund_industry_series_if_stale(const std::filesystem::path& registry_csv,
                                          const std::filesystem::path& output_csv);
}
