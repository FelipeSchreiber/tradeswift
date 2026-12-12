#pragma once

#include "evaluation.hpp"
#include <string>

namespace tradeswift {
EvaluationResponse surface_response(const std::string& body, bool json_input);
EvaluationResponse observed_vol_response(const std::string& body, bool json_input);
}
