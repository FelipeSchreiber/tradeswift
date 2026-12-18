#pragma once
#include "evaluation.hpp"
#include <string_view>
namespace tradeswift {
EvaluationResponse binance_status_response();
EvaluationResponse binance_options_chain_response(std::string_view query);
}
