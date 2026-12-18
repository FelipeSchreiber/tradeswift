#pragma once
#include "hedge_fund_index.hpp"
#include <filesystem>
#include <unordered_map>
#include <string>
#include <vector>
namespace tradeswift::funds {
struct RegistryFund { bool has_liquidation; std::string liquidation; };
std::unordered_map<std::string,RegistryFund> eligible_quant_funds(
    const std::filesystem::path& registry_csv, bool di_only);

struct QuantHedgeFundIndexResult { std::size_t fund_rows, index_rows; };
QuantHedgeFundIndexResult run_quant_hedge_fund_index_csv(
    const std::filesystem::path& registry_csv, const std::filesystem::path& combined_csv,
    const std::filesystem::path& fund_returns_csv, const std::filesystem::path& index_csv);
}
