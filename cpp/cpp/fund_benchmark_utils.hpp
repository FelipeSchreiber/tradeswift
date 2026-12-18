#pragma once

#include <optional>
#include <string>
#include <vector>

namespace tradeswift::funds {
struct IndexValue { std::string date; std::optional<double> value; };
struct TreatedIndex { std::string date; std::optional<double> value, same_base_value, percentage_change; };
struct FundReturn { std::string date; std::optional<double> percentage_change; };
struct ComparisonReturn { std::string date; std::optional<double> value; };
struct CdiRate { std::string date; std::optional<double> daily_return; };
struct ExcessReturn { std::string date; std::optional<double> value; };
struct NavValue { std::string cnpj, date; std::optional<double> aum; };
struct NavVariation { std::string cnpj, date; std::optional<double> aum, three_month_variation; };

double calculate_information_ratio(const std::vector<FundReturn>& fund,
                                   const std::vector<FundReturn>& benchmark,
                                   bool only_positive = false, bool only_negative = false,
                                   const std::vector<ComparisonReturn>& comparison = {});

std::vector<TreatedIndex> treat_index(const std::vector<IndexValue>& rows,
                                      const std::string& baseline_date,
                                      const std::optional<std::string>& remove_after_inclusive = std::nullopt);
std::vector<ExcessReturn> calculate_excess_return(const std::vector<FundReturn>& fund_returns,
                                                  const std::vector<CdiRate>& cdi);
std::vector<NavVariation> calculate_three_month_variation(const std::vector<NavValue>& rows);
}
