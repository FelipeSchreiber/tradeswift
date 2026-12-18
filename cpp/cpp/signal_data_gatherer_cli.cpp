#include "signal_data_gatherer.hpp"

#include <iostream>
#include <sstream>
#include <stdexcept>

namespace {
std::vector<std::string> split(const std::string& value) {
  std::istringstream input(value);
  std::vector<std::string> result;
  std::string item;
  while (std::getline(input, item, ',')) if (!item.empty()) result.push_back(item);
  return result;
}
}
int main(int argc, char** argv) {
  try {
    if (argc != 6) throw std::invalid_argument("Usage: signal-data-gather <input-dir> <output-dir> <signal-substring> <assets-csv> <keywords-csv>");
    const auto assets = split(argv[4]);
    const auto keywords = split(argv[5]);
    std::map<std::string, std::filesystem::path> outputs;
    for (const auto& asset : assets) outputs.emplace(asset, std::filesystem::path(argv[2]) / (asset + "_x_data.csv"));
    const auto rows = tradeswift::etl::gather_signal_data(argv[1], argv[3], outputs, assets, keywords);
    for (const auto& row : rows) std::cout << row.asset << ": " << row.dates << " dates, " << row.columns << " columns -> " << row.output << '\n';
    return 0;
  } catch (const std::exception& error) {
    std::cerr << "Signal data gather: " << error.what() << '\n';
    return 2;
  }
}
