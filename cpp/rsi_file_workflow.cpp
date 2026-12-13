#include "rsi_file_workflow.hpp"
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
std::string escape(const std::string& value) {
  if (value.find_first_of(",\"\r\n") == std::string::npos) return value;
  std::string out = "\""; for (char ch : value) { out.push_back(ch); if (ch == '"') out.push_back('"'); } out.push_back('"'); return out;
}
std::string format(double value) {
  if (std::isnan(value)) return {};
  char buffer[64]; auto result = std::to_chars(buffer, buffer + sizeof(buffer), value, std::chars_format::general);
  if (result.ec != std::errc{}) throw std::runtime_error("Cannot format RSI CSV value");
  std::string text(buffer, result.ptr); if (text.find_first_of(".eE") == std::string::npos) text += ".0"; return text;
}
}
std::size_t process_rsi_csv(const std::filesystem::path& input_path, const std::filesystem::path& output_path,
                            std::size_t window, double low_threshold, double high_threshold) {
  std::ifstream input(input_path, std::ios::binary); if (!input) throw std::runtime_error("Cannot open RSI input: " + input_path.string());
  const std::string content((std::istreambuf_iterator<char>(input)), {}); const auto parsed = tradeswift::parse_csv(content);
  if (parsed.empty()) throw std::invalid_argument("RSI input CSV is empty");
  auto columns = parsed.front(); const auto close_it = std::find(columns.begin(), columns.end(), "C");
  if (close_it == columns.end()) throw std::invalid_argument("Price CSV must contain C column: " + input_path.string());
  const auto close_column = static_cast<std::size_t>(close_it - columns.begin());
  std::vector<std::vector<std::string>> rows(parsed.begin() + 1, parsed.end());
  rows.erase(std::remove_if(rows.begin(), rows.end(), [](const auto& row) { return row.size() == 1 && row[0].empty(); }), rows.end());
  std::vector<double> close; close.reserve(rows.size());
  for (const auto& row : rows) {
    if (row.size() <= close_column) throw std::invalid_argument("Malformed RSI CSV row");
    close.push_back(std::stod(row[close_column]));
  }
  const auto values = tradeswift::technical_indicators::rsi(close, window);
  const auto signals = tradeswift::technical_indicators::rsi_signals(values, low_threshold, high_threshold);
  columns.push_back("RSI_signal"); columns.push_back("signal");
  if (output_path.has_parent_path()) std::filesystem::create_directories(output_path.parent_path());
  std::ofstream output(output_path, std::ios::binary); if (!output) throw std::runtime_error("Cannot open RSI output: " + output_path.string());
  for (std::size_t j = 0; j < columns.size(); ++j) {
    output << (j ? "," : "") << escape(columns[j]);
  }
  output << '\n';
  for (std::size_t i = 0; i < rows.size(); ++i) {
    for (std::size_t j = 0; j < rows[i].size(); ++j) output << (j ? "," : "") << escape(rows[i][j]);
    output << ',' << format(values[i]) << ','; if (i) output << signals[i - 1] << ".0"; output << '\n';
  }
  if (!output) throw std::runtime_error("Failed writing RSI output: " + output_path.string());
  return rows.size();
}
}
