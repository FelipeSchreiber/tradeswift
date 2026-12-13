#pragma once

#include "forecast_consensus.hpp"

#include <filesystem>
#include <string>
#include <vector>

namespace tradeswift::forecast {
struct Flag { std::string date; int anomaly; };
struct Summary { std::string date; int di, ibov, usdbrl, total; };
std::vector<Flag> compare(const std::vector<Prediction>& predictions,
                          const std::vector<Prediction>& returns);
std::vector<Summary> run_anomalies(const std::filesystem::path& forecast_directory,
                                   const std::filesystem::path& price_directory);
}
