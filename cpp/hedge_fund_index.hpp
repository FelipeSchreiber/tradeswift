#pragma once
#include <optional>
#include <string>
#include <vector>
namespace tradeswift::funds {
struct NavObservation { std::string fund,date; std::optional<double> quota; };
struct NavReturn { std::string fund,date; std::optional<double> quota; double nav_returns; };
struct FundReturn { std::string fund,date; std::optional<double> quota,daily_returns,squared_returns,ewma_volatility; };
struct IndexReturn { std::string date; double value; };
struct EquityPoint { std::string date; double returns,equity_curve; };
std::vector<NavReturn> calculate_nav_returns(const std::vector<NavObservation>& rows);
std::vector<FundReturn> calculate_ewma_volatility(std::vector<NavObservation> rows,double lambda_value=.94);
std::vector<IndexReturn> create_risk_parity_index(const std::vector<FundReturn>& rows);
std::vector<IndexReturn> create_risk_parity_index_with_correlation(const std::vector<FundReturn>& rows);
std::vector<EquityPoint> generate_equity_curve(const std::vector<IndexReturn>& returns,double initial_value=100);
}
