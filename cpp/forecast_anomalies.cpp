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
  std::map<std::string, std::vector<std::optional<double>>> actual;
  for (const auto& row : returns) actual[row.date].push_back(row.value);
  std::vector<Flag> flags;
  for (const auto& row : predictions) {
    const auto found = actual.find(row.date);
    if (found == actual.end()) continue;
    for (const auto value : found->second) {
      const double positive = value && *value > 0.0 ? 1.0 : 0.0;
      flags.push_back({row.date, row.value && *row.value == positive ? 1 : 0});
    }
  }
  return flags;
}

std::vector<Summary> run_anomalies(const std::filesystem::path& forecast_directory,
                                   const std::filesystem::path& price_directory) {
  std::map<std::string, std::vector<Flag>> by_asset;
  for (const auto& asset : assets) {
    const auto flags = compare(read(forecast_directory / ("market_forecast_" + asset + ".csv"), "predicted"),
                               read(price_directory / ("returns_data_" + asset + ".csv"), "return"));
    by_asset[asset] = flags;
    std::ofstream output(price_directory / ("anomaly_" + asset + ".csv"), std::ios::binary);
    if (!output) throw std::runtime_error("cannot write anomaly file for " + asset);
    output << ",date,anomaly_" << asset << '\n';
    for (std::size_t i = 0; i < flags.size(); ++i)
      output << i << ',' << flags[i].date << ',' << flags[i].anomaly << '\n';
  }
  auto by_date = [](const std::vector<Flag>& flags) {
    std::map<std::string, std::vector<int>> result;
    for (const auto& flag : flags) result[flag.date].push_back(flag.anomaly);
    return result;
  };
  const auto ibov_by_date = by_date(by_asset["ibov"]);
  const auto usdbrl_by_date = by_date(by_asset["usdbrl"]);
  std::vector<Summary> summary;
  for (const auto& di : by_asset["di"]) {
    const auto ibov = ibov_by_date.find(di.date), usdbrl = usdbrl_by_date.find(di.date);
    if (ibov == ibov_by_date.end() || usdbrl == usdbrl_by_date.end()) continue;
    for (int ibov_value : ibov->second) {
      for (int usdbrl_value : usdbrl->second) {
        const int total = di.anomaly + ibov_value + usdbrl_value;
        summary.push_back({di.date, di.anomaly, ibov_value, usdbrl_value, total});
      }
    }
  }
  std::stable_sort(summary.begin(), summary.end(), [](const Summary& left, const Summary& right) {
    return left.date < right.date;
  });
  std::ofstream output(price_directory / "combined_anomalies.csv", std::ios::binary);
  if (!output) throw std::runtime_error("cannot write combined anomaly file");
  output << "date,anomaly_di,anomaly_ibov,anomaly_usdbrl,total_anomalies\n";
  for (const auto& row : summary)
    output << row.date << ',' << row.di << ',' << row.ibov << ',' << row.usdbrl << ',' << row.total << '\n';
  return summary;
}
}
