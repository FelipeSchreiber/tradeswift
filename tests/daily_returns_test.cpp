#include "../cpp/daily_returns.hpp"

#include <cassert>
#include <cmath>
#include <iostream>
#include <fstream>
#include <filesystem>
#include <iterator>

int main() {
  using tradeswift::etl::PricePoint;
  const auto actual = tradeswift::etl::calculate_daily_returns({
      {"d0",100.0},{"d1",110.0},{"d2",std::nullopt},{"d3",121.0},{"d4",110.0}});
  assert(actual.size() == 4);
  assert(actual[0].date == "d1" && std::abs(actual[0].value - .1) < 1e-12);
  assert(actual[1].date == "d2" && actual[1].value == 0);
  assert(actual[2].date == "d3" && std::abs(actual[2].value - .1) < 1e-12);
  assert(actual[3].date == "d4" && std::abs(actual[3].value - (110.0/121.0-1)) < 1e-12);
  const auto root = std::filesystem::temp_directory_path() / "tradeswift-policy-split-test";
  std::filesystem::remove_all(root);
  std::filesystem::create_directories(root);
  const auto input = root / "policy.csv";
  { std::ofstream out(input); out << "date,unused,copom,fomc\n2024-01-01,x,1,0\n2024-02-01,y,0,-1\n"; }
  const auto split = tradeswift::etl::split_policy_signals(input, root / "out");
  auto read = [](const std::filesystem::path& path) {
    std::ifstream in(path); return std::string(std::istreambuf_iterator<char>(in), {});
  };
  assert(read(split.copom) == "date,signal\n2024-01-01,1\n2024-02-01,0\n");
  assert(read(split.fomc) == "date,signal\n2024-01-01,0\n2024-02-01,-1\n");
  using tradeswift::etl::DifferenceRow;
  const auto differences = tradeswift::etl::first_difference({
      {"d0", {{"a", 4.0}, {"b", 1.0}}},
      {"d1", {{"a", 7.0}, {"b", std::nullopt}}},
      {"d2", {{"a", std::nullopt}, {"b", 8.0}}}}, {"a", "b"});
  assert(differences.size() == 3 && differences[0].date == "d0");
  assert(!differences[0].values.at("a"));
  assert(differences[1].values.at("a") == 3.0 && !differences[1].values.at("b"));
  assert(!differences[2].values.at("a") && !differences[2].values.at("b"));
  const auto bars = tradeswift::etl::aggregate_daily_ohlc({
      {"2024-01-02", "2024-01-02T15:00", 12.0, 14.0, 11.0, 13.0},
      {"2024-01-01", "2024-01-01T10:00", 8.0, 10.0, 7.0, 9.0},
      {"2024-01-01", "2024-01-01T09:00", 6.0, 11.0, 5.0, 8.0},
      {"2024-01-01", "2024-01-01T11:00", 9.0, std::nullopt, 6.0, std::nullopt}});
  assert(bars.size() == 2 && bars[0].date == "2024-01-01");
  assert(bars[0].open == 6.0 && bars[0].high == 11.0 && bars[0].low == 5.0 && !bars[0].close);
  assert(bars[1].open == 12.0 && bars[1].high == 14.0 && bars[1].low == 11.0 && bars[1].close == 13.0);
  std::filesystem::remove_all(root);
  std::cout << "ETL daily returns tests passed\n";
}
