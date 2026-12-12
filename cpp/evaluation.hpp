#pragma once

#include <string>

namespace tradeswift {
struct EvaluationResponse {
  int status;
  std::string body;
};
EvaluationResponse evaluate(const std::string& body, bool json_input = true);
}
