#pragma once

#include "evaluation.hpp"

namespace tradeswift {
EvaluationResponse hedge_fund_aum_response();
EvaluationResponse hedge_fund_table_response();
EvaluationResponse hedge_fund_performance_response(const std::string& route);
}
