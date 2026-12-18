#include "../cpp/data_lake.hpp"
#include <cassert>
#include <filesystem>
#include <fstream>
#include <iostream>

int main() {
  const auto base = std::filesystem::temp_directory_path() / "tradeswift-data-lake-test";
  std::filesystem::remove_all(base);
  {
    tradeswift::DataLake lake(base / "lake");
    const auto asset = lake.get_path("funds", "cdi_data");
    assert(asset == base / "lake/funds/cdi_data.parquet");
    assert(std::filesystem::is_directory(base / "lake/funds"));
    assert(lake.repr() == "DataLake(root=" + (base / "lake").string() + ")");
    { std::ofstream output(asset); output << "data"; }
    lake.clear();
    assert(std::filesystem::is_directory(lake.root()));
    assert(!std::filesystem::exists(asset));
  }
  std::filesystem::remove_all(base);
  std::cout << "DataLake path and clear tests passed\n";
}
