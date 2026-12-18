#pragma once

#include <optional>
#include <set>
#include <string>
#include <vector>

namespace tradeswift::funds {
struct QuotaRow { std::string cnpj, date; std::optional<double> quota, aum; };
struct FundNavRow {
  std::string cnpj;
  int id;
  std::optional<int> master_reference;
  bool quant_fund;
  std::string date;
  std::optional<double> quota, aum;
};
struct IndexPoint { std::string date; double percentage_change, same_base_index; };

std::vector<IndexPoint> generate_weighted_index(const std::vector<QuotaRow>& rows,
                                                const std::string& start_day,
                                                const std::set<std::string>& cnpjs = {},
                                                bool equal_risk = false);
std::vector<FundNavRow> master_adjusted_rows(const std::vector<FundNavRow>& rows);
std::vector<IndexPoint> quant_feeder_index(const std::vector<FundNavRow>& rows,
                                           const std::string& baseline_date);
std::vector<IndexPoint> quant_master_index(const std::vector<FundNavRow>& rows,
                                           const std::string& baseline_date);
}
