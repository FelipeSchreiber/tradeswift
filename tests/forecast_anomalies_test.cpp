#include "../cpp/forecast_anomalies.hpp"

#include <cassert>
#include <cmath>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <iterator>

int main() {
  const auto curve = tradeswift::forecast::roc_curve({{.1, false},
                                                      {.4, false},
                                                      {.35, true},
                                                      {.8, true},
                                                      {.4, false},
                                                      {.95, true},
                                                      {.75, true},
                                                      {.9, true}});
  assert(curve.false_positive_rate ==
         std::vector<double>({0, 0, 0, 2. / 3, 2. / 3, 1}));
  assert(curve.true_positive_rate ==
         std::vector<double>({0, .2, .8, .8, 1, 1}));
  assert(std::abs(curve.area - .8666666666666667) < 1e-14);
  assert(std::isnan(tradeswift::forecast::roc_curve({{.9, true}}).area));
  const auto flags = tradeswift::forecast::compare({{"d1", 1.0}, {"d2", 0.0}},
                                                   {{"d1", 0.1}, {"d2", -0.1}});
  assert(flags.size() == 2 && flags[0].anomaly == 1 && flags[1].anomaly == 1);
  const auto root = std::filesystem::temp_directory_path() /
                    "tradeswift-forecast-anomalies-test";
  const auto forecasts = root / "forecasts", prices = root / "prices";
  std::filesystem::remove_all(root);
  std::filesystem::create_directories(forecasts);
  std::filesystem::create_directories(prices);
  for (const auto &asset : {"di", "ibov", "usdbrl"}) {
    std::ofstream f(forecasts /
                    (std::string("market_forecast_") + asset + ".csv"));
    f << "date,signal\n2025-01-01,1\n2025-01-02,1\n";
    std::ofstream r(prices / (std::string("returns_data_") + asset + ".csv"));
    r << "date,return\n2025-01-01,0.03\n2025-01-02,-0.02\n";
  }
  const auto rows = tradeswift::forecast::run_anomalies(forecasts, prices);
  assert(std::filesystem::file_size(prices / "roc_di.plotly.json") > 0);
  assert(rows.size() == 2 && rows[0].total == 3 && rows[1].total == 0);
  std::ifstream in(prices / "combined_anomalies.csv");
  const std::string output(std::istreambuf_iterator<char>(in), {});
  assert(output == "date,anomaly_di,anomaly_ibov,anomaly_usdbrl,total_"
                   "anomalies\n2025-01-01,1,1,1,3\n2025-01-02,0,0,0,0\n");
  for (const auto &asset : {"di", "ibov", "usdbrl"}) {
    std::ofstream f(forecasts /
                    (std::string("market_forecast_") + asset + ".csv"));
    f << "date,predicted\n2025-01-02,1\n2025-01-01,1\n";
    if (std::string(asset) == "di")
      f << "2025-01-01,0\n";
    std::ofstream r(prices / (std::string("returns_data_") + asset + ".csv"));
    r << "date,return\n2025-01-02,0.03\n2025-01-01,0.03\n";
    if (std::string(asset) == "di")
      r << "2025-01-01,-0.03\n";
  }
  const auto duplicate_rows =
      tradeswift::forecast::run_anomalies(forecasts, prices);
  assert(duplicate_rows.size() == 5 &&
         duplicate_rows.front().date == "2025-01-01" &&
         duplicate_rows.back().date == "2025-01-02");
  std::ifstream asset_in(prices / "anomaly_di.csv");
  const std::string asset_output(std::istreambuf_iterator<char>(asset_in), {});
  assert(asset_output == ",date,anomaly_di\n0,2025-01-02,1\n1,2025-01-01,1\n2,"
                         "2025-01-01,0\n3,2025-01-01,0\n4,2025-01-01,1\n");
  std::filesystem::remove_all(root);
  std::cout << "Forecast anomaly tests passed\n";
}
