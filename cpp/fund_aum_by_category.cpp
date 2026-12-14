#include "fund_aum_by_category.hpp"

#include <algorithm>
#include <cctype>
#include <cmath>
#include <map>
#include <tuple>

namespace tradeswift::funds {
namespace {
std::string month_of(const std::string& date) { return date.substr(0, 7); }
std::string lower_ascii(std::string text) {
  std::transform(text.begin(), text.end(), text.begin(), [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
  return text;
}
std::optional<double> clipped_min(std::optional<double> left, std::optional<double> right) {
  // The left join fills absent CDA holdings with zero before the row-wise minimum.
  if (!right || std::isnan(*right)) right = 0.0;
  if (!left || std::isnan(*left)) return std::max(0.0,*right);
  return std::max(0.0,std::min(*left,*right));
}
std::optional<double> subtract_clip(std::optional<double> total, std::optional<double> amount) {
  if (!total || std::isnan(*total) || !amount || std::isnan(*amount)) return std::nullopt;
  return std::max(0.0,*total-*amount);
}
std::pair<std::string,std::string> key(const std::string& cnpj,const std::string& month) { return {cnpj,month}; }
}

std::vector<FundSnapshot> closing_snapshots(const std::vector<SnapshotInput>& rows) {
  using Key=std::pair<std::string,std::string>;
  std::map<Key,std::size_t> selected;
  for(std::size_t i=0;i<rows.size();++i) {
    auto [it,first]=selected.try_emplace(Key{rows[i].cnpj,month_of(rows[i].date)},i);
    if(!first && rows[it->second].date<=rows[i].date) it->second=i;
  }
  std::vector<std::size_t> order;
  for(const auto& [group,index]:selected){(void)group;order.push_back(index);}
  std::stable_sort(order.begin(),order.end(),[&](std::size_t left,std::size_t right){
    if(rows[left].date!=rows[right].date)return rows[left].date<rows[right].date;
    return left<right;
  });
  std::vector<FundSnapshot> result;
  for(auto index:order){const auto& row=rows[index];result.push_back({row.cnpj,row.date,month_of(row.date),row.corrected_type});}
  return result;
}

std::vector<NavSnapshot> attach_patrimony(const std::vector<FundSnapshot>& snapshots,
                                          const std::vector<NavSnapshot>& source_rows) {
  using Key=std::pair<std::string,std::string>;
  std::map<Key,std::optional<double>> values;
  for(const auto& row:source_rows) values.emplace(Key{row.cnpj,row.date},row.aum);
  std::vector<NavSnapshot> result;
  for(const auto& row:snapshots){const auto found=values.find({row.cnpj,row.date});result.push_back({row.cnpj,row.date,row.year_month,row.corrected_type,found==values.end()?std::nullopt:found->second});}
  return result;
}

std::map<std::pair<std::string,std::string>,double> monthly_cotas_totals(const std::vector<CdaPosition>& rows) {
  std::map<std::pair<std::string,std::string>,double> totals;
  for(const auto& row:rows){
    if(lower_ascii(row.application_type).find("cotas de fundo")==std::string::npos||!row.market_value||std::isnan(*row.market_value))continue;
    totals[key(row.investor,month_of(row.date))]+=*row.market_value;
  }
  return totals;
}

std::vector<AumCategoryRow> split_feeders_by_month(
    const std::vector<AumCategoryRow>& rows,const std::map<std::pair<std::string,std::string>,double>& monthly_cotas) {
  std::vector<AumCategoryRow> result,feeders;
  for(const auto& row:rows){if(row.feeder)feeders.push_back(row);else result.push_back(row);}
  for(const auto& row:feeders){const auto found=monthly_cotas.find(key(row.cnpj,row.year_month));const auto cotas=found==monthly_cotas.end()?std::nullopt:std::optional<double>(found->second);const auto amount=clipped_min(row.aum,cotas);const auto remainder=subtract_clip(row.aum,amount);if(remainder&&*remainder>0.0)result.push_back({row.cnpj,row.year_month,row.category,row.role,true,remainder});}
  return result;
}

std::vector<AumCategoryRow> split_fof_by_month(
    const std::vector<AumCategoryRow>& rows,const std::map<std::pair<std::string,std::string>,double>& monthly_cotas) {
  std::vector<AumCategoryRow> result,fofs;
  for(const auto& row:rows){if(row.role=="Principal (diversificado)")fofs.push_back(row);else result.push_back(row);}
  for(const auto& row:fofs){const auto found=monthly_cotas.find(key(row.cnpj,row.year_month));const auto cotas=found==monthly_cotas.end()?std::nullopt:std::optional<double>(found->second);const auto amount=clipped_min(row.aum,cotas);const auto remainder=subtract_clip(row.aum,amount);if(amount&&*amount>0.0)result.push_back({row.cnpj,row.year_month,kFofCategory,row.role,false,amount});if(remainder&&*remainder>0.0)result.push_back({row.cnpj,row.year_month,row.category,row.role,false,remainder});}
  return result;
}
}
