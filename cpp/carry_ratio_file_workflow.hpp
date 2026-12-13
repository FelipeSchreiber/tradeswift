#pragma once
#include <cstddef>
#include <filesystem>
namespace tradeswift::indicators { std::size_t process_carry_ratio_csv(const std::filesystem::path& cdi,const std::filesystem::path& volatility,const std::filesystem::path& output); }
