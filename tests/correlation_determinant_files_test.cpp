#include "../cpp/correlation_determinant_files.hpp"
#include "../cpp/csv.hpp"
#include <algorithm>
#include <cassert>
#include <cmath>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <iterator>

int main() {
  const std::filesystem::path input = "tests/fixtures/determinant-workflow";
  const auto output = std::filesystem::temp_directory_path() / "tradeswift-rolling-determinant.csv";
  const auto rows = tradeswift::anomaly_measures::run_correlation_determinant_files(input, output, 2);
  assert(rows.size() == 10);
  assert(rows[0].date == "2024-01-01" && !rows[0].determinant);
  assert(rows[1].date == "2024-01-02" && std::abs(*rows[1].determinant - .8975) < 1e-14);
  assert(std::abs(*rows[4].determinant - .8255) < 1e-14);
  assert(std::abs(*rows[9].determinant - .669) < 1e-14);
  std::ifstream file(output); const std::string csv((std::istreambuf_iterator<char>(file)), {});
  assert(csv.rfind("date,di_ibov,di_usdbrl,ibov_usdbrl,Rolling_Determinant\n2024-01-01,0.1,0.15,0.05,\n", 0) == 0);
  assert(std::count(csv.begin(), csv.end(), '\n') == 11);
  std::ifstream reference(input / "rolling_determinant-reference.csv");
  const std::string expected((std::istreambuf_iterator<char>(reference)), {});
  const auto actual_rows = tradeswift::parse_csv(csv);
  const auto expected_rows = tradeswift::parse_csv(expected);
  assert(actual_rows.size() == expected_rows.size());
  for (std::size_t i = 1; i < expected_rows.size(); ++i) {
    assert(actual_rows[i][0] == expected_rows[i][0]);
    for (std::size_t j = 1; j < 4; ++j)
      assert(std::abs(std::stod(actual_rows[i][j]) - std::stod(expected_rows[i][j])) < 1e-15);
    if (expected_rows[i][4].empty()) assert(actual_rows[i][4].empty());
    else assert(std::abs(std::stod(actual_rows[i][4]) - std::stod(expected_rows[i][4])) < 1e-12);
  }
  bool rejected = false;
  try { (void)tradeswift::anomaly_measures::run_correlation_determinant_files(input, output, 0); }
  catch (const std::invalid_argument&) { rejected = true; }
  assert(rejected);
  std::filesystem::remove(output);
  std::cout << "Rolling correlation determinant pandas-merge fixture passed\n";
}
