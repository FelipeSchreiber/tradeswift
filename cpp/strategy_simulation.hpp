#pragma once

#include "evaluation.hpp"
#include "../third_party/nlohmann/json.hpp"

#include <cstdint>
#include <string_view>

namespace tradeswift {
nlohmann::json simulate_strategies(int n, double mu, double sigma, std::uint64_t seed);
EvaluationResponse strategies_response(std::string_view query);
}
