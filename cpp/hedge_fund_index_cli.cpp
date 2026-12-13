#include "hedge_fund_index_files.hpp"
#include <iostream>
#include <stdexcept>

int main(int argc, char** argv) {
  try {
    if (argc != 3) throw std::invalid_argument("Usage: hedge-fund-index <nav.csv> <index.csv>");
    const auto rows = tradeswift::funds::run_hedge_fund_index_csv(argv[1], argv[2]);
    std::cout << "hedge-fund index: " << rows.size() << " rows written to " << argv[2] << '\n';
    return 0;
  } catch (const std::exception& error) {
    std::cerr << "hedge-fund index: " << error.what() << '\n';
    return 2;
  }
}
