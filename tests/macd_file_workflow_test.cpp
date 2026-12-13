#include "../cpp/macd_file_workflow.hpp"
#include "../cpp/csv.hpp"
#include <cassert>
#include <cmath>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <iterator>

int main() {
  const std::filesystem::path fixture = "tests/fixtures/macd-workflow";
  const auto output = std::filesystem::temp_directory_path() / "tradeswift-macd-output.csv";
  assert(tradeswift::indicators::process_macd_csv(fixture / "prices.csv", output, 3, 5, 2) == 15);
  std::ifstream expected_file(fixture / "signals-reference.csv"), actual_file(output);
  const std::string expected((std::istreambuf_iterator<char>(expected_file)), {});
  const std::string actual((std::istreambuf_iterator<char>(actual_file)), {});
  const auto e = tradeswift::parse_csv(expected), a = tradeswift::parse_csv(actual);
  assert(e.size() == a.size() && e.front() == a.front());
  assert(e.size() == 16);
  for (std::size_t i = 1; i < e.size(); ++i) {
    assert(e[i][0] == a[i][0] && e[i][5] == a[i][5]);
    for (std::size_t j = 1; j < e[i].size(); ++j) {
      if (e[i][j].empty()) { assert(a[i][j].empty()); continue; }
      assert(std::abs(std::stod(e[i][j]) - std::stod(a[i][j])) < 1e-12);
    }
  }
  std::filesystem::remove(output);
  std::cout << "MACD CSV pandas reference fixture passed\n";
}
