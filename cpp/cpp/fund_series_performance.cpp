#include "fund_series_performance.hpp"

#include <algorithm>
#include <cmath>
#include <stdexcept>

namespace tradeswift::funds {
std::vector<IndexedFundObservation> make_same_base_index(
    const std::vector<FundObservation>& input,const std::optional<std::string>& base_date,
    bool remove_before_base_date,bool base_100) {
  auto rows=input;
  std::stable_sort(rows.begin(),rows.end(),[](const auto& left,const auto& right){return left.date<right.date;});
  if(rows.empty())throw std::out_of_range("cannot normalize an empty fund series");
  const std::string effective_base=base_date.value_or(rows.front().date);
  std::vector<FundObservation> selected;
  for(const auto& row:rows)if(!remove_before_base_date||row.date>=effective_base)selected.push_back(row);
  std::optional<double> initial;
  bool base_found=false;
  for(const auto& row:selected)if(row.date==effective_base){initial=row.quota;base_found=true;break;}
  if(remove_before_base_date&&!selected.empty()){initial=selected.front().quota;base_found=true;}
  if(selected.empty()||!base_found)throw std::out_of_range("base date has no quota row");
  std::vector<IndexedFundObservation> result;
  for(const auto& row:selected){
    std::optional<double> normalized;
    if(row.quota&&initial&&!std::isnan(*row.quota)&&!std::isnan(*initial)){
      double value=*row.quota / *initial * 100.0;
      if(!base_100)value=(value-100.0)/100.0;
      normalized=value;
    }
    result.push_back({row,normalized});
  }
  return result;
}

std::vector<ComparedFund> return_funds_compared(const std::vector<FundObservation>& database,
                                                const std::vector<std::string>& cnpjs) {
  std::vector<ComparedFund> result;
  for(const auto& cnpj:cnpjs){
    std::vector<FundObservation> rows;
    for(const auto& row:database)if(row.cnpj==cnpj)rows.push_back(row);
    const auto indexed=make_same_base_index(rows,std::nullopt,true,false);
    std::optional<double> previous;
    for(const auto& row:indexed){
      auto effective=row.observation.quota;
      if(!effective||std::isnan(*effective))effective=previous;
      std::optional<double> change;
      if(previous&&effective)change=*effective / *previous - 1.0;
      if(row.observation.quota&&!std::isnan(*row.observation.quota))previous=row.observation.quota;
      result.push_back({cnpj,row.observation.date,row.observation.fund_name,change,row.same_base_quota});
    }
  }
  return result;
}
}
