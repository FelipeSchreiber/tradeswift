#pragma once
#include "evaluation.hpp"
#include <string_view>
namespace tradeswift {
EvaluationResponse other_data_status_response();
EvaluationResponse other_data_plan_response(std::string_view query);
EvaluationResponse other_data_pull_response(std::string_view body);
}
