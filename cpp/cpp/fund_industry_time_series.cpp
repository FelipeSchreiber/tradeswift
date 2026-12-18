#include "fund_industry_time_series.hpp"

#include "csv.hpp"

#include <algorithm>
#include <cctype>
#include <ctime>
#include <fstream>
#include <map>
#include <optional>
#include <stdexcept>

namespace tradeswift::funds {
namespace {
using Day=long long;
std::optional<Day> parse_date(std::string value){
  value.erase(std::remove_if(value.begin(),value.end(),[](unsigned char c){return std::isspace(c);}),value.end());
  if(value.size()>=10&&value[4]=='-'&&value[7]=='-')value=value.substr(0,10);
  else if(value.size()>=10&&value[2]=='/'&&value[5]=='/')value=value.substr(6,4)+"-"+value.substr(3,2)+"-"+value.substr(0,2);
  else return std::nullopt;
  std::tm tm{};char* end=strptime(value.c_str(),"%Y-%m-%d",&tm);if(!end||*end!='\0')return std::nullopt;
  const auto seconds=timegm(&tm);return static_cast<Day>(seconds/86400);
}
std::string format_day(Day day){const auto seconds=static_cast<std::time_t>(day*86400);std::tm tm{};gmtime_r(&seconds,&tm);char value[16];std::strftime(value,sizeof(value),"%Y-%m-%d",&tm);return value;}
std::string trim(std::string value){const auto first=value.find_first_not_of(" \t\r\n");if(first==std::string::npos)return {};return value.substr(first,value.find_last_not_of(" \t\r\n")-first+1);}
}
bool modified_today(const std::filesystem::path& path){if(!std::filesystem::exists(path))return false;const auto file_time=std::filesystem::last_write_time(path);const auto system_time=std::chrono::time_point_cast<std::chrono::system_clock::duration>(file_time-std::filesystem::file_time_type::clock::now()+std::chrono::system_clock::now());const auto stamp=std::chrono::system_clock::to_time_t(system_time);std::tm modified{},today{};localtime_r(&stamp,&modified);const auto now=std::time(nullptr);localtime_r(&now,&today);return modified.tm_year==today.tm_year&&modified.tm_yday==today.tm_yday;}
std::vector<IndustryCountPoint> build_fund_industry_series(const std::filesystem::path& path){
  std::ifstream input(path,std::ios::binary);if(!input)throw std::runtime_error("could not open fund registry CSV: "+path.string());
  const std::string content((std::istreambuf_iterator<char>(input)),{});auto records=tradeswift::parse_delimited(content,';');if(records.empty())throw std::runtime_error("fund registry CSV is empty");
  std::map<std::string,std::size_t> columns;for(std::size_t i=0;i<records.front().size();++i){auto name=trim(records.front()[i]);if(i==0&&name.rfind("\xef\xbb\xbf",0)==0)name.erase(0,3);columns[name]=i;}
  const auto start_col=columns.find("Data_Registro"),end_col=columns.find("Data_Cancelamento");if(start_col==columns.end()||end_col==columns.end())throw std::runtime_error("Required fund registry columns missing: Data_Registro, Data_Cancelamento");
  auto cell=[](const std::vector<std::string>& row,std::size_t col){return col<row.size()?row[col]:std::string{};};
  struct Range{Day start;std::optional<Day>end;};std::vector<Range> ranges;std::optional<Day> first,last_cancel;
  for(std::size_t i=1;i<records.size();++i){const auto start=parse_date(cell(records[i],start_col->second)),end=parse_date(cell(records[i],end_col->second));if(end&&(!last_cancel||*end>*last_cancel))last_cancel=*end;if(!start)continue;if(!first||*start<*first)first=*start;if(end&&*end<=*start)continue;ranges.push_back({*start,end});}
  if(!first||!last_cancel||*last_cancel<*first)return {};
  std::map<Day,long long> events;for(const auto& range:ranges){++events[range.start];if(range.end)--events[*range.end];}
  std::vector<IndustryCountPoint> result;long long active=0;for(Day date=*first;date<=*last_cancel;++date){const auto event=events.find(date);if(event!=events.end())active+=event->second;result.push_back({format_day(date),active});}return result;
}
bool update_fund_industry_series_if_stale(const std::filesystem::path& registry,const std::filesystem::path& output){
  if(modified_today(output))return false;
  const auto points=build_fund_industry_series(registry);
  if(!output.parent_path().empty())std::filesystem::create_directories(output.parent_path());
  std::ofstream file(output,std::ios::binary|std::ios::trunc);
  if(!file)throw std::runtime_error("could not write fund industry time series: "+output.string());
  file<<",0\n";for(const auto& point:points)file<<point.date<<','<<point.active_funds<<'\n';
  return true;
}
}
