#pragma once
#include <optional>
#include <string>
#include <vector>

#include "evaluation.hpp"

namespace tradeswift {
struct IbovHolding {
  std::string ticker, code, company, sector, match;
  bool financial;
  std::optional<double> weight, position;
};

struct IbovComposition {
  std::string date;
  std::vector<IbovHolding> holdings;
};

IbovComposition load_ibov_composition();
EvaluationResponse ibov_composition_response();
}  // namespace tradeswift
