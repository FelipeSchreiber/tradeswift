#pragma once
#include "evaluation.hpp"
#include <string_view>
namespace tradeswift {
EvaluationResponse valuation_credit_companies(std::string_view query);
EvaluationResponse valuation_credit_balance_sheet(std::string_view query);
}
