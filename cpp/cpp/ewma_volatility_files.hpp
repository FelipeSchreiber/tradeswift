#pragma once
#include <filesystem>
#include <optional>
#include <string>
#include <vector>
namespace tradeswift::indicators {
struct VolatilityPoint { std::string date; std::optional<double> close,volatility; };
std::vector<VolatilityPoint> ewma_volatility_csv(const std::filesystem::path& input,
    const std::filesystem::path& output,int span=30);
std::vector<VolatilityPoint> ewma_volatility_asset(const std::filesystem::path& price_dir,
    const std::filesystem::path& signal_dir,const std::string& asset,int span=30);
}
