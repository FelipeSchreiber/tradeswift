#include "tp_fundo_backfill.hpp"

#include <algorithm>
#include <cctype>
#include <climits>
#include <stdexcept>

namespace tradeswift::funds {
namespace {
long long day_number(const std::string& date) {
  if (date.size() < 10 || date[4] != '-' || date[7] != '-') throw std::invalid_argument("dates must use YYYY-MM-DD");
  int y = std::stoi(date.substr(0, 4));
  const unsigned m = static_cast<unsigned>(std::stoi(date.substr(5, 2)));
  const unsigned d = static_cast<unsigned>(std::stoi(date.substr(8, 2)));
  y -= m <= 2;
  const int era = (y >= 0 ? y : y - 399) / 400;
  const unsigned yoe = static_cast<unsigned>(y - era * 400);
  const unsigned adjusted_month = m > 2 ? m - 3 : m + 9;
  const unsigned doy = (153 * adjusted_month + 2) / 5 + d - 1;
  const unsigned doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
  return static_cast<long long>(era) * 146097 + doe;
}
}

std::string normalize_cnpj(const std::string& cnpj) {
  std::string digits;
  for (unsigned char c : cnpj) if (std::isdigit(c)) digits.push_back(static_cast<char>(c));
  if (digits.size() < 14) digits.insert(0, 14 - digits.size(), '0');
  return digits;
}

std::vector<FundTypeResult> backfill_fund_types(const std::vector<FundObservation>& input,
                                                int gap_threshold_days) {
  if (gap_threshold_days < 0) throw std::invalid_argument("gap threshold must be non-negative");
  std::vector<FundObservation> rows = input;
  std::stable_sort(rows.begin(), rows.end(), [](const auto& left, const auto& right) {
    if (left.cnpj != right.cnpj) return left.cnpj < right.cnpj;
    return left.date < right.date;
  });
  std::vector<FundTypeResult> result;
  result.reserve(rows.size());
  std::size_t begin = 0;
  while (begin < rows.size()) {
    std::size_t end = begin + 1;
    while (end < rows.size() && rows[end].cnpj == rows[begin].cnpj) ++end;
    std::vector<long long> days(end - begin);
    std::vector<int> previous(end - begin, -1), next(end - begin, -1);
    for (std::size_t i=begin;i<end;++i) days[i-begin] = day_number(rows[i].date);
    int nearest = -1;
    for (std::size_t i=begin;i<end;++i) {
      if (rows[i].original_type) nearest = static_cast<int>(i);
      previous[i-begin] = nearest;
    }
    nearest = -1;
    for (std::size_t i=end;i-- > begin;) {
      if (rows[i].original_type) nearest = static_cast<int>(i);
      next[i-begin] = nearest;
    }
    for (std::size_t i=begin;i<end;++i) {
      const auto& row = rows[i];
      if (row.original_type) {
        result.push_back({row.cnpj, row.date, row.original_type, *row.original_type, "original"});
        continue;
      }
      const int before = previous[i-begin], after = next[i-begin];
      const long long before_gap = before < 0 ? LLONG_MAX : days[i-begin] - day_number(rows[static_cast<std::size_t>(before)].date);
      const long long after_gap = after < 0 ? LLONG_MAX : day_number(rows[static_cast<std::size_t>(after)].date) - days[i-begin];
      const bool use_before = before >= 0 && before_gap <= after_gap && before_gap <= gap_threshold_days;
      const bool use_after = !use_before && after >= 0 && after_gap <= gap_threshold_days;
      if (use_before) result.push_back({row.cnpj,row.date,std::nullopt,*rows[static_cast<std::size_t>(before)].original_type,"preenchido_proximo"});
      else if (use_after) result.push_back({row.cnpj,row.date,std::nullopt,*rows[static_cast<std::size_t>(after)].original_type,"preenchido_proximo"});
      else result.push_back({row.cnpj,row.date,std::nullopt,kUnknownFundType,"desconhecido"});
    }
    begin = end;
  }
  return result;
}

std::vector<FundTypeResult> apply_structural_register(
    const std::vector<FundTypeResult>& rows, const std::map<std::string, std::string>& register_types) {
  std::vector<FundTypeResult> result = rows;
  for (auto& row : result) {
    if (row.source != "desconhecido") continue;
    const auto found = register_types.find(normalize_cnpj(row.cnpj));
    if (found != register_types.end() && found->second != "FI") {
      row.corrected_type = found->second;
      row.source = "cadastro_estrutural";
    }
  }
  return result;
}
}
