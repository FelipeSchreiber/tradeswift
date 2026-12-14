#include "fund_type_time_series.hpp"

#include <algorithm>
#include <cmath>
#include <map>
#include <set>
#include <tuple>

namespace tradeswift::funds {
namespace {
std::string month_of(const std::string& date) { return date.substr(0, 7); }
std::string as_of_day_15(const std::string& month) { return month + "-15"; }
bool is_generic(const std::string& type) { return type == "CLASSES - FIF" || type == "CLASSE FIF/FAPI"; }
}

std::vector<FundMonth> collapse_to_fund_months(const std::vector<DailyFundType>& rows) {
  using Key = std::pair<std::string, std::string>;
  std::map<Key, std::pair<std::size_t, DailyFundType>> closing;
  for (std::size_t i=0;i<rows.size();++i) {
    const auto month = month_of(rows[i].date);
    auto& entry = closing[{rows[i].cnpj, month}];
    if (entry.second.date <= rows[i].date) entry = {i, rows[i]};
  }
  std::vector<std::pair<std::size_t, FundMonth>> selected;
  selected.reserve(closing.size());
  for (const auto& [key, indexed] : closing) {
    const auto& row = indexed.second;
    selected.push_back({indexed.first, FundMonth{row.cnpj, key.second, row.corrected_type,
        row.source == "preenchido_proximo", {}}});
  }
  std::stable_sort(selected.begin(), selected.end(), [&](const auto& left, const auto& right) {
    return rows[left.first].date < rows[right.first].date;
  });
  std::vector<FundMonth> result;
  result.reserve(selected.size());
  for (auto& indexed : selected) result.push_back(std::move(indexed.second));
  return result;
}

std::vector<FundMonth> resolve_fund_categories(const std::vector<FundMonth>& months,
                                               const std::vector<FundClassHistory>& history) {
  std::map<std::string, std::vector<FundClassHistory>> by_cnpj;
  for (const auto& row : history) if (!row.start_date.empty()) by_cnpj[row.cnpj].push_back(row);
  for (auto& [cnpj, rows] : by_cnpj) {
    (void)cnpj;
    std::stable_sort(rows.begin(), rows.end(), [](const auto& left, const auto& right) { return left.start_date < right.start_date; });
  }
  std::vector<FundMonth> result = months;
  for (auto& month : result) {
    if (!is_generic(month.category)) continue;
    const auto found = by_cnpj.find(month.cnpj);
    if (found == by_cnpj.end()) continue;
    const auto as_of = as_of_day_15(month.year_month);
    const FundClassHistory* selected = nullptr;
    for (const auto& row : found->second) {
      if (row.start_date > as_of) break;
      selected = &row;
    }
    if (selected && !selected->category.empty() &&
        (selected->end_date.empty() || selected->end_date >= as_of))
      month.category = "RCVM175: " + selected->category;
  }
  return result;
}

FundTypeSeries build_fund_type_series(const std::vector<FundMonth>& months) {
  using CountKey = std::tuple<std::string, std::string, bool>;
  std::map<CountKey, int> counts;
  std::map<std::string, std::set<std::string>> totals, unknown;
  for (const auto& row : months) {
    totals[row.year_month].insert(row.cnpj);
    if (row.category == "DESCONHECIDO") unknown[row.year_month].insert(row.cnpj);
    else ++counts[{row.year_month, row.category, row.inferred}];
  }
  FundTypeSeries result;
  for (const auto& [key, count] : counts)
    result.counts.push_back({std::get<0>(key), std::get<1>(key), std::get<2>(key), count});
  for (const auto& [month, cnpjs] : totals) {
    const auto unknown_it = unknown.find(month);
    const int missing = unknown_it == unknown.end() ? 0 : static_cast<int>(unknown_it->second.size());
    const int total = static_cast<int>(cnpjs.size());
    const double percentage = total == 0 ? std::nan("") : std::nearbyint(static_cast<double>(missing) / total * 10000.0) / 100.0;
    result.unknown_percentage.push_back({month, percentage, missing, total});
  }
  return result;
}
}
