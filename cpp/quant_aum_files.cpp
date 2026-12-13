#include "quant_aum_files.hpp"
#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdlib>
#include <fstream>
#include <iomanip>
#include <map>
#include <set>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

namespace tradeswift::funds {
namespace {
bool read_record(std::istream& input, std::vector<std::string>& fields) {
  fields.clear();
  std::string field;
  bool quoted = false, consumed = false;
  char ch;
  while (input.get(ch)) {
    consumed = true;
    if (quoted) {
      if (ch == '"') {
        if (input.peek() == '"') { input.get(ch); field += '"'; }
        else quoted = false;
      } else field += ch;
      continue;
    }
    if (ch == '"' && field.empty()) { quoted = true; continue; }
    if (ch == ',') { fields.push_back(std::move(field)); field.clear(); continue; }
    if (ch == '\n') { fields.push_back(std::move(field)); return true; }
    if (ch == '\r') continue;
    field += ch;
  }
  if (!consumed) return false;
  fields.push_back(std::move(field));
  return true;
}
std::string trim(std::string value) {
  auto not_space = [](unsigned char c) { return !std::isspace(c); };
  value.erase(value.begin(), std::find_if(value.begin(), value.end(), not_space));
  value.erase(std::find_if(value.rbegin(), value.rend(), not_space).base(), value.end());
  return value;
}
std::string lower(std::string value) {
  std::transform(value.begin(), value.end(), value.begin(), [](unsigned char c) { return std::tolower(c); });
  return value;
}
bool missing(const std::string& value) {
  const auto v = lower(trim(value));
  return v.empty() || v == "nan" || v == "na" || v == "null";
}
std::map<std::string, std::size_t> header_map(const std::vector<std::string>& header) {
  std::map<std::string, std::size_t> result;
  for (std::size_t i = 0; i < header.size(); ++i) {
    auto name = header[i];
    if (i == 0 && name.size() >= 3 && static_cast<unsigned char>(name[0]) == 0xef &&
        static_cast<unsigned char>(name[1]) == 0xbb && static_cast<unsigned char>(name[2]) == 0xbf)
      name.erase(0, 3);
    result[name] = i;
  }
  return result;
}
std::size_t column(const std::map<std::string, std::size_t>& columns, const std::string& name) {
  const auto it = columns.find(name);
  if (it == columns.end()) throw std::invalid_argument("required CSV column is missing: " + name);
  return it->second;
}
std::string normalize_date(const std::string& raw) {
  const auto value = trim(raw);
  if (value.size() >= 10 && value[4] == '-' && value[7] == '-') return value.substr(0, 10);
  throw std::invalid_argument("Invalid CVM date: " + raw);
}
bool numeric(const std::string& raw, double& value) {
  if (missing(raw)) return false;
  const auto text = trim(raw);
  char* end = nullptr;
  value = std::strtod(text.c_str(), &end);
  if (end == text.c_str() || *end != '\0' || !std::isfinite(value)) return false;
  return true;
}
std::string csv_quote(const std::string& value) {
  if (value.find_first_of(",\"\r\n") == std::string::npos) return value;
  std::string result = "\"";
  for (char c : value) { if (c == '"') result += '"'; result += c; }
  return result + '"';
}
std::string json_quote(const std::string& value) {
  std::string out = "\"";
  for (unsigned char c : value) {
    if (c == '"' || c == '\\') { out += '\\'; out += static_cast<char>(c); }
    else if (c == '\n') out += "\\n";
    else if (c == '\r') out += "\\r";
    else if (c == '\t') out += "\\t";
    else out += static_cast<char>(c);
  }
  return out + '"';
}
void ensure_parent(const std::filesystem::path& path) {
  if (!path.parent_path().empty()) std::filesystem::create_directories(path.parent_path());
}
std::set<std::string> quant_cnpjs(const std::filesystem::path& path) {
  std::ifstream input(path, std::ios::binary);
  if (!input) throw std::runtime_error("cannot read funds CSV: " + path.string());
  std::vector<std::string> row;
  if (!read_record(input, row)) throw std::invalid_argument("Funds CSV is empty");
  const auto columns = header_map(row);
  const auto flag = column(columns, "flag_fundo_quant_42000");
  const auto cnpj = column(columns, "cnpj_fundo_42000");
  std::set<std::string> result;
  while (read_record(input, row)) {
    if (row.size() <= std::max(flag, cnpj)) throw std::invalid_argument("malformed funds CSV row");
    const auto enabled = lower(trim(row[flag]));
    if ((enabled == "true" || enabled == "1") && !missing(row[cnpj])) result.insert(trim(row[cnpj]));
  }
  return result;
}
}

std::vector<QuantAumPoint> run_quant_aum_csv(const std::filesystem::path& funds_csv,
    const std::filesystem::path& combined_csv, const std::filesystem::path& output_csv,
    const std::filesystem::path& output_json) {
  const auto cnpjs = quant_cnpjs(funds_csv);
  std::ifstream input(combined_csv, std::ios::binary);
  if (!input) throw std::runtime_error("cannot read CVM combined CSV: " + combined_csv.string());
  std::vector<std::string> row;
  if (!read_record(input, row)) throw std::invalid_argument("CVM combined CSV is empty");
  const auto columns = header_map(row);
  const auto date_col = column(columns, "DT_COMPTC");
  const auto old_cnpj_col = column(columns, "CNPJ_FUNDO");
  const auto class_cnpj_col = column(columns, "CNPJ_FUNDO_CLASSE");
  const auto aum_col = column(columns, "VL_PATRIM_LIQ");

  // Keep the final row for each (raw date, CNPJ), matching drop_duplicates(keep="last").
  std::map<std::pair<std::string, std::string>, double> latest;
  while (read_record(input, row)) {
    if (row.size() <= std::max({date_col, old_cnpj_col, class_cnpj_col, aum_col}))
      throw std::invalid_argument("malformed CVM combined CSV row");
    std::string cnpj = missing(row[old_cnpj_col]) ? trim(row[class_cnpj_col]) : trim(row[old_cnpj_col]);
    if (missing(cnpj) || cnpjs.find(cnpj) == cnpjs.end() || missing(row[date_col])) continue;
    double value;
    if (!numeric(row[aum_col], value)) continue;
    latest[{trim(row[date_col]), std::move(cnpj)}] = value;
  }
  if (latest.empty()) throw std::runtime_error("No matching rows for quant CNPJs in combined_data.csv");

  std::map<std::string, double> totals;
  for (const auto& [key, value] : latest) totals[normalize_date(key.first)] += value;
  std::vector<QuantAumPoint> points;
  points.reserve(totals.size());
  for (const auto& [date, value] : totals) points.push_back({date, value});

  ensure_parent(output_csv); ensure_parent(output_json);
  std::ofstream csv(output_csv, std::ios::binary), json(output_json, std::ios::binary);
  if (!csv || !json) throw std::runtime_error("cannot write quant AUM output files");
  csv << "date,total_aum\n" << std::setprecision(17);
  json << '[' << std::setprecision(17);
  for (std::size_t i = 0; i < points.size(); ++i) {
    const auto& point = points[i];
    csv << csv_quote(point.date) << ',' << point.total_aum << '\n';
    if (i) json << ',';
    json << "{\"date\":" << json_quote(point.date) << ",\"total_aum\":" << point.total_aum << '}';
  }
  json << ']';
  return points;
}
}
