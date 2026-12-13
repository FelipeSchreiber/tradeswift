#include "forecast_anomalies.hpp"

#include "csv.hpp"

#include <algorithm>
#include <cmath>
#include <fstream>
#include <iterator>
#include <map>
#include <stdexcept>

namespace tradeswift::forecast {
namespace {
const std::vector<std::string> assets{"di", "ibov", "usdbrl"};
std::vector<Prediction> read(const std::filesystem::path& path, const std::string& value_name) {
  std::ifstream input(path, std::ios::binary);
  if (!input) throw std::runtime_error("cannot read forecast/return CSV: " + path.string());
  const std::string content((std::istreambuf_iterator<char>(input)), {});
  const auto rows = tradeswift::parse_csv(content);
  if (rows.empty()) throw std::invalid_argument("CSV must contain date and " + value_name + " columns");
  const auto date = std::find(rows.front().begin(), rows.front().end(), "date");
  const auto value = std::find(rows.front().begin(), rows.front().end(), value_name);
  if (date == rows.front().end() || value == rows.front().end())
    throw std::invalid_argument("CSV must contain date and " + value_name + " columns: " + path.string());
  const auto date_index = static_cast<std::size_t>(date - rows.front().begin());
  const auto value_index = static_cast<std::size_t>(value - rows.front().begin());
  std::vector<Prediction> result;
  for (std::size_t i = 1; i < rows.size(); ++i) {
    if (rows[i].size() <= std::max(date_index, value_index)) throw std::invalid_argument("malformed forecast/return CSV row");
    const auto& raw = rows[i][value_index];
    std::optional<double> number;
    if (!raw.empty() && raw != "NaN" && raw != "nan" && raw != "NA" && raw != "na") {
      try {
        std::size_t used = 0;
        const double parsed = std::stod(raw, &used);
        if (used != raw.size()) throw std::runtime_error("invalid numeric value in " + path.string() + ": " + raw);
        number = parsed;
      } catch (const std::invalid_argument&) { throw std::runtime_error("invalid numeric value in " + path.string() + ": " + raw); }
      catch (const std::out_of_range&) { throw std::runtime_error("invalid numeric value in " + path.string() + ": " + raw); }
    }
    result.push_back({rows[i][date_index], number});
  }
  return result;
}
}

std::vector<Flag> compare(const std::vector<Prediction>& predictions,
                          const std::vector<Prediction>& returns) {
  std::map<std::string, double> actual;
  for (const auto& row : returns) if (row.value) {
    if (!actual.emplace(row.date, *row.value).second) throw std::invalid_argument("duplicate return date: " + row.date);
  }
  std::vector<Flag> flags;
  for (const auto& row : predictions) {
    if (!row.value) continue;
    const auto found = actual.find(row.date);
    if (found == actual.end()) continue;
    flags.push_back({row.date, *row.value == (found->second > 0.0 ? 1.0 : 0.0) ? 1 : 0});
  }
  return flags;
}

std::vector<Summary> run_anomalies(const std::filesystem::path& forecast_directory,
                                   const std::filesystem::path& price_directory) {
  std::map<std::string, std::map<std::string, int>> by_asset;
  for (const auto& asset : assets) {
    const auto flags = compare(read(forecast_directory / ("market_forecast_" + asset + ".csv"), "predicted"),
                               read(price_directory / ("returns_data_" + asset + ".csv"), "return"));
    auto& rows = by_asset[asset];
    for (const auto& flag : flags) if (!rows.emplace(flag.date, flag.anomaly).second)
      throw std::invalid_argument("duplicate joined forecast date: " + flag.date);
    std::ofstream output(price_directory / ("anomaly_" + asset + ".csv"), std::ios::binary);
    if (!output) throw std::runtime_error("cannot write anomaly file for " + asset);
    output << "date,anomaly_" << asset << '\n';
    for (const auto& [date, anomaly] : rows) output << date << ',' << anomaly << '\n';
  }
  std::vector<Summary> summary;
  std::ofstream output(price_directory / "combined_anomalies.csv", std::ios::binary);
  if (!output) throw std::runtime_error("cannot write combined anomaly file");
  output << "date,anomaly_di,anomaly_ibov,anomaly_usdbrl,total_anomalies\n";
  for (const auto& [date, di] : by_asset["di"]) {
    const auto ibov = by_asset["ibov"].find(date), usdbrl = by_asset["usdbrl"].find(date);
    if (ibov == by_asset["ibov"].end() || usdbrl == by_asset["usdbrl"].end()) continue;
    const int total = di + ibov->second + usdbrl->second;
    summary.push_back({date, di, ibov->second, usdbrl->second, total});
    output << date << ',' << di << ',' << ibov->second << ',' << usdbrl->second << ',' << total << '\n';
  }
  return summary;
}
}
