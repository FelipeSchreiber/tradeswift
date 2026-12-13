#pragma once
#include <cstddef>
#include <filesystem>
namespace tradeswift::indicators { std::size_t process_psar_csv(const std::filesystem::path&,const std::filesystem::path&,double step=.02,double max_step=.2); }
