#pragma once

#include "evaluation.hpp"
#include <string_view>

namespace tradeswift {
EvaluationResponse portfolio_catalog_response();
EvaluationResponse portfolio_assets_response(std::string_view query);
EvaluationResponse portfolio_optimize_response(std::string_view body);
EvaluationResponse portfolio_run_response(std::string_view body);
}
