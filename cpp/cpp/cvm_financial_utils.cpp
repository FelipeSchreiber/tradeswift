#include "cvm_financial_utils.hpp"

#include <algorithm>
#include <array>
#include <cctype>
#include <cmath>
#include <cstdlib>
#include <map>
#include <stdexcept>
#include <tuple>

namespace tradeswift::cvm {
namespace {
std::string replace_all(std::string text, const std::string& from, const std::string& to) {
  std::size_t at = 0;
  while ((at = text.find(from, at)) != std::string::npos) {
    text.replace(at, from.size(), to);
    at += to.size();
  }
  return text;
}
std::string value(const Row& row, const std::string& column) {
  const auto it = row.find(column);
  return it == row.end() || !it->second ? "" : *it->second;
}
std::string upper_ascii(std::string text) {
  std::transform(text.begin(), text.end(), text.begin(), [](unsigned char c) { return static_cast<char>(std::toupper(c)); });
  return text;
}
std::optional<double> number(const std::optional<std::string>& value) {
  if (!value) return std::nullopt;
  char* end = nullptr;
  const double parsed = std::strtod(value->c_str(), &end);
  if (end == value->c_str() || *end != '\0') return std::nullopt;
  return parsed;
}
std::string valid_date_key(const std::string& date) {
  if (date.size() < 10 || date[4] != '-' || date[7] != '-') return "\xff";
  for (std::size_t i : {0U,1U,2U,3U,5U,6U,8U,9U}) if (!std::isdigit(static_cast<unsigned char>(date[i]))) return "\xff";
  return date;
}
double version_value(const std::string& text) {
  char* end = nullptr;
  const double parsed = std::strtod(text.c_str(), &end);
  return end == text.c_str() || *end != '\0' || std::isnan(parsed) ? 1.0 : parsed;
}
}

std::string strip_accents(const std::string& text) {
  static const std::array<std::pair<const char*, const char*>, 52> accents{{
      {"á","a"},{"à","a"},{"â","a"},{"ã","a"},{"ä","a"},{"å","a"},
      {"Á","A"},{"À","A"},{"Â","A"},{"Ã","A"},{"Ä","A"},{"Å","A"},
      {"é","e"},{"è","e"},{"ê","e"},{"ë","e"},{"É","E"},{"È","E"},{"Ê","E"},{"Ë","E"},
      {"í","i"},{"ì","i"},{"î","i"},{"ï","i"},{"Í","I"},{"Ì","I"},{"Î","I"},{"Ï","I"},
      {"ó","o"},{"ò","o"},{"ô","o"},{"õ","o"},{"ö","o"},{"Ó","O"},{"Ò","O"},{"Ô","O"},{"Õ","O"},{"Ö","O"},
      {"ú","u"},{"ù","u"},{"û","u"},{"ü","u"},{"Ú","U"},{"Ù","U"},{"Û","U"},{"Ü","U"},
      {"ç","c"},{"Ç","C"},{"ñ","n"},{"Ñ","N"},{"ý","y"},{"Ý","Y"}}};
  std::string result = text;
  for (const auto& [from, to] : accents) result = replace_all(std::move(result), from, to);
  return result;
}

std::string norm_description(const std::string& text) {
  std::string result = strip_accents(text);
  const auto first = result.find_first_not_of(" \t\r\n\f\v");
  if (first == std::string::npos) return "";
  result = result.substr(first, result.find_last_not_of(" \t\r\n\f\v") - first + 1);
  std::transform(result.begin(), result.end(), result.begin(), [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
  return result;
}

bool is_equity_description(const std::string& description) {
  return norm_description(description).rfind("patrimonio liquido", 0) == 0;
}

std::optional<std::string> income_statement_item(const std::string& account_code,
                                                 const std::string& description) {
  if (account_code == "3.01") return "receita";
  const auto normalized = norm_description(description);
  if (normalized.rfind("resultado antes do resultado financeiro", 0) == 0) return "ebit";
  if (normalized.rfind("lucro", 0) == 0 && normalized.find("do periodo") != std::string::npos &&
      normalized.find("antes") == std::string::npos) return "lucro_liquido";
  return std::nullopt;
}

std::string quarter_label(int year, int month) {
  if (month < 1 || month > 12) throw std::invalid_argument("month must be 1..12");
  return std::to_string(year) + "T" + std::to_string((month - 1) / 3 + 1);
}

std::vector<Row> current_only(const std::vector<Row>& rows) {
  std::vector<Row> result;
  for (const auto& row : rows) if (upper_ascii(value(row, "ORDEM_EXERC")).rfind("PEN", 0) != 0) result.push_back(row);
  return result;
}

std::optional<double> to_reais(const std::optional<std::string>& amount,
                               const std::optional<std::string>& currency_scale) {
  const auto parsed = number(amount);
  if (!parsed) return std::nullopt;
  const auto scale = upper_ascii(currency_scale.value_or(""));
  const double multiplier = scale == "MIL" ? 1000.0 : scale == "MILHAO" ? 1000000.0 : 1.0;
  return *parsed * multiplier;
}

std::vector<Row> keep_latest_filing(const std::vector<Row>& rows,
                                    const std::vector<std::string>& key_columns) {
  std::vector<std::size_t> order(rows.size());
  for (std::size_t i=0;i<order.size();++i) order[i]=i;
  auto filing_date = [&](std::size_t i) { return valid_date_key(value(rows[i], "DT_REFER")); };
  auto filing_version = [&](std::size_t i) { return version_value(value(rows[i], "VERSAO")); };
  std::stable_sort(order.begin(), order.end(), [&](std::size_t left, std::size_t right) {
    const auto left_date = filing_date(left), right_date = filing_date(right);
    if (left_date != right_date) return left_date < right_date;
    return filing_version(left) < filing_version(right);
  });
  using Key = std::vector<std::optional<std::string>>;
  std::map<Key, std::size_t> latest;
  for (std::size_t sorted=0;sorted<order.size();++sorted) {
    Key key;
    for (const auto& column : key_columns) {
      const auto found = rows[order[sorted]].find(column);
      key.push_back(found == rows[order[sorted]].end() ? std::nullopt : found->second);
    }
    latest[key] = sorted;
  }
  std::vector<Row> result;
  for (std::size_t sorted=0;sorted<order.size();++sorted) {
    Key key;
    for (const auto& column : key_columns) {
      const auto found = rows[order[sorted]].find(column);
      key.push_back(found == rows[order[sorted]].end() ? std::nullopt : found->second);
    }
    if (latest.at(key) == sorted) result.push_back(rows[order[sorted]]);
  }
  return result;
}
}
