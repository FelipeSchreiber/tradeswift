#pragma once

#include "evaluation.hpp"
#include <string>

namespace tradeswift {
std::string market_defaults(bool extended);
EvaluationResponse surface_response(const std::string& body, bool json_input, bool extended = false);
EvaluationResponse observed_vol_response(const std::string& body, bool json_input);
}
