#include "iso_day.hpp"
#include "../third_party/nlohmann/json.hpp"
#include "fund_benchmark_utils.hpp"
#include <algorithm>
#include <cmath>
#include <fstream>
#include <iostream>
#include <map>
#include <numeric>
#include <set>
#include <stdexcept>

namespace {
using namespace tradeswift::funds;
using Json = nlohmann::ordered_json;
using Series = std::vector<FundReturn>;

Series read_series(const Json &rows) {
  if (!rows.is_array() || rows.empty())
    throw std::invalid_argument("expected nonempty series");
  Series result;
  std::set<std::string> dates;
  for (auto &row : rows) {
    auto date = row.at("date").get<std::string>();
    tradeswift::iso_epoch_day(date);
    if (!dates.insert(date).second)
      throw std::invalid_argument("duplicate series date");
    std::optional<double> change;
    if (!row.at("change").is_null())
      change = row.at("change").get<double>();
    result.push_back({date, change});
  }
  return result;
}

double mean(const std::vector<double> &values) {
  return values.empty() ? NAN
                        : std::accumulate(values.begin(), values.end(), 0.) /
                              values.size();
}
double annual_vol(const std::vector<double> &values) {
  if (values.size() < 2)
    return NAN;
  double m = mean(values), sum = 0;
  for (double x : values)
    sum += (x - m) * (x - m);
  return std::sqrt(sum / (values.size() - 1)) * std::sqrt(252.);
}
double correlation(const Series &base, const Series &index) {
  std::map<std::string, double> lookup;
  for (const auto &row : index)
    if (row.percentage_change)
      lookup[row.date] = *row.percentage_change;
  std::vector<double> a, b;
  for (const auto &row : base)
    if (row.percentage_change && lookup.count(row.date)) {
      a.push_back(*row.percentage_change);
      b.push_back(lookup.at(row.date));
    }
  double x = mean(a), y = mean(b), xx = 0, yy = 0, xy = 0;
  for (size_t i = 0; i < a.size(); ++i) {
    double u = a[i] - x, v = b[i] - y;
    xx += u * u;
    yy += v * v;
    xy += u * v;
  }
  return xy / std::sqrt(xx * yy);
}

Json compare(Json data) {
  const auto &series = data.at("series");
  if (!series.is_array() || series.size() < 2)
    throw std::invalid_argument("expected fund and benchmark");
  auto base = read_series(series.front().at("rows"));
  std::vector<ComparisonReturn> ibov;
  if (data.contains("ibov") && !data.at("ibov").empty())
    for (auto &row : read_series(data.at("ibov")))
      ibov.push_back({row.date, row.percentage_change});
  std::vector<CdiRate> cdi;
  for (auto &row : read_series(data.at("cdi")))
    cdi.push_back({row.date, row.percentage_change});
  Json metrics = Json::array();
  for (auto &item : series) {
    const auto &rows = item.at("rows");
    auto returns = read_series(rows);
    std::vector<double> values, negative, excess;
    double wealth = 1;
    for (auto &row : returns)
      if (row.percentage_change) {
        double value = *row.percentage_change;
        wealth *= 1 + value;
        values.push_back(value);
        if (value < 0)
          negative.push_back(value);
      }
    for (auto &row : calculate_excess_return(returns, cdi))
      if (row.value)
        excess.push_back(*row.value);
    double performance =
        item.value("compound", false)
            ? (returns.back().percentage_change ? wealth - 1 : NAN)
            : rows.back().at("level").get<double>();
    Json result = {{"performance", performance},
                   {"volatility", annual_vol(values)},
                   {"sortino", 252 * mean(excess) / annual_vol(negative)}};
    if (!metrics.empty()) {
      result["correlation"] = correlation(base, returns);
      result["ir"] = calculate_information_ratio(base, returns);
      result["up"] = calculate_information_ratio(base, returns, true);
      result["down"] = calculate_information_ratio(base, returns, false, true);
      if (!ibov.empty())
        result["ibov_down"] =
            calculate_information_ratio(base, returns, false, false, ibov);
    }
    metrics.push_back(result);
  }
  data["metrics"] = metrics;
  return data;
}
} // namespace
int main(int argc, char **argv) {
  try {
    if (argc != 2)
      throw std::invalid_argument("Usage: fund-comparison <series.json>");
    std::ifstream input(argv[1]);
    std::cout << compare(Json::parse(input)).dump() << '\n';
  } catch (const std::exception &e) {
    std::cerr << e.what() << '\n';
    return 2;
  }
}
