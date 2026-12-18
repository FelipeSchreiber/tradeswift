#pragma once

#include <string_view>
#include "evaluation.hpp"

namespace tradeswift {
EvaluationResponse openbb_history(std::string_view query);
}
