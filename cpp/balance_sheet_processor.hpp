#pragma once

#include <string>
#include <vector>

namespace tradeswift::cvm {
struct BalanceInput {
  std::string cnpj, refer_date, version, company_name, cvm_code, currency_scale, order, end_date,
      account_code, account_description, value, standardized, side, scope;
};
struct BalanceRow {
  std::string cnpj, cvm_code, company_name, scope, side, end_date, quarter,
      account_code, account_description;
  int level;
  bool equity;
  double value;
};
struct CompanySummary {
  std::string cvm_code, cnpj, company_name;
  int period_count;
  std::string first_period, last_period, scopes;
};
std::vector<BalanceRow> build_balance_sheet(const std::vector<BalanceInput>& rows);
std::vector<CompanySummary> balance_sheet_companies_index(const std::vector<BalanceRow>& rows);
}
