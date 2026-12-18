#include "forecast_consensus.hpp"

#include <iostream>
#include <stdexcept>

int main(int argc, char** argv) {
  try {
    if (argc != 5 && argc != 6) throw std::invalid_argument("Usage: forecast-consensus <di.csv> <ibov.csv> <usdbrl.csv> <output.csv> [history.csv]");
    const auto rows = tradeswift::forecast::run_csv(argv[1], argv[2], argv[3], argv[4], argc == 6 ? argv[5] : "");
    std::size_t complete = 0;
    for (const auto& row : rows) if (row.signal) ++complete;
    std::cout << "forecast consensus: " << complete << " complete dates written\n";
    return 0;
  } catch (const std::exception& error) {
    std::cerr << "Forecast consensus: " << error.what() << '\n';
    return 2;
  }
}
