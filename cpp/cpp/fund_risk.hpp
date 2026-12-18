#pragma once
#include <string>
#include <vector>

namespace tradeswift::funds {
using RiskMatrix = std::vector<std::vector<double>>;
RiskMatrix ewma_covariance(const RiskMatrix &returns, double decay = .94);
RiskMatrix ewma_risk_measure(const RiskMatrix &returns, double decay = .94,
                             const std::string &output = "var");
std::vector<RiskMatrix> daily_ewma_covariances(const RiskMatrix &returns,
                                               double decay = .94);
} // namespace tradeswift::funds
