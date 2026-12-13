#pragma once
#include <filesystem>
#include <cstddef>

namespace tradeswift::indicators {
std::size_t process_bollinger_csv(const std::filesystem::path& input,
                                  const std::filesystem::path& output,
                                  std::size_t window = 20,
                                  double num_std = 2);
}
