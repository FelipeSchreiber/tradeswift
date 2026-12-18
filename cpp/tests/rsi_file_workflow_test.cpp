#include "../cpp/rsi_file_workflow.hpp"
#include "../cpp/csv.hpp"
#include <cassert>
#include <cmath>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <iterator>

int main() {
  const std::filesystem::path fixture = "tests/fixtures/rsi-workflow";
  const auto output = std::filesystem::temp_directory_path() / "tradeswift-rsi-output.csv";
  assert(tradeswift::indicators::process_rsi_csv(fixture / "prices.csv", output, 3, 30, 70) == 22);
  std::ifstream expected_file(fixture / "signals-reference.csv"), actual_file(output);
  const std::string expected((std::istreambuf_iterator<char>(expected_file)), {});
  const std::string actual((std::istreambuf_iterator<char>(actual_file)), {});
  const auto e = tradeswift::parse_csv(expected), a = tradeswift::parse_csv(actual);
  assert(e.size() == a.size() && e.front() == a.front() && e.size() == 23);
  for (std::size_t i = 1; i < e.size(); ++i) {
    assert(e[i][0] == a[i][0]);
    for (std::size_t j = 1; j < e[i].size(); ++j) {
      if (e[i][j].empty()) assert(a[i][j].empty());
      else assert(std::abs(std::stod(e[i][j]) - std::stod(a[i][j])) < 1e-12);
    }
  }
  std::filesystem::remove(output);
  std::cout << "RSI CSV pandas reference fixture passed\n";
}
