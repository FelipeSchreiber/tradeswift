#pragma once

#include "fund_index_utils.hpp"

#include <optional>
#include <string>
#include <vector>

namespace tradeswift::funds {
inline constexpr const char* kAsqCnpj = "45.121.833/0001-49";
std::vector<FundNavRow> filter_current_month(const std::vector<FundNavRow>& rows,
                                             const std::string& start_date);
std::vector<FundNavRow> filter_from_date(const std::vector<FundNavRow>& rows,
                                         const std::string& start_date);
std::vector<std::string> add_asq(const std::vector<std::string>& cnpjs);
std::optional<std::string> find_predecessor_date(const std::vector<std::string>& dates,
                                                 const std::string& target_date);
}
