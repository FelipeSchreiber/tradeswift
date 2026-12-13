#include "macd_file_workflow.hpp"
#include "csv.hpp"
#include "technical_indicators.hpp"
#include <algorithm>
#include <charconv>
#include <cmath>
#include <fstream>
#include <iterator>
#include <stdexcept>

namespace tradeswift::indicators {
namespace {
std::string csv_escape(const std::string& value) {
  if (value.find_first_of(",\"\r\n") == std::string::npos) return value;
  std::string out = "\"";
  for (char ch : value) { out.push_back(ch); if (ch == '"') out.push_back('"'); }
  out.push_back('"'); return out;
}
std::string format(double value) {
  if (std::isnan(value)) return {};
  char buffer[64];
  const auto result = std::to_chars(buffer, buffer + sizeof(buffer), value, std::chars_format::general);
  if (result.ec != std::errc{}) throw std::runtime_error("Cannot format MACD CSV value");
  std::string text(buffer, result.ptr);
  if (text.find_first_of(".eE") == std::string::npos) text += ".0";
  return text;
}
}

std::size_t process_macd_csv(const std::filesystem::path& input_path,
                             const std::filesystem::path& output_path,
                             std::size_t short_window, std::size_t long_window,
                             std::size_t signal_window) {
  std::ifstream input(input_path, std::ios::binary);
  if (!input) throw std::runtime_error("Cannot open MACD input: " + input_path.string());
  const std::string content((std::istreambuf_iterator<char>(input)), {});
  const auto records = tradeswift::parse_csv(content);
  if (records.empty()) throw std::invalid_argument("MACD input CSV is empty");
  auto columns = records.front();
  const auto close_it = std::find(columns.begin(), columns.end(), "C");
  if (close_it == columns.end()) throw std::invalid_argument("Price CSV must contain C column: " + input_path.string());
  const auto close_col = static_cast<std::size_t>(close_it - columns.begin());
  std::vector<std::vector<std::string>> rows(records.begin() + 1, records.end());
  rows.erase(std::remove_if(rows.begin(), rows.end(), [](const auto& r) { return r.size() == 1 && r[0].empty(); }), rows.end());
  std::vector<double> close; close.reserve(rows.size());
  for (const auto& row : rows) {
    if (row.size() <= close_col) throw std::invalid_argument("Malformed MACD CSV row");
    std::size_t consumed = 0; const double value = std::stod(row[close_col], &consumed);
    if (consumed != row[close_col].size()) throw std::invalid_argument("Invalid close value in MACD CSV");
    close.push_back(value);
  }
  const auto result = tradeswift::technical_indicators::macd(close, short_window, long_window, signal_window);
  const auto signals = tradeswift::technical_indicators::macd_signals(result.histogram);
  for (const auto* name : {"eMA_12", "eMA_26", "MAcd_difference", "signal_trend", "MAcd_signal", "signal"}) columns.push_back(name);
  if (output_path.has_parent_path()) std::filesystem::create_directories(output_path.parent_path());
  std::ofstream output(output_path, std::ios::binary);
  if (!output) throw std::runtime_error("Cannot open MACD output: " + output_path.string());
  for (std::size_t j = 0; j < columns.size(); ++j) output << (j ? "," : "") << csv_escape(columns[j]);
  output << '\n';
  for (std::size_t i = 0; i < rows.size(); ++i) {
    const auto& row = rows[i];
    for (std::size_t j = 0; j < row.size(); ++j) output << (j ? "," : "") << csv_escape(row[j]);
    output << ',' << format(result.fast_ema[i]) << ',' << format(result.slow_ema[i]) << ','
           << format(result.line[i]) << ',' << format(result.signal_line[i]) << ',' << format(result.histogram[i]) << ',';
    if (i) output << signals[i - 1] << ".0";
    output << '\n';
  }
  if (!output) throw std::runtime_error("Failed writing MACD output: " + output_path.string());
  return rows.size();
}
}
