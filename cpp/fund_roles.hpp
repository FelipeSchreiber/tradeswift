#pragma once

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
std::vector<FundRole> build_role_table(
    std::vector<std::string> universe,
    const std::vector<std::pair<std::string, std::vector<FundPositionTotal>>>& positions);
}
