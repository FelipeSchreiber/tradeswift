#pragma once
#include <cstddef>
#include <filesystem>

namespace tradeswift::indicators {
std::size_t process_stochastic_csv(const std::filesystem::path& input,
                                  const std::filesystem::path& output,
                                  std::size_t k_window = 14,
                                  std::size_t d_window = 3);
}
