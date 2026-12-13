#include "daily_returns.hpp"

#include <iostream>
#include <stdexcept>
#include <string>

int main(int argc, char** argv) {
  try {
    if (argc == 4 && std::string(argv[1]) == "--asset") {
      const auto rows = tradeswift::etl::calculate_daily_returns_asset(argv[2], argv[3]);
      std::cout << "daily returns: " << rows.size() << " rows written for " << argv[3] << '\n';
      return 0;
    }
    if (argc != 3) throw std::invalid_argument("Usage: daily-returns <price.csv> <returns.csv> | daily-returns --asset <directory> <asset>");
    const auto rows = tradeswift::etl::calculate_daily_returns_csv(argv[1], argv[2]);
    std::cout << "daily returns: " << rows.size() << " rows written to " << argv[2] << '\n';
    return 0;
  } catch (const std::exception& error) {
    std::cerr << "Daily returns: " << error.what() << '\n';
    return 2;
  }
}
