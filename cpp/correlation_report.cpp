#include "anomaly_measures.hpp"
#include "csv_reader.hpp"
#include "ewma_correlation_file_workflow.hpp"
#include "technical_indicators.hpp"
#include <algorithm>
#include <array>
#include <cmath>
#include <ctime>
#include <filesystem>
#include <fstream>
#include <iomanip>
#include <iostream>
#include <map>
#include <sstream>
#include <stdexcept>

namespace {
namespace fs = std::filesystem;
using namespace tradeswift;
using Row = std::vector<double>;
using Matrix = std::vector<Row>;
using Day = std::array<Row, 3>;
using Prices = std::map<std::string, Day>;
const std::array<std::string, 3> assets{"di", "ibov", "usdbrl"};

void load(Prices &prices, const fs::path &path, int asset) {
  std::ifstream file(path);
  std::vector<std::string> row;
  if (!read_csv_record(file, row))
    throw std::invalid_argument("missing or empty input " + path.string());
  auto column = [&](const std::string &name) -> size_t {
    auto it = std::find(row.begin(), row.end(), name);
    if (it == row.end())
      throw std::invalid_argument("missing column " + name);
    return it - row.begin();
  };
  auto date = column("date"), close = column("C");
  while (read_csv_record(file, row)) {
    if (row.size() == 1 && row.front().empty())
      continue;
    const auto &key = row.at(date);
    std::tm day{};
    std::istringstream input(key);
    input >> std::get_time(&day, "%Y-%m-%d");
    if (input.fail())
      throw std::invalid_argument("invalid date " + key);
    timegm(&day);
    std::ostringstream canonical;
    canonical << std::put_time(&day, "%Y-%m-%d");
    if (key != canonical.str())
      throw std::invalid_argument("invalid date " + key);
    auto &value = row.at(close);
    double price = NAN;
    if (!value.empty() && value != "NaN") {
      size_t end;
      price = std::stod(value, &end);
      if (end != value.size() || !std::isfinite(price) || price <= 0)
        throw std::invalid_argument("invalid close " + value);
    }
    prices[key][asset].push_back(price);
  }
}

std::ofstream output(const fs::path &path, const char *header) {
  std::ofstream stream(path);
  stream.exceptions(std::ios::badbit | std::ios::failbit);
  stream << std::setprecision(17) << header << '\n';
  return stream;
}
void cell(std::ofstream &stream, double value) {
  stream << ',';
  if (std::isfinite(value))
    stream << value;
}

void report(const fs::path &input, const fs::path &out) {
  Prices prices;
  std::array<fs::path, 3> paths;
  for (int i = 0; i < 3; ++i) {
    paths[i] = input / ("price_data_" + assets[i] + ".csv");
    load(prices, paths[i], i);
  }
  // Keep all outer-join rows for percent changes, then mask missing closes.
  std::vector<std::string> dates;
  Matrix returns;
  Row previous(3, NAN);
  for (auto &[date, day] : prices) {
    for (auto &series : day)
      if (series.empty())
        series.push_back(NAN);
    for (double a : day[0])
      for (double b : day[1])
        for (double c : day[2]) {
          Row row{a, b, c};
          for (int i = 0; i < 3; ++i)
            if (std::isfinite(row[i])) {
              double price = row[i];
              row[i] = price / previous[i] - 1;
              previous[i] = price;
            }
          if (std::all_of(row.begin(), row.end(),
                          [](double x) { return std::isfinite(x); })) {
            dates.push_back(date);
            returns.push_back(row);
          }
        }
  }
  auto covariance = technical_indicators::ewma_covariance_sequence(returns);
  std::map<std::string, Matrix> correlations;
  for (size_t i = 0; i < dates.size(); ++i)
    correlations[dates[i]] =
        technical_indicators::covariance_to_correlation(covariance[i]);
  auto measures = out / "market_anomaly_measures";
  fs::create_directories(measures);
  for (int i = 0; i < 3; ++i)
    for (int j = i + 1; j < 3; ++j) {
      auto file = out / "signal_data" /
                  (assets[i] + "_" + assets[j] + "_ewma_corr.csv");
      indicators::process_ewma_correlation_csv(paths[i], paths[j], file);
      auto pair = output(measures / ("correlation_" + assets[i] + ".C_" +
                                     assets[j] + ".C.csv"),
                         "date,correlation");
      for (const auto &[date, m] : correlations) {
        pair << date;
        cell(pair, m[i][j]);
        pair << '\n';
      }
      pair.close();
    }
  auto det = output(measures / "brasil_determinant.csv", "date,determinant");
  for (const auto &[date, m] : correlations) {
    det << date;
    cell(det, anomaly_measures::determinant(m));
    det << '\n';
  }
  det.close();
  auto distances =
      output(measures / "mahalanobis.csv", "date,mahalanobis,moving_average");
  Row values;
  for (size_t i = 4; i < dates.size(); ++i) {
    double d = std::sqrt(anomaly_measures::mahalanobis_from_zero(
        returns[i], correlations.at(dates[i])));
    values.push_back(d);
    distances << dates[i];
    cell(distances, d);
    double sum = 0;
    if (values.size() >= 21)
      for (auto it = values.end() - 21; it != values.end(); ++it)
        sum += *it;
    cell(distances, values.size() >= 21 ? sum / 21 : NAN);
    distances << '\n';
  }
  distances.close();
}
} // namespace

int main(int argc, char **argv) {
  try {
    if (argc != 3)
      throw std::invalid_argument(
          "Usage: correlation-report <price_dir> <output_dir>");
    report(argv[1], argv[2]);
  } catch (const std::exception &e) {
    std::cerr << e.what() << '\n';
    return 2;
  }
}
