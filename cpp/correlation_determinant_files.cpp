#include "correlation_determinant_files.hpp"
#include "anomaly_measures.hpp"
#include "csv.hpp"
#include <algorithm>
#include <charconv>
#include <cmath>
#include <cstdlib>
#include <fstream>
#include <iomanip>
#include <iterator>
#include <map>
#include <limits>
#include <sstream>
#include <stdexcept>
#include <utility>

namespace tradeswift::anomaly_measures {
namespace {
struct Point { std::string date; double value; };
std::vector<Point> read_series(const std::filesystem::path& path) {
  std::ifstream input(path, std::ios::binary);
  if (!input) throw std::runtime_error("Correlation data file not found: " + path.string());
  const std::string content((std::istreambuf_iterator<char>(input)), {});
  const auto records = tradeswift::parse_csv(content);
  if (records.empty()) throw std::invalid_argument("Correlation CSV is empty: " + path.string());
  const auto date_col = std::find(records.front().begin(), records.front().end(), "date");
  const auto value_col = std::find(records.front().begin(), records.front().end(), "Correlation");
  if (date_col == records.front().end() || value_col == records.front().end())
    throw std::invalid_argument("Correlation CSV must contain date and Correlation columns: " + path.string());
  const auto di = static_cast<std::size_t>(date_col - records.front().begin());
  const auto vi = static_cast<std::size_t>(value_col - records.front().begin());
  std::vector<Point> points;
  for (std::size_t i = 1; i < records.size(); ++i) {
    if (records[i].size() <= std::max(di, vi)) throw std::invalid_argument("Malformed correlation CSV row");
    std::string date = records[i][di];
    if (date.size() >= 10 && date[4] == '-' && date[7] == '-') date.resize(10);
    if (records[i][vi].empty()) {
      points.push_back({std::move(date), std::numeric_limits<double>::quiet_NaN()});
      continue;
    }
    char* end = nullptr;
    const double value = std::strtod(records[i][vi].c_str(), &end);
    if (end == records[i][vi].c_str() || !end || *end != '\0') throw std::invalid_argument("Invalid correlation value: " + records[i][vi]);
    points.push_back({std::move(date), value});
  }
  return points;
}
std::string number(double value) {
  if (std::isnan(value)) return {};
  char buffer[64];
  const auto result = std::to_chars(buffer, buffer + sizeof(buffer), value, std::chars_format::general);
  if (result.ec != std::errc{}) throw std::runtime_error("Cannot format determinant CSV number");
  std::string text(buffer, result.ptr);
  if (text.find_first_of(".eE") == std::string::npos) text += ".0";
  return text;
}
}

std::vector<CorrelationDeterminantRow> run_correlation_determinant_files(
    const std::filesystem::path& input_directory, const std::filesystem::path& output_csv,
    std::size_t window_size) {
  if (window_size == 0) throw std::invalid_argument("window_size must be positive");
  const auto first = read_series(input_directory / "di_ibov_ewma_corr.csv");
  const auto second = read_series(input_directory / "di_usdbrl_ewma_corr.csv");
  const auto third = read_series(input_directory / "ibov_usdbrl_ewma_corr.csv");
  std::vector<CorrelationDeterminantRow> rows;
  // Preserve pandas inner-merge order and its Cartesian expansion for duplicate dates.
  for (const auto& a : first) for (const auto& b : second) {
    if (a.date != b.date) continue;
    for (const auto& c : third) {
      if (a.date != c.date) continue;
      std::optional<double> det;
      if (rows.size() >= window_size - 1) {
        det = determinant({{1, a.value, b.value}, {a.value, 1, c.value}, {b.value, c.value, 1}});
      }
      rows.push_back({a.date, a.value, b.value, c.value, det});
    }
  }
  if (output_csv.has_parent_path()) std::filesystem::create_directories(output_csv.parent_path());
  std::ofstream output(output_csv, std::ios::binary);
  if (!output) throw std::runtime_error("Cannot open determinant output: " + output_csv.string());
  output << "date,di_ibov,di_usdbrl,ibov_usdbrl,Rolling_Determinant\n";
  for (const auto& row : rows)
    output << row.date << ',' << number(row.di_ibov) << ',' << number(row.di_usdbrl) << ','
           << number(row.ibov_usdbrl) << ',' << (row.determinant ? number(*row.determinant) : "") << '\n';
  if (!output) throw std::runtime_error("Failed writing determinant output: " + output_csv.string());
  return rows;
}
}
