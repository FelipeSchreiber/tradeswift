#include "signal_data_gatherer.hpp"

#include "csv.hpp"

#include <algorithm>
#include <fstream>
#include <iterator>
#include <map>
#include <set>
#include <stdexcept>

namespace tradeswift::etl {
namespace {
std::string quote(const std::string& value) {
  if (value.find_first_of(",\"\r\n") == std::string::npos) return value;
  std::string out = "\"";
  for (char c : value) { if (c == '"') out.push_back('"'); out.push_back(c); }
  return out + '"';
}
std::string normalize_date(const std::string& value) {
  if (value.size() >= 10 && value[4] == '-' && value[7] == '-') return value.substr(0, 10);
  throw std::invalid_argument("Expected ISO date in signal CSV: " + value);
}
}

std::vector<GatheredSignals> gather_signal_data(
    const std::filesystem::path& input_directory, const std::string& signal_substring,
    const std::map<std::string, std::filesystem::path>& output_files,
    const std::vector<std::string>& assets, const std::vector<std::string>& keywords) {
  std::vector<std::filesystem::path> files;
  for (const auto& entry : std::filesystem::directory_iterator(input_directory))
    if (entry.is_regular_file() && entry.path().extension() == ".csv") files.push_back(entry.path());
  std::sort(files.begin(), files.end());
  std::vector<GatheredSignals> result;
  for (const auto& asset : assets) {
    const auto output_it = output_files.find(asset);
    if (output_it == output_files.end()) throw std::invalid_argument("No output path configured for asset " + asset);
    std::vector<std::string> columns;
    std::map<std::string, std::map<std::string, std::string>> merged;
    for (const auto& path : files) {
      const std::string filename = path.filename().string();
      bool matches = filename.find(asset + "_") != std::string::npos;
      for (const auto& keyword : keywords) matches = matches || filename.find(keyword) != std::string::npos;
      if (!matches) continue;
      std::ifstream input(path, std::ios::binary);
      if (!input) throw std::runtime_error("cannot read signal CSV: " + path.string());
      const std::string content((std::istreambuf_iterator<char>(input)), {});
      const auto records = tradeswift::parse_csv(content);
      if (records.empty()) throw std::invalid_argument("Signal CSV has no header: " + path.string());
      const auto date_it = std::find(records.front().begin(), records.front().end(), "date");
      if (date_it == records.front().end()) throw std::invalid_argument("CSV must contain date: " + path.string());
      std::vector<std::size_t> value_columns;
      for (std::size_t i = 0; i < records.front().size(); ++i)
        if (records.front()[i].find(signal_substring) != std::string::npos) value_columns.push_back(i);
      if (value_columns.size() != 1) throw std::invalid_argument("Expected exactly one signal column in " + path.string());
      const auto date_column = static_cast<std::size_t>(date_it - records.front().begin());
      const auto value_column = value_columns.front();
      const std::string column = path.stem().string();
      if (std::find(columns.begin(), columns.end(), column) != columns.end()) throw std::invalid_argument("Duplicate signal output column " + column);
      std::vector<std::pair<std::string, std::string>> rows;
      bool non_missing = false;
      for (std::size_t i = 1; i < records.size(); ++i) {
        if (records[i].size() <= std::max(date_column, value_column)) throw std::invalid_argument("malformed signal CSV row");
        const std::string date = normalize_date(records[i][date_column]);
        const std::string value = records[i][value_column];
        if (!value.empty() && value != "NaN" && value != "nan" && value != "NA" && value != "na") non_missing = true;
        rows.emplace_back(date, value);
      }
      if (!non_missing) throw std::invalid_argument("Signal column contains only missing values in " + path.string());
      columns.push_back(column);
      for (const auto& [date, value] : rows)
        if (!merged[date].emplace(column, value).second) throw std::invalid_argument("Duplicate date " + date + " in " + path.string());
    }
    if (columns.empty()) continue;
    if (output_it->second.has_parent_path()) std::filesystem::create_directories(output_it->second.parent_path());
    std::ofstream output(output_it->second, std::ios::binary);
    if (!output) throw std::runtime_error("cannot write gathered signal CSV: " + output_it->second.string());
    output << "date";
    for (const auto& column : columns) output << ',' << quote(column);
    output << '\n';
    for (const auto& [date, values] : merged) {
      output << quote(date);
      for (const auto& column : columns) {
        const auto found = values.find(column);
        output << ',' << (found == values.end() ? "" : quote(found->second));
      }
      output << '\n';
    }
    result.push_back({asset, output_it->second, merged.size(), columns.size()});
  }
  return result;
}
}
