#include "../cpp/forecast_consensus.hpp"

#include <cassert>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <iterator>

int main() {
  const auto rows = tradeswift::forecast::combine(
      {{"2024-01-02", 1.0}, {"2024-01-01", 1.0}},
      {{"2024-01-01", 1.0}, {"2024-01-02", 0.0}},
      {{"2024-01-01", 1.0}});
  assert(rows.size() == 2 && rows[0].date == "2024-01-01");
  assert(rows[0].count == 3 && rows[0].sum == 3.0 && rows[0].signal == 1);
  assert(rows[1].count == 2 && !rows[1].signal);
  const auto root = std::filesystem::temp_directory_path() / "tradeswift-forecast-consensus-test";
  std::filesystem::remove_all(root);
  std::filesystem::create_directories(root);
  auto put = [](const std::filesystem::path& path, const char* csv) { std::ofstream out(path); out << csv; };
  put(root / "di.csv", "date,predicted\n2024-01-01,1\n");
  put(root / "ibov.csv", "date,predicted\n2024-01-01,1\n");
  put(root / "usdbrl.csv", "date,predicted\n2024-01-01,1\n");
  tradeswift::forecast::run_csv(root / "di.csv", root / "ibov.csv", root / "usdbrl.csv", root / "out" / "result.csv");
  std::ifstream in(root / "out" / "result.csv");
  const std::string written(std::istreambuf_iterator<char>(in), {});
  assert(written == "date,count,sum,signal\n2024-01-01,3,3,1\n");
  put(root / "di-extra.csv", "date,predicted,auxiliary,label\n2024-01-01,NaN,1,counts\n2024-01-02,1,,\n");
  put(root / "ibov-extra.csv", "date,predicted\n2024-01-01,1\n");
  put(root / "usd-extra.csv", "date,predicted\n2024-01-01,1\n");
  tradeswift::forecast::run_csv(root / "di-extra.csv", root / "ibov-extra.csv", root / "usd-extra.csv", root / "out" / "extra.csv", root / "full.csv");
  std::ifstream extra_in(root / "out" / "extra.csv");
  const std::string extra_written(std::istreambuf_iterator<char>(extra_in), {});
  assert(extra_written == "date,count,sum,signal\n");
  std::ifstream full_in(root / "full.csv");
  const std::string full(std::istreambuf_iterator<char>(full_in), {});
  assert(full == "date,count,sum\n2024-01-01,4,3\n2024-01-02,1,1\n");
  std::filesystem::remove_all(root);
  std::cout << "Forecast consensus tests passed\n";
}
