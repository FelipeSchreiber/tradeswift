#pragma once
#include <cstddef>
#include <filesystem>
namespace tradeswift::indicators { std::size_t process_ewma_correlation_csv(const std::filesystem::path& left,const std::filesystem::path& right,const std::filesystem::path& output,int span=33); }
