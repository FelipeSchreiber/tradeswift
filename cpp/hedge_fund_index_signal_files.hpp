#pragma once
#include <filesystem>
#include <cstddef>
namespace tradeswift::funds {
std::size_t run_hedge_fund_index_signal_csv(const std::filesystem::path& cdi_csv,
    const std::filesystem::path& index_csv, const std::filesystem::path& raw_output,
    const std::filesystem::path& smoothed_output, std::size_t window = 63);
}
