#include "../cpp/strategy_object.hpp"

#include <cassert>
#include <stdexcept>
#include <string>

using tradeswift::make_strategy;

int main() {
  const auto strategy = make_strategy(
      "s", "S", "M", "", {{"k", 1.0}},
      {"2025-01-02", "2025-01-03", "2025-01-06"}, {0.01, -0.02});
  const auto json = strategy.to_json();
  assert(strategy.returns.size() == 2); // Python zip truncates to the shorter vector.
  assert(json["returns"][0]["date"] == "2025-01-02");
  assert(json["returns"][0]["return"] == 0.01);
  assert(!json["returns"][0].contains("ret"));
  const auto table = strategy.to_table();
  assert(table.size() == 2 && table[1]["return"] == -0.02);

  const auto schema = tradeswift::strategy_json_schema();
  assert(schema["$defs"]["ReturnPoint"]["properties"].contains("return"));
  assert(!schema["$defs"]["ReturnPoint"]["properties"].contains("ret"));
  assert(schema["properties"]["returns"]["minItems"] == 2);
  assert(schema["additionalProperties"] == false);

  const auto parsed = tradeswift::StrategyObject::from_json(
      {{"id", "s"}, {"name", "S"}, {"model", "M"},
       {"params", {{"k", "1.25"}}},
       {"returns", {{{"date", 1735776000}, {"ret", 0.01}},
                    {{"date", "2025-01-03T00:00:00+23:00"}, {"return", -0.02}}}}});
  assert(parsed.description.empty() && parsed.params.at("k") == 1.25);
  assert(parsed.to_json()["returns"][0]["return"] == 0.01);
  bool extra_rejected = false;
  try {
    (void)tradeswift::StrategyObject::from_json(
        {{"id", "s"}, {"name", "S"}, {"model", "M"}, {"extra", 1},
         {"returns", {{{"date", "2025-01-02"}, {"return", 0}},
                      {{"date", "2025-01-03"}, {"return", 0}}}}});
  } catch (const std::invalid_argument&) { extra_rejected = true; }
  assert(extra_rejected);
  bool time_rejected = false;
  try {
    (void)tradeswift::StrategyObject::from_json(
        {{"id", "s"}, {"name", "S"}, {"model", "M"},
         {"returns", {{{"date", "2025-01-02T08:00:00Z"}, {"return", 0}},
                      {{"date", "2025-01-03"}, {"return", 0}}}}});
  } catch (const std::invalid_argument&) { time_rejected = true; }
  assert(time_rejected);

  auto rejects = [](const std::vector<std::string>& dates,
                    const std::vector<double>& values) {
    try {
      (void)make_strategy("s", "S", "M", "", {}, dates, values);
    } catch (const std::invalid_argument&) {
      return true;
    }
    return false;
  };
  assert(rejects({"2025-01-02", "2025-01-03"}, {0.0, -1.0}));
  assert(rejects({"2025-01-02", "2025-01-02"}, {0.0, 0.01}));
  assert(rejects({"2025-02-30", "2025-03-01"}, {0.0, 0.01}));
  assert(rejects({"2025-01-02"}, {0.0}));
}
