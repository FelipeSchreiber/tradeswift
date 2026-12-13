#pragma once

#include "../third_party/nlohmann/json.hpp"

#include <map>
#include <string>
#include <vector>

namespace tradeswift {
struct StrategyReturnPoint {
  std::string date;
  double value{};
};

struct StrategyObject {
  std::string id, name, model, description;
  std::map<std::string, double> params;
  std::vector<StrategyReturnPoint> returns;

  static StrategyObject from_json(const nlohmann::json& value);
  nlohmann::json to_json() const;
  std::vector<nlohmann::json> to_table() const;
};

StrategyObject make_strategy(std::string id, std::string name, std::string model,
                             std::string description, std::map<std::string, double> params,
                             const std::vector<std::string>& dates,
                             const std::vector<double>& returns);
nlohmann::json strategy_json_schema();
}
