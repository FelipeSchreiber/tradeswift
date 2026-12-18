#pragma once
#include <filesystem>
#include <cstdint>
#include <optional>
#include <string>
#include <vector>
namespace tradeswift::etl {
struct SimulatedPriceRow { std::string date; double close; std::optional<double> log_return; };
struct SimulatedPriceAsset { std::string suffix; double mu,sigma; std::uint32_t seed; };
std::vector<SimulatedPriceRow> generate_simulated_prices(double mu,double sigma,std::uint32_t seed,
    const std::string& start_date="2010-01-01",const std::string& end_date="2023-12-31");
std::filesystem::path generate_and_save_simulated_prices(const std::filesystem::path& output_dir,
    const std::string& suffix,double mu,double sigma,std::uint32_t seed);
std::vector<std::filesystem::path> generate_default_simulated_price_set(const std::filesystem::path& output_dir);
}
