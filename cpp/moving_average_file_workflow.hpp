#pragma once
#include <cstddef>
#include <filesystem>
namespace tradeswift::indicators {
std::size_t process_moving_average_csv(const std::filesystem::path& input,
                                       const std::filesystem::path& output,
                                       std::size_t fast_short=5,std::size_t slow_short=21,
                                       std::size_t fast_long=50,std::size_t slow_long=200);
}
