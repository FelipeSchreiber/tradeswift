#pragma once
#include "evaluation.hpp"
#include <string>

namespace tradeswift {
EvaluationResponse interpolation_response(const std::string& body);
EvaluationResponse local_vol_surface_response(const std::string& body);
EvaluationResponse local_vol_decompose_response(const std::string& body);
EvaluationResponse local_vol_price_response(const std::string& body);
EvaluationResponse greeks_response(const std::string& body);
EvaluationResponse simulation_response(const std::string& body);
EvaluationResponse price_response(const std::string& body);
}
