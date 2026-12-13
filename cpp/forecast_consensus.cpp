#include "forecast_consensus.hpp"

#include "csv.hpp"

#include <algorithm>
#include <cmath>
#include <fstream>
#include <iomanip>
#include <iterator>
#include <map>
#include <stdexcept>

namespace tradeswift::forecast {
namespace {
std::vector<Prediction> read(const std::filesystem::path& path) {
  std::ifstream input(path, std::ios::binary);
  if (!input) throw std::runtime_error("cannot read forecast CSV: " + path.string());
  const std::string content((std::istreambuf_iterator<char>(input)), {});
  const auto rows = tradeswift::parse_csv(content);
  if (rows.empty()) throw std::invalid_argument("Forecast CSV must contain date and predicted columns");
  const auto date = std::find(rows.front().begin(), rows.front().end(), "date");
  const auto predicted = std::find(rows.front().begin(), rows.front().end(), "predicted");
  if (date == rows.front().end() || predicted == rows.front().end())
    throw std::invalid_argument("Forecast CSV must contain date and predicted columns: " + path.string());
  const auto date_column = static_cast<std::size_t>(date - rows.front().begin());
  const auto value_column = static_cast<std::size_t>(predicted - rows.front().begin());
  std::vector<Prediction> result;
  for (std::size_t i = 1; i < rows.size(); ++i) {
    if (rows[i].size() <= std::max(date_column, value_column)) throw std::invalid_argument("malformed forecast CSV row");
    const auto& raw = rows[i][value_column];
    std::optional<double> value;
    if (!raw.empty() && raw != "NaN" && raw != "nan" && raw != "NA" && raw != "na") {
      try {
        std::size_t used = 0;
        const double parsed = std::stod(raw, &used);
        if (used != raw.size()) throw std::runtime_error("Invalid prediction in " + path.string() + ": " + raw);
        value = parsed;
      } catch (const std::invalid_argument&) { throw std::runtime_error("Invalid prediction in " + path.string() + ": " + raw); }
      catch (const std::out_of_range&) { throw std::runtime_error("Invalid prediction in " + path.string() + ": " + raw); }
    }
    result.push_back({rows[i][date_column], value});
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
  std::map<std::string, std::vector<std::optional<double>>> dates;
  const std::vector<const std::vector<Prediction>*> assets{&di, &ibov, &usdbrl};
  for (std::size_t asset = 0; asset < assets.size(); ++asset) {
    for (const auto& row : *assets[asset]) {
      auto [it, inserted] = dates.try_emplace(row.date, 3);
      (void)inserted;
      if (it->second[asset]) throw std::invalid_argument("Duplicate forecast date: " + row.date);
      it->second[asset] = row.value;
    }
  }
  std::vector<Consensus> result;
  for (const auto& [date, values] : dates) {
    int count = 0;
    double sum = 0.0;
    for (const auto& value : values) if (value && !std::isnan(*value)) { ++count; sum += *value; }
    std::optional<int> signal;
    if (count == 3) signal = sum == 3.0 ? 1 : -1;
    result.push_back({date, count, sum, signal});
  }
  return result;
}

std::vector<Consensus> run_csv(const std::filesystem::path& di,
                               const std::filesystem::path& ibov,
                               const std::filesystem::path& usdbrl,
                               const std::filesystem::path& output_path) {
  const auto rows = combine(read(di), read(ibov), read(usdbrl));
  if (output_path.has_parent_path()) std::filesystem::create_directories(output_path.parent_path());
  std::ofstream output(output_path, std::ios::binary);
  if (!output) throw std::runtime_error("cannot write forecast consensus CSV: " + output_path.string());
  output << "date,count,sum,signal\n" << std::setprecision(17);
  for (const auto& row : rows) if (row.signal)
    output << quote(row.date) << ',' << row.count << ',' << row.sum << ',' << *row.signal << '\n';
  return rows;
}
}
