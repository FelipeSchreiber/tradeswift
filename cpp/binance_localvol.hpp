#pragma once
#include "evaluation.hpp"
#include <string_view>
namespace tradeswift {
EvaluationResponse binance_localvol_surface_response(const std::string& body);
EvaluationResponse binance_localvol_decompose_response(const std::string& body);
EvaluationResponse binance_simulation_response(const std::string& body);
}
