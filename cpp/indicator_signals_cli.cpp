#include "macd_file_workflow.hpp"
#include "rsi_file_workflow.hpp"
#include "bollinger_file_workflow.hpp"
#include "stochastic_file_workflow.hpp"
#include "cci_file_workflow.hpp"
#include "moving_average_file_workflow.hpp"
#include "adx_file_workflow.hpp"
#include "psar_file_workflow.hpp"
#include "ichimoku_file_workflow.hpp"

#include <filesystem>
#include <iostream>
#include <stdexcept>
#include <string>

int main(int argc, char** argv) {
  try {
    if (argc != 4) throw std::invalid_argument("Usage: indicator-signals <asset> <prices.csv> <new-output-dir>");
    const std::string asset = argv[1];
    if (asset.empty() || asset.find_first_not_of("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_-") != std::string::npos)
      throw std::invalid_argument("Invalid asset name");
    const std::filesystem::path input = argv[2], directory = argv[3];
    if (!std::filesystem::is_regular_file(input)) throw std::invalid_argument("Missing price file");
    if (!std::filesystem::create_directories(directory)) throw std::invalid_argument("Choose a new output directory");
    const auto output = [&](const std::string& name) { return directory / (asset + "_" + name + "_signals.csv"); };
    using namespace tradeswift::indicators;
    process_macd_csv(input, output("macd"));
    process_rsi_csv(input, output("rsi"));
    process_bollinger_csv(input, output("bb"));
    process_stochastic_csv(input, output("stoch"));
    process_cci_csv(input, output("cci"));
    process_moving_average_csv(input, output("ma_slow"));
    process_adx_csv(input, output("adx"));
    process_psar_csv(input, output("psar"));
    process_ichimoku_csv(input, output("ichimoku"));
    std::cout << "Wrote nine signal files to " << directory << '\n';
  } catch (const std::exception& ex) {
    std::cerr << ex.what() << '\n';
    return 2;
  }
}
