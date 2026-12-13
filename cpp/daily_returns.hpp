#pragma once

#include <optional>
#include <filesystem>
#include <string>
#include <vector>
#include <map>

namespace tradeswift::etl {
struct PricePoint {
  std::string date;
  std::optional<double> close;
};
struct ReturnPoint {
  std::string date;
  double value;
};

std::vector<ReturnPoint> calculate_daily_returns(const std::vector<PricePoint>& prices);

struct PolicySignalFiles {
  std::filesystem::path copom;
  std::filesystem::path fomc;
};
PolicySignalFiles split_policy_signals(const std::filesystem::path& input,
                                       const std::filesystem::path& output_directory);

struct DifferenceRow {
  std::string date;
  std::map<std::string, std::optional<double>> values;
};
std::vector<DifferenceRow> first_difference(
    const std::vector<DifferenceRow>& rows, const std::vector<std::string>& columns);
}
