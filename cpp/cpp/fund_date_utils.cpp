#include "fund_date_utils.hpp"

#include <algorithm>
#include <iomanip>
#include <sstream>
#include <stdexcept>

namespace tradeswift::funds {
namespace {
std::string next_month_same_day(const std::string& date) {
  if(date.size()<10||date[4]!='-'||date[7]!='-')throw std::invalid_argument("date must use YYYY-MM-DD");
  int year=std::stoi(date.substr(0,4)),month=std::stoi(date.substr(5,2)),day=std::stoi(date.substr(8,2));
  if(++month==13){month=1;++year;}
  const bool leap=year%4==0&&(year%100!=0||year%400==0);
  const int days[]={0,31,leap?29:28,31,30,31,30,31,31,30,31,30,31};
  day=std::min(day,days[month]);
  std::ostringstream result;
  result<<std::setw(4)<<std::setfill('0')<<year<<'-'<<std::setw(2)<<month<<'-'<<std::setw(2)<<day;
  return result.str();
}
}

std::vector<FundNavRow> filter_current_month(const std::vector<FundNavRow>& rows,
                                             const std::string& start_date) {
  const auto end=next_month_same_day(start_date);
  std::vector<FundNavRow> result;
  for(const auto& row:rows)if(row.date>=start_date&&row.date<end)result.push_back(row);
  return result;
}

std::vector<FundNavRow> filter_from_date(const std::vector<FundNavRow>& rows,
                                         const std::string& start_date) {
  std::vector<FundNavRow> result;
  for(const auto& row:rows)if(row.date>=start_date)result.push_back(row);
  return result;
}

std::vector<std::string> add_asq(const std::vector<std::string>& cnpjs) {
  auto result=cnpjs;
  if(std::find(result.begin(),result.end(),kAsqCnpj)==result.end())result.push_back(kAsqCnpj);
  return result;
}

std::optional<std::string> find_predecessor_date(const std::vector<std::string>& dates,
                                                 const std::string& target_date) {
  std::optional<std::string> result;
  for(const auto& date:dates)if(date<target_date)result=date;
  return result;
}
}
