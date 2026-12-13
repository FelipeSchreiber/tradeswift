#pragma once

#include "evaluation.hpp"

#include <string_view>

namespace tradeswift {
EvaluationResponse cvm_funds_response(std::string_view query);
EvaluationResponse cvm_fund_response(std::string_view query);
}
