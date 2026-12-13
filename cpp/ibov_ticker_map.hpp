#pragma once
#include <filesystem>
namespace tradeswift {
std::filesystem::path build_ibov_ticker_map(const std::filesystem::path& ibov_dir,
                                            const std::filesystem::path& fca_dir,
                                            const std::filesystem::path& overrides);
}
