#pragma once

#include "forecast_consensus.hpp"

#include <filesystem>
#include <string>
#include <vector>

namespace tradeswift::forecast {
struct RocCurve {
  std::vector<double> false_positive_rate, true_positive_rate;
  double area;
};
RocCurve roc_curve(const std::vector<std::pair<double, bool>> &observations);
struct Flag {
  std::string date;
  int anomaly;
};
struct Summary {
  std::string date;
  int di, ibov, usdbrl, total;
};
std::vector<Flag> compare(const std::vector<Prediction> &predictions,
                          const std::vector<Prediction> &returns);
std::vector<Summary>
run_anomalies(const std::filesystem::path &forecast_directory,
              const std::filesystem::path &price_directory);
} // namespace tradeswift::forecast
