#include "indicator_strategies.hpp"

#include <filesystem>
#include <iostream>
#include <stdexcept>
#include <string>

int main(int argc, char** argv) {
  try {
    if (argc != 4) throw std::invalid_argument("Usage: indicator-signals <asset> <prices.csv> <new-output-dir>");
    const auto batch = tradeswift::indicators::build_all(argv[1], argv[2], argv[3]);
    std::cout << "Wrote " << batch.size() << " signal and portfolio pairs to " << argv[3] << std::endl;
  } catch (const std::exception& ex) {
    std::cerr << ex.what() << '\n';
    return 2;
  }
}
