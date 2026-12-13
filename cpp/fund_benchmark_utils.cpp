#include "fund_benchmark_utils.hpp"

#include <algorithm>
#include <cmath>
#include <deque>
#include <map>
#include <numeric>
#include <stdexcept>
#include <limits>

namespace tradeswift::funds {
double calculate_information_ratio(const std::vector<FundReturn>& fund,
                                   const std::vector<FundReturn>& benchmark,
                                   bool only_positive,bool only_negative,
                                   const std::vector<ComparisonReturn>& comparison) {
  std::map<std::string,std::vector<double>> benchmark_by_date,comparison_by_date;
  for(const auto& row:benchmark)if(row.percentage_change&&!std::isnan(*row.percentage_change))benchmark_by_date[row.date].push_back(*row.percentage_change);
  for(const auto& row:comparison)if(row.value&&!std::isnan(*row.value))comparison_by_date[row.date].push_back(*row.value);
  std::vector<double> active;double fund_sum=0,benchmark_sum=0;
  for(const auto& row:fund){
    if(!row.percentage_change||std::isnan(*row.percentage_change))continue;
    const auto matches=benchmark_by_date.find(row.date);if(matches==benchmark_by_date.end())continue;
    for(double value:matches->second){
      if(only_positive&&!(value>0))continue;
      if(only_negative&&!(value<0))continue;
      if(!comparison.empty()){
        const auto comparisons=comparison_by_date.find(row.date);if(comparisons==comparison_by_date.end())continue;
        for(double condition:comparisons->second)if(condition<0){active.push_back(*row.percentage_change-value);fund_sum+=*row.percentage_change;benchmark_sum+=value;}
      }else{active.push_back(*row.percentage_change-value);fund_sum+=*row.percentage_change;benchmark_sum+=value;}
    }
  }
  if(active.empty())return std::numeric_limits<double>::quiet_NaN();
  const double n=static_cast<double>(active.size()),difference_mean=std::accumulate(active.begin(),active.end(),0.0)/n;
  double squared=0;for(double value:active)squared+=(value-difference_mean)*(value-difference_mean);
  const double tracking_error=active.size()<2?std::numeric_limits<double>::quiet_NaN():std::sqrt(squared/(n-1))*std::sqrt(252.0);
  return ((fund_sum/n)*252.0-(benchmark_sum/n)*252.0)/tracking_error;
}

std::vector<TreatedIndex> treat_index(const std::vector<IndexValue>& input,
                                      const std::string& baseline_date,
                                      const std::optional<std::string>& remove_after_inclusive) {
  auto rows=input;
  std::stable_sort(rows.begin(),rows.end(),[](const auto& left,const auto& right){return left.date<right.date;});
  std::vector<IndexValue> selected;
  for(const auto& row:rows)if(row.date>=baseline_date&&(!remove_after_inclusive||row.date<=*remove_after_inclusive))selected.push_back(row);
  if(selected.empty())throw std::out_of_range("no benchmark observations at baseline");
  const auto initial=selected.front().value;
  std::vector<TreatedIndex> result;
  std::optional<double> previous;
  for(const auto& row:selected){
    std::optional<double> same_base;
    if(row.value&&initial&&!std::isnan(*row.value)&&!std::isnan(*initial))same_base=*row.value / *initial - 1.0;
    auto effective=row.value;
    if(!effective||std::isnan(*effective))effective=previous;
    std::optional<double> change;
    if(previous&&effective)change=*effective / *previous - 1.0;
    if(row.value&&!std::isnan(*row.value))previous=row.value;
    result.push_back({row.date,row.value,same_base,change});
  }
  return result;
}

std::vector<ExcessReturn> calculate_excess_return(const std::vector<FundReturn>& fund_returns,
                                                  const std::vector<CdiRate>& cdi) {
  std::map<std::string,std::vector<std::optional<double>>> rates;
  for(const auto& row:cdi)rates[row.date].push_back(row.daily_return);
  std::vector<ExcessReturn> result;
  for(const auto& row:fund_returns){
    const auto found=rates.find(row.date);
    if(found==rates.end()||std::any_of(found->second.begin(),found->second.end(),[](const auto& rate){return !rate||std::isnan(*rate);}))
      throw std::invalid_argument("There are dates in table_with_returns without corresponding CDI rates");
    for(const auto& rate:found->second){
      std::optional<double> excess;
      if(row.percentage_change)excess=*row.percentage_change-*rate;
      result.push_back({row.date,excess});
    }
  }
  return result;
}

std::vector<NavVariation> calculate_three_month_variation(const std::vector<NavValue>& input) {
  auto rows=input;
  std::stable_sort(rows.begin(),rows.end(),[](const auto& left,const auto& right){
    if(left.cnpj!=right.cnpj)return left.cnpj<right.cnpj;
    return left.date<right.date;
  });
  std::vector<NavVariation> result;
  std::deque<NavValue> window;
  std::string current_cnpj;
  for(const auto& row:rows){
    if(row.cnpj!=current_cnpj){window.clear();current_cnpj=row.cnpj;}
    window.push_back(row);
    if(window.size()>63)window.pop_front();
    std::optional<double> first,last;
    for(const auto& item:window)if(item.aum&&!std::isnan(*item.aum)){if(!first)first=item.aum;last=item.aum;}
    std::optional<double> variation;
    if(first&&last)variation=*last-*first;
    result.push_back({row.cnpj,row.date,row.aum,variation});
  }
  return result;
}
}
