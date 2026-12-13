#include "balance_sheet_processor.hpp"

#include "cvm_financial_utils.hpp"

#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdlib>
#include <map>
#include <set>
#include <tuple>

namespace tradeswift::cvm {
namespace {
const std::set<std::string> level3_accounts{"1.01.01","1.01.02","2.01.04","2.02.01"};
std::string trim(std::string text) {
  const auto first=text.find_first_not_of(" \t\r\n\f\v");
  if(first==std::string::npos)return "";
  return text.substr(first,text.find_last_not_of(" \t\r\n\f\v")-first+1);
}
double version(const std::string& text) {
  char* end=nullptr;
  const double result=std::strtod(text.c_str(),&end);
  return end==text.c_str()||*end!='\0'||std::isnan(result)?1.0:result;
}
std::string refer_sort_key(const std::string& date) { return date.empty()?std::string(1,static_cast<char>(0xff)):date; }
std::string quarter(const std::string& date) {
  const int year=std::stoi(date.substr(0,4)), month=std::stoi(date.substr(5,2));
  return std::to_string(year)+"T"+std::to_string((month-1)/3+1);
}
}

std::vector<BalanceRow> build_balance_sheet(const std::vector<BalanceInput>& input) {
  struct Candidate { std::size_t original; const BalanceInput* row; int level; double amount; };
  std::vector<Candidate> candidates;
  for(std::size_t i=0;i<input.size();++i){
    const auto& row=input[i];
    std::string order=row.order;
    std::transform(order.begin(),order.end(),order.begin(),[](unsigned char c){return static_cast<char>(std::toupper(c));});
    if(order.rfind("PEN",0)==0)continue;
    std::string standardized=row.standardized;
    std::transform(standardized.begin(),standardized.end(),standardized.begin(),[](unsigned char c){return static_cast<char>(std::toupper(c));});
    if(standardized!="S")continue;
    const int level=static_cast<int>(std::count(row.account_code.begin(),row.account_code.end(),'.'))+1;
    if(level>2&&level3_accounts.find(row.account_code)==level3_accounts.end())continue;
    const auto amount=to_reais(row.value,row.currency_scale);
    if(!amount||std::isnan(*amount)||row.end_date.empty())continue;
    candidates.push_back({i,&row,level,*amount});
  }
  std::stable_sort(candidates.begin(),candidates.end(),[](const auto& left,const auto& right){
    const auto left_date=refer_sort_key(left.row->refer_date),right_date=refer_sort_key(right.row->refer_date);
    if(left_date!=right_date)return left_date<right_date;
    return version(left.row->version)<version(right.row->version);
  });
  using Key=std::tuple<std::string,std::string,std::string,std::string,std::string>;
  std::map<Key,std::size_t> latest;
  for(std::size_t i=0;i<candidates.size();++i){const auto& row=*candidates[i].row;latest[{row.cvm_code,row.scope,row.side,row.end_date,row.account_code}]=i;}
  std::vector<BalanceRow> result;
  for(std::size_t i=0;i<candidates.size();++i){
    const auto& candidate=candidates[i];const auto& row=*candidate.row;
    if(latest.at({row.cvm_code,row.scope,row.side,row.end_date,row.account_code})!=i)continue;
    result.push_back({row.cnpj,trim(row.cvm_code),trim(row.company_name),row.scope,row.side,row.end_date,
        quarter(row.end_date),row.account_code,trim(row.account_description),candidate.level,
        is_equity_description(row.account_description),candidate.amount});
  }
  std::stable_sort(result.begin(),result.end(),[](const auto& left,const auto& right){
    return std::tie(left.company_name,left.scope,left.side,left.end_date,left.account_code)<
           std::tie(right.company_name,right.scope,right.side,right.end_date,right.account_code);
  });
  return result;
}

std::vector<CompanySummary> balance_sheet_companies_index(const std::vector<BalanceRow>& rows) {
  std::map<std::string,std::vector<const BalanceRow*>> groups;
  for(const auto& row:rows)groups[row.cvm_code].push_back(&row);
  std::vector<CompanySummary> result;
  for(const auto& [cvm,group]:groups){
    std::set<std::string> dates,scopes;
    std::string first,last;
    for(const auto* row:group){dates.insert(row->end_date);scopes.insert(row->scope);if(first.empty()||row->end_date<first)first=row->end_date;if(last.empty()||row->end_date>last)last=row->end_date;}
    std::string scope_list;
    for(const auto& scope:scopes){if(!scope_list.empty())scope_list+=',';scope_list+=scope;}
    result.push_back({cvm,group.front()->cnpj,group.front()->company_name,static_cast<int>(dates.size()),first,last,scope_list});
  }
  std::stable_sort(result.begin(),result.end(),[](const auto& left,const auto& right){return left.company_name<right.company_name;});
  return result;
}
}
