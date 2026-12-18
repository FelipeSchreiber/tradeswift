#pragma once

#include <filesystem>
#include <map>
#include <set>
#include <string>
#include <utility>
#include <vector>

namespace tradeswift::funds {
inline constexpr double kConcentrationThreshold = 90.0;
struct FundPositionTotal {
  std::string destination;
  double value;
};
struct FundRole {
  std::string cnpj;
  bool has_cda_position;
  bool has_top_percentage;
  double top_percentage;
  std::string top_destination;
  bool feeder;
  bool master;
  std::string label;
};
using FundPositions =
    std::vector<std::pair<std::string, std::vector<FundPositionTotal>>>;
std::map<std::pair<std::string, std::string>, double>
load_monthly_cotas_totals(const std::filesystem::path &directory);
std::set<std::string> load_fund_universe(const std::filesystem::path &input);
FundPositions aggregate_cotas_positions(const std::filesystem::path &directory,
                                        const std::set<std::string> &universe);
std::size_t classify_fund_roles(const std::filesystem::path &funds,
                                const std::filesystem::path &directory,
                                const std::filesystem::path &output);
std::vector<FundRole> build_role_table(std::vector<std::string> universe,
                                       const FundPositions &positions);
} // namespace tradeswift::funds
