#include "forecast_anomalies.hpp"

#include <iostream>
#include <stdexcept>

int main(int argc, char** argv) {
  try {
    if (argc != 3) throw std::invalid_argument("Usage: forecast-anomalies <forecast-directory> <price-directory>");
    const auto rows = tradeswift::forecast::run_anomalies(argv[1], argv[2]);
    std::cout << "forecast anomalies: " << rows.size() << " dates with all three assets\n";
    return 0;
  } catch (const std::exception& error) {
    std::cerr << "Forecast anomalies: " << error.what() << '\n';
    return 2;
  }
}
