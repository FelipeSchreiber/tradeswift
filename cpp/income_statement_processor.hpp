#pragma once

#include <string>
#include <vector>

namespace tradeswift::cvm {
struct IncomeInput {
  std::string cnpj, refer_date, version, company_name, cvm_code, currency_scale, order,
      start_date, end_date, account_code, account_description, value, statement, scope;
};
struct IncomeRow {
  std::string cnpj, cvm_code, company_name, scope, start_date, end_date, quarter, item,
      account_code, account_description;
  double ytd;
  bool has_ltm;
  double ltm;
};
std::vector<IncomeRow> build_income_statement(const std::vector<IncomeInput>& rows);
}
