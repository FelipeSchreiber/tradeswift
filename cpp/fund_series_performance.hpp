#pragma once

#include <optional>
#include <string>
#include <vector>

namespace tradeswift::funds {
struct FundObservation {
  std::string cnpj, date, fund_name;
  std::optional<double> quota;
};
struct IndexedFundObservation {
  FundObservation observation;
  std::optional<double> same_base_quota;
};
struct ComparedFund {
  std::string cnpj, date, fund_name;
  std::optional<double> percentage_change, same_base_quota;
};
std::vector<IndexedFundObservation> make_same_base_index(
    const std::vector<FundObservation>& rows,
    const std::optional<std::string>& base_date = std::nullopt,
    bool remove_before_base_date = true, bool base_100 = true);
std::vector<ComparedFund> return_funds_compared(const std::vector<FundObservation>& database,
                                                const std::vector<std::string>& cnpjs);
}
