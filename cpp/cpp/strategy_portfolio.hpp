#pragma once

#include "../third_party/nlohmann/json.hpp"

#include <optional>
#include <string>
#include <vector>

namespace tradeswift {
using StrategyJson = nlohmann::ordered_json;

std::vector<StrategyJson> compute_returns_from_signal(
    const std::vector<StrategyJson>& rows,
    const std::string& price_column = "C",
    const std::string& signal_column = "signal");

struct Portfolio {
  std::string name;
  std::vector<StrategyJson> data;
  StrategyJson metadata = StrategyJson::object();

  Portfolio() = default;
  Portfolio(std::string name, std::vector<StrategyJson> data,
            StrategyJson metadata = StrategyJson::object());
  std::vector<StrategyJson> cumulative_returns() const;
};

struct Strategy {
  std::string name;
  std::string asset;
  std::string indicator;
  Portfolio portfolio;
  StrategyJson params = StrategyJson::object();
  std::optional<std::vector<StrategyJson>> signals;

  std::string save(const std::string& path) const;
  static Strategy load(const std::string& path);
};
}
