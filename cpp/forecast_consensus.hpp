#pragma once

#include <filesystem>
#include <optional>
#include <string>
#include <vector>

namespace tradeswift::forecast {
struct Prediction { std::string date; std::optional<double> value; };
struct NumericRow { std::string date; std::vector<std::optional<double>> values; int non_numeric_count = 0; };
struct Consensus { std::string date; int count; double sum; std::optional<int> signal; };
std::vector<Consensus> combine(const std::vector<Prediction>& di,
                               const std::vector<Prediction>& ibov,
                               const std::vector<Prediction>& usdbrl);
std::vector<Consensus> combine_numeric(const std::vector<std::vector<NumericRow>>& assets);
std::vector<Consensus> run_csv(const std::filesystem::path& di,
                               const std::filesystem::path& ibov,
                               const std::filesystem::path& usdbrl,
                               const std::filesystem::path& output,
                               const std::filesystem::path& history = {});
}
