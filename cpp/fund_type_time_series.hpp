#pragma once

#include <map>
#include <string>
#include <vector>

namespace tradeswift::funds {
struct DailyFundType {
  std::string cnpj, date, corrected_type, source;
};
struct FundMonth {
  std::string cnpj, year_month, category;
  bool inferred;
  std::map<std::string, std::string> extras;
};
struct FundClassHistory {
  std::string cnpj, category, start_date, end_date;
};
struct FundCategoryCount {
  std::string year_month, category;
  bool inferred;
  int fund_count;
};
struct UnknownFundPercentage {
  std::string year_month;
  double percentage;
  int unknown_count, total_count;
};
struct FundTypeSeries {
  std::vector<FundCategoryCount> counts;
  std::vector<UnknownFundPercentage> unknown_percentage;
};

std::vector<FundMonth> collapse_to_fund_months(const std::vector<DailyFundType>& rows);
std::vector<FundMonth> resolve_fund_categories(const std::vector<FundMonth>& months,
                                               const std::vector<FundClassHistory>& history);
FundTypeSeries build_fund_type_series(const std::vector<FundMonth>& months);
}
