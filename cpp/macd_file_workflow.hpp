#pragma once
#include <filesystem>
#include <cstddef>

namespace tradeswift::indicators {
std::size_t process_macd_csv(const std::filesystem::path& input,
                             const std::filesystem::path& output,
                             std::size_t short_window = 12,
                             std::size_t long_window = 26,
                             std::size_t signal_window = 9);
}
