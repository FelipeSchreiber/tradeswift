#pragma once

#include "balance_sheet_processor.hpp"
#include "income_statement_processor.hpp"

#include <filesystem>
#include <vector>

namespace tradeswift::cvm {
std::vector<BalanceRow> load_balance_sheets(const std::filesystem::path& raw_root);
std::vector<IncomeRow> load_income_statements(const std::filesystem::path& raw_root);
void write_balance_sheets(const std::filesystem::path& output_dir, const std::vector<BalanceRow>& rows);
void write_income_statements(const std::filesystem::path& output_dir, const std::vector<IncomeRow>& rows);
}
