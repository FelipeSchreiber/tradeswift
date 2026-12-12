#include "../cpp/strategy_simulation.hpp"
#include <algorithm>
#include <cmath>
#include <fstream>
#include <iostream>
#include <stdexcept>

using nlohmann::json;

void compare(const json& actual, const json& expected, const std::string& path) {
  if (expected.is_number()) {
    if (!actual.is_number() || std::abs(actual.get<double>() - expected.get<double>()) >
        1e-12 * std::max(1.0, std::abs(expected.get<double>())))
      throw std::runtime_error("numeric mismatch at " + path);
  } else if (expected.is_array()) {
    if (!actual.is_array() || actual.size() != expected.size())
      throw std::runtime_error("array mismatch at " + path);
    for (std::size_t i = 0; i < expected.size(); ++i)
      compare(actual[i], expected[i], path + "[" + std::to_string(i) + "]");
  } else if (expected.is_object()) {
    if (!actual.is_object() || actual.size() != expected.size())
      throw std::runtime_error("object mismatch at " + path);
    for (auto it = expected.begin(); it != expected.end(); ++it) {
      if (!actual.contains(it.key())) throw std::runtime_error("missing " + path + "." + it.key());
      compare(actual.at(it.key()), it.value(), path + "." + it.key());
    }
  } else if (actual != expected) throw std::runtime_error("mismatch at " + path);
}

int main() {
  std::ifstream file("tests/fixtures/strategies-generated.json");
  if (!file) throw std::runtime_error("missing reference fixture");
  json cases = json::parse(file);
  for (const auto& c : cases)
    compare(tradeswift::simulate_strategies(c["n"], c["mu"], c["sigma"], c["seed"]),
            c["strategies"], "strategies");
  bool rejected = false;
  try { tradeswift::simulate_strategies(5040, 0, 5, 42); }
  catch (const std::runtime_error&) { rejected = true; }
  if (!rejected) throw std::runtime_error("invalid simulated return was accepted");
  std::cout << cases.size() << " seeded strategy fixtures passed\n";
}
