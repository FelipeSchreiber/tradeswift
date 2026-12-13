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
std::vector<ReturnPoint> calculate_daily_returns_csv(const std::filesystem::path& input,
                                                     const std::filesystem::path& output);
std::vector<ReturnPoint> calculate_daily_returns_asset(const std::filesystem::path& directory,
                                                       const std::string& asset);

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

struct PriceTick {
  std::string date;
  std::string timestamp;
  std::optional<double> open, high, low, close;
};
struct OhlcBar {
  std::string date;
  std::optional<double> open, high, low, close;
};
std::vector<OhlcBar> aggregate_daily_ohlc(const std::vector<PriceTick>& ticks);
}
