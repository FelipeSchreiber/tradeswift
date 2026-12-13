#pragma once
#include <cstddef>
#include <filesystem>
namespace tradeswift::indicators {
std::size_t process_adx_csv(const std::filesystem::path& input,const std::filesystem::path& output,std::size_t window=14,double threshold=25);
}
