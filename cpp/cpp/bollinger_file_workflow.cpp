#include "bollinger_file_workflow.hpp"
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
  if (result.ec != std::errc{}) throw std::runtime_error("Cannot format Bollinger CSV value");
  std::string text(buffer, result.ptr); if (text.find_first_of(".eE") == std::string::npos) text += ".0"; return text;
}
}
std::size_t process_bollinger_csv(const std::filesystem::path& input_path,
                                  const std::filesystem::path& output_path,
                                  std::size_t window, double num_std) {
  std::ifstream input(input_path, std::ios::binary); if (!input) throw std::runtime_error("Cannot open Bollinger input: " + input_path.string());
  const std::string content((std::istreambuf_iterator<char>(input)), {}); const auto parsed = tradeswift::parse_csv(content);
  if (parsed.empty()) throw std::invalid_argument("Bollinger input CSV is empty");
  auto columns = parsed.front(); const auto close_it = std::find(columns.begin(), columns.end(), "C");
  if (close_it == columns.end()) throw std::invalid_argument("Price CSV must contain C column: " + input_path.string());
  const auto close_column = static_cast<std::size_t>(close_it - columns.begin());
  std::vector<std::vector<std::string>> rows(parsed.begin() + 1, parsed.end());
  rows.erase(std::remove_if(rows.begin(), rows.end(), [](const auto& row) { return row.size() == 1 && row[0].empty(); }), rows.end());
  std::vector<double> close; close.reserve(rows.size());
  for (const auto& row : rows) { if (row.size() <= close_column) throw std::invalid_argument("Malformed Bollinger CSV row"); close.push_back(std::stod(row[close_column])); }
  const auto bb = tradeswift::technical_indicators::bollinger(close, window, num_std);
  const auto signals = tradeswift::technical_indicators::bollinger_signals(close, bb.upper, bb.lower);
  const std::vector<std::string> added = {"rolling_mean", "rolling_std", "Middle Banda", "Banda Superior", "Banda Inferior",
      "Banda Superior_0.5", "Banda Inferior_0.5", "Banda Superior_1", "Banda Inferior_1", "Banda Superior_1.5", "Banda Inferior_1.5",
      "Banda Superior_2.5", "Banda Inferior_2.5", "diff_mid_to_upp", "diff_current_price_to_mid", "bb_signal", "signal"};
  columns.insert(columns.end(), added.begin(), added.end());
  if (output_path.has_parent_path()) std::filesystem::create_directories(output_path.parent_path());
  std::ofstream output(output_path, std::ios::binary); if (!output) throw std::runtime_error("Cannot open Bollinger output: " + output_path.string());
  for (std::size_t j = 0; j < columns.size(); ++j) {
    output << (j ? "," : "") << escape(columns[j]);
  }
  output << '\n';
  for (std::size_t i = 0; i < rows.size(); ++i) {
    const double mean = bb.middle[i], upper = bb.upper[i], lower = bb.lower[i];
    std::vector<double> values = {mean, bb.rolling_std[i], mean, upper, lower};
    for (double level : {.5, 1.0, 1.5, 2.5}) {
      const auto found = bb.bands.find(level); if (found == bb.bands.end()) throw std::logic_error("Bollinger band missing");
      values.push_back(found->second.upper[i]); values.push_back(found->second.lower[i]);
    }
    values.push_back(upper - mean); values.push_back(close[i] - mean); values.push_back(bb.bb_signal[i]);
    for (std::size_t j = 0; j < rows[i].size(); ++j) output << (j ? "," : "") << escape(rows[i][j]);
    for (double value : values) output << ',' << format(value);
    output << ','; if (i) output << signals[i - 1] << ".0"; output << '\n';
  }
  if (!output) throw std::runtime_error("Failed writing Bollinger output: " + output_path.string());
  return rows.size();
}
}
