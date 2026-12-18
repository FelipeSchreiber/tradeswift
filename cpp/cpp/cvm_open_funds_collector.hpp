#pragma once

#include <filesystem>
#include <string>
#include <vector>

namespace tradeswift::cvm {
struct OpenFundArchive { std::string url, filename; bool monthly; };
bool is_brazil_business_day(const std::string& date);
std::string two_brazil_business_days_ago(const std::string& date);
std::vector<OpenFundArchive> plan_open_fund_archives(int first_year, const std::string& today);
std::vector<bool> download_open_fund_data(int first_year, const std::string& today,
                                          const std::filesystem::path& extract_dir);
}
