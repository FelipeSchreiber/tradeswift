#pragma once

#include <map>
#include <optional>
#include <string>
#include <vector>

namespace tradeswift::funds {
inline constexpr int kDefaultGapThresholdDays = 90;
inline constexpr const char* kUnknownFundType = "DESCONHECIDO";

struct FundObservation {
  std::string cnpj;
  std::string date;
  std::optional<std::string> original_type;
};
struct FundTypeResult {
  std::string cnpj;
  std::string date;
  std::optional<std::string> original_type;
  std::string corrected_type;
  std::string source;
};

std::string normalize_cnpj(const std::string& cnpj);
std::vector<FundTypeResult> backfill_fund_types(const std::vector<FundObservation>& rows,
                                                int gap_threshold_days = kDefaultGapThresholdDays);
std::vector<FundTypeResult> apply_structural_register(
    const std::vector<FundTypeResult>& rows, const std::map<std::string, std::string>& register_types);
}
