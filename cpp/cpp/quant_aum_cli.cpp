#include "quant_aum_files.hpp"
#include <iostream>
#include <stdexcept>

int main(int argc, char** argv) {
  try {
    if (argc != 5) throw std::invalid_argument("Usage: quant-aum <funds.csv> <combined_data.csv> <output.csv> <output.json>");
    const auto rows = tradeswift::funds::run_quant_aum_csv(argv[1], argv[2], argv[3], argv[4]);
    std::cout << "quant AUM: " << rows.size() << " dates written to " << argv[3] << " and " << argv[4] << '\n';
    return 0;
  } catch (const std::exception& error) {
    std::cerr << "quant AUM: " << error.what() << '\n';
    return 2;
  }
}
