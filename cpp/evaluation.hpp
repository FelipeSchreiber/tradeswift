#pragma once

#include "../third_party/nlohmann/json.hpp"

#include <string>
#include <utility>
#include <vector>

namespace tradeswift {
struct EvaluationResponse {
  int status;
  std::string body;
};
EvaluationResponse evaluate(const std::string& body, bool json_input = true);
std::vector<double> equity_curve(const std::vector<double>& returns);
std::vector<double> drawdown_series(const std::vector<double>& returns);
nlohmann::ordered_json compute_metrics(const std::vector<double>& returns, int frequency = 252);
double total_return(const std::vector<double>& returns);
double annualized_return(const std::vector<double>& returns, int frequency = 252);
double annualized_vol(const std::vector<double>& returns, int frequency = 252);
double downside_vol(const std::vector<double>& returns, int frequency = 252);
double sharpe_ratio(const std::vector<double>& returns, int frequency = 252);
double sortino_ratio(const std::vector<double>& returns, int frequency = 252);
double max_drawdown(const std::vector<double>& returns);
double calmar_ratio(const std::vector<double>& returns, int frequency = 252);
double value_at_risk(const std::vector<double>& returns, double alpha = 0.05);
double conditional_var(const std::vector<double>& returns, double alpha = 0.05);
double worst_return(const std::vector<double>& returns);
double mdd_vol_ratio(const std::vector<double>& returns, int frequency = 252);
double hit_ratio(const std::vector<double>& returns);
double omega_ratio(const std::vector<double>& returns, double threshold = 0.0);
double skewness(const std::vector<double>& returns);
double excess_kurtosis(const std::vector<double>& returns);
nlohmann::ordered_json metrics_by_period(const std::vector<std::string>& dates,
                                         const std::vector<double>& returns,
                                         int frequency = 252, const std::string& by = "year");
nlohmann::ordered_json metrics_for_range(const std::vector<std::string>& dates,
                                         const std::vector<double>& returns,
                                         const std::string& start = {}, const std::string& end = {},
                                         int frequency = 252);
std::pair<nlohmann::ordered_json, nlohmann::ordered_json> drawdown_episodes(
    const std::vector<double>& equity, const std::vector<std::string>& dates,
    std::size_t top_n = 10);
}
