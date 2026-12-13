#pragma once

#include <map>
#include <optional>
#include <string>
#include <vector>

namespace tradeswift::cvm {
using Row = std::map<std::string, std::optional<std::string>>;

std::string strip_accents(const std::string& text);
std::string norm_description(const std::string& text);
bool is_equity_description(const std::string& description);
std::optional<std::string> income_statement_item(const std::string& account_code,
                                                 const std::string& description);
std::string quarter_label(int year, int month);
std::vector<Row> current_only(const std::vector<Row>& rows);
std::optional<double> to_reais(const std::optional<std::string>& value,
                               const std::optional<std::string>& currency_scale);
std::vector<Row> keep_latest_filing(const std::vector<Row>& rows,
                                   const std::vector<std::string>& key_columns);
}
