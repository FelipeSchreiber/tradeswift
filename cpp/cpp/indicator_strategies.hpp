#pragma once
#include "strategy_portfolio.hpp"
#include <filesystem>

namespace tradeswift::indicators {
Strategy build_strategy(const std::string& asset, const std::string& indicator,
                        const std::filesystem::path& prices, const std::filesystem::path& output);
std::vector<Strategy> build_all(const std::string& asset, const std::filesystem::path& prices,
                                const std::filesystem::path& output);
}
