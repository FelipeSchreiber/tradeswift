#include "forecast_consensus.hpp"

#include "csv.hpp"

#include <algorithm>
#include <cmath>
#include <fstream>
#include <iomanip>
#include <iterator>
#include <map>
#include <set>
#include <stdexcept>

namespace tradeswift::forecast {
namespace {
bool missing(const std::string& raw) {
  static const std::set<std::string> markers = {
      "", "#N/A", "#N/A N/A", "#NA", "-1.#IND", "-1.#QNAN", "-NaN", "-nan",
      "1.#IND", "1.#QNAN", "<NA>", "N/A", "NA", "NULL", "NaN", "None", "n/a", "nan", "null"};
  return markers.count(raw) != 0;
}

std::vector<NumericRow> read(const std::filesystem::path& path) {
  std::ifstream input(path, std::ios::binary);
  if (!input) throw std::runtime_error("cannot read forecast CSV: " + path.string());
  const std::string content((std::istreambuf_iterator<char>(input)), {});
  const auto rows = tradeswift::parse_csv(content);
  if (rows.empty()) throw std::invalid_argument("Forecast CSV must contain date and predicted columns");
  const auto date = std::find(rows.front().begin(), rows.front().end(), "date");
  if (date == rows.front().end())
    throw std::invalid_argument("Forecast CSV must contain a date column: " + path.string());
  const auto date_column = static_cast<std::size_t>(date - rows.front().begin());
  std::vector<std::size_t> numeric_columns, other_columns;
  for (std::size_t column = 0; column < rows.front().size(); ++column) {
    if (column == date_column) continue;
    bool numeric = true;
    for (std::size_t i = 1; i < rows.size(); ++i) {
      if (rows[i].size() <= column) throw std::invalid_argument("malformed forecast CSV row");
      const auto& raw = rows[i][column];
      if (missing(raw)) continue;
      try {
        std::size_t used = 0;
        (void)std::stod(raw, &used);
        if (used != raw.size()) { numeric = false; break; }
      } catch (const std::exception&) { numeric = false; break; }
    }
    (numeric ? numeric_columns : other_columns).push_back(column);
  }
  std::vector<NumericRow> result;
  for (std::size_t i = 1; i < rows.size(); ++i) {
    if (rows[i].size() <= date_column) throw std::invalid_argument("malformed forecast CSV row");
    NumericRow row{rows[i][date_column], {}};
    for (const auto column : other_columns) {
      if (rows[i].size() <= column) throw std::invalid_argument("malformed forecast CSV row");
      if (!missing(rows[i][column])) ++row.non_numeric_count;
    }
    for (const auto column : numeric_columns) {
      const auto& raw = rows[i][column];
      if (missing(raw)) {
        row.values.push_back(std::nullopt);
      } else {
        try {
          std::size_t used = 0;
          const double value = std::stod(raw, &used);
          if (used != raw.size()) throw std::runtime_error("Invalid numeric value in " + path.string() + ": " + raw);
          row.values.push_back(value);
        } catch (const std::exception&) { throw std::runtime_error("Invalid numeric value in " + path.string() + ": " + raw); }
      }
    }
    result.push_back(std::move(row));
  }
  return result;
}
std::string quote(const std::string& value) {
  if (value.find_first_of(",\"\r\n") == std::string::npos) return value;
  std::string out = "\"";
  for (char c : value) { if (c == '"') out.push_back('"'); out.push_back(c); }
  return out + '"';
}
}

std::vector<Consensus> combine(const std::vector<Prediction>& di,
                               const std::vector<Prediction>& ibov,
                               const std::vector<Prediction>& usdbrl) {
  std::vector<std::vector<NumericRow>> rows(3);
  const std::vector<const std::vector<Prediction>*> assets{&di, &ibov, &usdbrl};
  for (std::size_t i = 0; i < assets.size(); ++i)
    for (const auto& row : *assets[i]) rows[i].push_back({row.date, {row.value}});
  return combine_numeric(rows);
}

std::vector<Consensus> combine_numeric(const std::vector<std::vector<NumericRow>>& assets) {
  std::map<std::string, std::pair<int, double>> dates;
  for (const auto& asset : assets) {
    std::set<std::string> seen;
    for (const auto& row : asset) {
      if (!seen.insert(row.date).second) throw std::invalid_argument("Duplicate forecast date: " + row.date);
      auto& totals = dates[row.date];
      totals.first += row.non_numeric_count;
      for (const auto& value : row.values) if (value && !std::isnan(*value)) {
        ++totals.first;
        totals.second += *value;
      }
    }
  }
  std::vector<Consensus> result;
  for (const auto& [date, totals] : dates) {
    const int count = totals.first;
    const double sum = totals.second;
    std::optional<int> signal;
    if (count == 3) signal = sum == 3.0 ? 1 : -1;
    result.push_back({date, count, sum, signal});
  }
  return result;
}

std::vector<Consensus> run_csv(const std::filesystem::path& di,
                               const std::filesystem::path& ibov,
                               const std::filesystem::path& usdbrl,
                               const std::filesystem::path& output_path,
                               const std::filesystem::path& history) {
  if (!history.empty() && std::filesystem::absolute(history).lexically_normal() ==
                              std::filesystem::absolute(output_path).lexically_normal())
    throw std::invalid_argument("forecast history and signal outputs must differ");
  const auto rows = combine_numeric({read(di), read(ibov), read(usdbrl)});
  if (output_path.has_parent_path()) std::filesystem::create_directories(output_path.parent_path());
  std::ofstream output(output_path, std::ios::binary);
  if (!output) throw std::runtime_error("cannot write forecast consensus CSV: " + output_path.string());
  output << "date,count,sum,signal\n" << std::setprecision(17);
  for (const auto& row : rows) if (row.signal)
    output << quote(row.date) << ',' << row.count << ',' << row.sum << ',' << *row.signal << '\n';
  if (!history.empty()) {
    if (history.has_parent_path()) std::filesystem::create_directories(history.parent_path());
    std::ofstream all(history, std::ios::binary);
    if (!all) throw std::runtime_error("cannot write forecast history CSV: " + history.string());
    all << "date,count,sum\n" << std::setprecision(17);
    for (const auto& row : rows)
      all << quote(row.date) << ',' << row.count << ',' << row.sum << '\n';
    if (!all) throw std::runtime_error("forecast history write failed");
  }
  return rows;
}
}
