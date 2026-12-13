#include "hedge_fund_index_signal_files.hpp"
#include <iostream>
#include <stdexcept>
#include <string>

int main(int argc, char** argv) {
  try {
    if (argc != 5 && argc != 6) throw std::invalid_argument("Usage: hedge-fund-index-signal <cdi.csv> <index.csv> <raw.csv> <smoothed.csv> [window]");
    const auto window = argc == 6 ? static_cast<std::size_t>(std::stoul(argv[5])) : 63;
    const auto rows = tradeswift::funds::run_hedge_fund_index_signal_csv(argv[1], argv[2], argv[3], argv[4], window);
    std::cout << "hedge-fund index signal: " << rows << " merged rows written\n";
    return 0;
  } catch (const std::exception& error) {
    std::cerr << "hedge-fund index signal: " << error.what() << '\n';
    return 2;
  }
}
