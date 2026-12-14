#include "forecast_anomalies.hpp"

#include "../third_party/nlohmann/json.hpp"
#include "csv.hpp"
#include <iomanip>
#include <limits>
#include <sstream>

#include <algorithm>
#include <cmath>
#include <fstream>
#include <iterator>
#include <map>
#include <stdexcept>

namespace tradeswift::forecast {
namespace {
const std::vector<std::string> assets{"di", "ibov", "usdbrl"};
std::vector<Prediction> read(const std::filesystem::path &path,
                             const std::string &value_name) {
  std::ifstream input(path, std::ios::binary);
  if (!input)
    throw std::runtime_error("cannot read forecast/return CSV: " +
                             path.string());
  const std::string content((std::istreambuf_iterator<char>(input)), {});
  const auto rows = tradeswift::parse_csv(content);
  if (rows.empty())
    throw std::invalid_argument("CSV must contain date and " + value_name +
                                " columns");
  const auto date = std::find(rows.front().begin(), rows.front().end(), "date");
  auto value = std::find(rows.front().begin(), rows.front().end(), value_name);
  if (value == rows.front().end() && value_name == "predicted")
    value = std::find(rows.front().begin(), rows.front().end(), "signal");
  if (date == rows.front().end() || value == rows.front().end())
    throw std::invalid_argument("CSV must contain date and " + value_name +
                                " columns: " + path.string());
  const auto date_index = static_cast<std::size_t>(date - rows.front().begin());
  const auto value_index =
      static_cast<std::size_t>(value - rows.front().begin());
  std::vector<Prediction> result;
  for (std::size_t i = 1; i < rows.size(); ++i) {
    if (rows[i].size() <= std::max(date_index, value_index))
      throw std::invalid_argument("malformed forecast/return CSV row");
    const auto &raw = rows[i][value_index];
    std::optional<double> number;
    if (!raw.empty() && raw != "NaN" && raw != "nan" && raw != "NA" &&
        raw != "na") {
      try {
        std::size_t used = 0;
        const double parsed = std::stod(raw, &used);
        if (used != raw.size())
          throw std::runtime_error("invalid numeric value in " + path.string() +
                                   ": " + raw);
        number = parsed;
      } catch (const std::invalid_argument &) {
        throw std::runtime_error("invalid numeric value in " + path.string() +
                                 ": " + raw);
      } catch (const std::out_of_range &) {
        throw std::runtime_error("invalid numeric value in " + path.string() +
                                 ": " + raw);
      }
    }
    result.push_back({rows[i][date_index], number});
  }
  return result;
}
} // namespace

RocCurve roc_curve(const std::vector<std::pair<double, bool>> &observations) {
  // Group equal thresholds before removing interior collinear points, as in
  // sklearn.
  std::map<double, std::pair<int, int>, std::greater<double>> bins;
  for (auto [score, positive] : observations) {
    if (!std::isfinite(score))
      throw std::invalid_argument("nonfinite prediction");
    auto &counts = bins[score];
    if (positive)
      ++counts.second;
    else
      ++counts.first;
  }
  const double nan = std::numeric_limits<double>::quiet_NaN();
  RocCurve result{{}, {}, nan};
  if (bins.empty())
    return result;
  std::vector<int> fp, tp;
  int negatives = 0, positives = 0;
  for (auto &entry : bins) {
    fp.push_back(negatives += entry.second.first);
    tp.push_back(positives += entry.second.second);
  }
  result.false_positive_rate.push_back(negatives ? 0 : nan);
  result.true_positive_rate.push_back(positives ? 0 : nan);
  result.area = 0;
  for (size_t i = 0; i < fp.size(); ++i) {
    if (i > 0 && i + 1 < fp.size() && fp[i + 1] - fp[i] == fp[i] - fp[i - 1] &&
        tp[i + 1] - tp[i] == tp[i] - tp[i - 1])
      continue;
    double x = negatives ? double(fp[i]) / negatives : nan;
    double y = positives ? double(tp[i]) / positives : nan;
    result.area += (x - result.false_positive_rate.back()) *
                   (y + result.true_positive_rate.back()) * .5;
    result.false_positive_rate.push_back(x);
    result.true_positive_rate.push_back(y);
  }
  return result;
}

namespace {
void write_roc(const std::filesystem::path &directory, const std::string &asset,
               const RocCurve &curve) {
  using J = nlohmann::ordered_json;
  std::ostringstream label;
  label << "ROC curve (area = " << std::fixed << std::setprecision(2)
        << curve.area << ")";
  J series = {{"type", "scatter"},
              {"mode", "lines"},
              {"x", curve.false_positive_rate},
              {"y", curve.true_positive_rate},
              {"name", label.str()},
              {"line", {{"color", "darkorange"}, {"width", 2}}}};
  J baseline = {{"type", "scatter"},
                {"mode", "lines"},
                {"x", {0, 1}},
                {"y", {0, 1}},
                {"name", "Random"},
                {"line", {{"color", "navy"}, {"width", 2}, {"dash", "dash"}}}};
  J layout = {
      {"title", {{"text", "Receiver Operating Characteristic - " + asset}}},
      {"xaxis", {{"title", {{"text", "False Positive Rate"}}}}},
      {"yaxis", {{"title", {{"text", "True Positive Rate"}}}}},
      {"legend", {{"x", .8}, {"y", .2}}},
      {"meta", {{"auc", curve.area}}}};
  J chart = {{"data", {series, baseline}}, {"layout", layout}};
  std::ofstream out(directory / ("roc_" + asset + ".plotly.json"));
  out.exceptions(std::ios::badbit | std::ios::failbit);
  out << chart.dump(2) << '\n';
  out.close();
}
std::vector<Flag>
joined_flags(const std::vector<Prediction> &predictions,
             const std::vector<Prediction> &returns,
             std::vector<std::pair<double, bool>> *observations) {
  std::map<std::string, std::vector<std::optional<double>>> actual;
  for (const auto &row : returns)
    actual[row.date].push_back(row.value);
  std::vector<Flag> flags;
  for (const auto &row : predictions) {
    const auto found = actual.find(row.date);
    if (found == actual.end())
      continue;
    for (const auto value : found->second) {
      const double positive = value && *value > 0.0 ? 1.0 : 0.0;
      if (observations && row.value)
        observations->emplace_back(*row.value, positive > 0);
      flags.push_back({row.date, row.value && *row.value == positive ? 1 : 0});
    }
  }
  return flags;
}

} // namespace

std::vector<Flag> compare(const std::vector<Prediction> &predictions,
                          const std::vector<Prediction> &returns) {
  return joined_flags(predictions, returns, nullptr);
}

std::vector<Summary>
run_anomalies(const std::filesystem::path &forecast_directory,
              const std::filesystem::path &price_directory) {
  std::map<std::string, std::vector<Flag>> by_asset;
  for (const auto &asset : assets) {
    std::vector<std::pair<double, bool>> observations;
    const auto flags = joined_flags(
        read(forecast_directory / ("market_forecast_" + asset + ".csv"),
             "predicted"),
        read(price_directory / ("returns_data_" + asset + ".csv"), "return"),
        &observations);
    write_roc(price_directory, asset, roc_curve(observations));
    by_asset[asset] = flags;
    std::ofstream output(price_directory / ("anomaly_" + asset + ".csv"),
                         std::ios::binary);
    if (!output)
      throw std::runtime_error("cannot write anomaly file for " + asset);
    output << ",date,anomaly_" << asset << '\n';
    for (std::size_t i = 0; i < flags.size(); ++i)
      output << i << ',' << flags[i].date << ',' << flags[i].anomaly << '\n';
  }
  auto by_date = [](const std::vector<Flag> &flags) {
    std::map<std::string, std::vector<int>> result;
    for (const auto &flag : flags)
      result[flag.date].push_back(flag.anomaly);
    return result;
  };
  const auto ibov_by_date = by_date(by_asset["ibov"]);
  const auto usdbrl_by_date = by_date(by_asset["usdbrl"]);
  std::vector<Summary> summary;
  for (const auto &di : by_asset["di"]) {
    const auto ibov = ibov_by_date.find(di.date),
               usdbrl = usdbrl_by_date.find(di.date);
    if (ibov == ibov_by_date.end() || usdbrl == usdbrl_by_date.end())
      continue;
    for (int ibov_value : ibov->second) {
      for (int usdbrl_value : usdbrl->second) {
        const int total = di.anomaly + ibov_value + usdbrl_value;
        summary.push_back(
            {di.date, di.anomaly, ibov_value, usdbrl_value, total});
      }
    }
  }
  std::stable_sort(summary.begin(), summary.end(),
                   [](const Summary &left, const Summary &right) {
                     return left.date < right.date;
                   });
  std::ofstream output(price_directory / "combined_anomalies.csv",
                       std::ios::binary);
  if (!output)
    throw std::runtime_error("cannot write combined anomaly file");
  output << "date,anomaly_di,anomaly_ibov,anomaly_usdbrl,total_anomalies\n";
  for (const auto &row : summary)
    output << row.date << ',' << row.di << ',' << row.ibov << ',' << row.usdbrl
           << ',' << row.total << '\n';
  return summary;
}
} // namespace tradeswift::forecast
