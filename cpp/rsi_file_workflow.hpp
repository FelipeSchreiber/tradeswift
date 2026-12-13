#pragma once
#include <filesystem>
#include <cstddef>

namespace tradeswift::indicators {
std::size_t process_rsi_csv(const std::filesystem::path& input,
                            const std::filesystem::path& output,
                            std::size_t window = 14,
                            double low_threshold = 30,
                            double high_threshold = 70);
}
