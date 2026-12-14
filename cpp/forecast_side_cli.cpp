#include "../third_party/nlohmann/json.hpp"
#include "forecast_selection.hpp"
#include <iostream>
#include <stdexcept>

int main(int argc, char **argv) {
  try {
    if (argc < 3 || argc > 5)
      throw std::invalid_argument(
          "Usage: forecast-side <input_dir> <output_dir> [di|ibov|usdbrl] "
          "[regression|grid|grid-sample]");
    const std::vector<std::string> assets =
        argc >= 4 ? std::vector<std::string>{argv[3]}
                  : std::vector<std::string>{"di", "ibov", "usdbrl"};
    nlohmann::ordered_json report;
    for (const auto &asset : assets) {
      if (asset != "di" && asset != "ibov" && asset != "usdbrl")
        throw std::invalid_argument("unknown asset");
      const auto data = tradeswift::forecast::load_side_data(argv[1], asset);
      if (argc == 5) {
        report[asset] =
            tradeswift::forecast::select_model(data, argv[2], asset, argv[4]);
        continue;
      }
      auto scores = tradeswift::forecast::forecast_side(data, argv[2], asset);
      report[asset] = {{"5", scores.five},
                       {"10", scores.ten},
                       {"test_rows", scores.test_rows},
                       {"holdout", scores.holdout}};
    }
    std::cout << report.dump() << '\n';
    return 0;
  } catch (const std::exception &error) {
    std::cerr << error.what() << '\n';
    return 2;
  }
}
