#pragma once
#include <filesystem>
#include <string>
#include <vector>
namespace tradeswift::funds {
struct QuantAumPoint { std::string date; double total_aum; };
std::vector<QuantAumPoint> run_quant_aum_csv(const std::filesystem::path& funds_csv,
    const std::filesystem::path& combined_csv, const std::filesystem::path& output_csv,
    const std::filesystem::path& output_json);
}
