#pragma once
#include <cstddef>
#include <filesystem>
namespace tradeswift::indicators {
std::size_t process_cci_csv(const std::filesystem::path& input,
                            const std::filesystem::path& output,
                            std::size_t window = 20, double threshold = 100);
}
