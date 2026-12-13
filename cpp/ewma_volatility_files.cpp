#include "ewma_volatility_files.hpp"
#include "csv.hpp"
#include "ewma_volatility.hpp"
#include <algorithm>
#include <cctype>
#include <cmath>
#include <fstream>
#include <iomanip>
#include <iterator>
#include <limits>
#include <stdexcept>
#include <string>

namespace tradeswift::indicators {
namespace {
std::string quote(const std::string& value){if(value.find_first_of(",\"\r\n")==std::string::npos)return value;std::string out="\"";for(char c:value){if(c=='"')out+='"';out+=c;}return out+'"';}
std::optional<double> parse_close(const std::string& raw){std::string value=raw;value.erase(value.begin(),std::find_if(value.begin(),value.end(),[](unsigned char c){return !std::isspace(c);}));value.erase(std::find_if(value.rbegin(),value.rend(),[](unsigned char c){return !std::isspace(c);}).base(),value.end());std::string lower=value;std::transform(lower.begin(),lower.end(),lower.begin(),[](unsigned char c){return static_cast<char>(std::tolower(c));});if(lower.empty()||lower=="nan"||lower=="na")return {};try{std::size_t used=0;double result=std::stod(value,&used);if(used!=value.size())throw std::invalid_argument("invalid");return result;}catch(const std::exception&){throw std::invalid_argument("Invalid close value: "+raw);}}
std::string normalize_date(std::string date){date.erase(date.begin(),std::find_if(date.begin(),date.end(),[](unsigned char c){return !std::isspace(c);}));date.erase(std::find_if(date.rbegin(),date.rend(),[](unsigned char c){return !std::isspace(c);}).base(),date.end());if(date.size()>=10&&date[4]=='-'&&date[7]=='-')return date.substr(0,10);throw std::invalid_argument("Invalid price date: "+date);}
}

std::vector<VolatilityPoint> ewma_volatility_csv(const std::filesystem::path& input_path,const std::filesystem::path& output_path,int span){
  std::ifstream input(input_path,std::ios::binary);if(!input)throw std::runtime_error("cannot read price CSV: "+input_path.string());
  const std::string content((std::istreambuf_iterator<char>(input)),{});const auto rows=tradeswift::parse_csv(content);
  if(rows.empty())throw std::invalid_argument("Price CSV must contain date and C columns");
  const auto date_it=std::find(rows.front().begin(),rows.front().end(),"date"),close_it=std::find(rows.front().begin(),rows.front().end(),"C");
  if(date_it==rows.front().end()||close_it==rows.front().end())throw std::invalid_argument("Price CSV must contain date and C columns");
  const auto date_col=static_cast<std::size_t>(date_it-rows.front().begin()),close_col=static_cast<std::size_t>(close_it-rows.front().begin());
  std::vector<std::string> dates;std::vector<std::optional<double>> closes;std::vector<double> values;
  for(std::size_t i=1;i<rows.size();++i){if(rows[i].size()<=std::max(date_col,close_col))throw std::invalid_argument("malformed price CSV row");dates.push_back(normalize_date(rows[i][date_col]));auto close=parse_close(rows[i][close_col]);closes.push_back(close);values.push_back(close.value_or(std::numeric_limits<double>::quiet_NaN()));}
  const auto volatility=ewma_volatility(values,span);std::vector<VolatilityPoint> result;result.reserve(dates.size());
  for(std::size_t i=0;i<dates.size();++i)result.push_back({dates[i],closes[i],std::isfinite(volatility[i])?std::optional<double>(volatility[i]):std::nullopt});
  if(!output_path.parent_path().empty())std::filesystem::create_directories(output_path.parent_path());
  std::ofstream output(output_path,std::ios::binary);if(!output)throw std::runtime_error("cannot write volatility CSV: "+output_path.string());
  output<<"date,C,Volatility\n"<<std::setprecision(17);for(const auto& row:result){output<<quote(row.date)<<',';if(row.close)output<<*row.close;output<<',';if(row.volatility)output<<*row.volatility;output<<'\n';}return result;
}

std::vector<VolatilityPoint> ewma_volatility_asset(const std::filesystem::path& price_dir,const std::filesystem::path& signal_dir,const std::string& asset,int span){
  if(asset.empty()||!std::all_of(asset.begin(),asset.end(),[](unsigned char c){return std::isalnum(c)||c=='_'||c=='-';}))throw std::invalid_argument("Invalid asset name: "+asset);
  return ewma_volatility_csv(price_dir/("price_data_"+asset+".csv"),signal_dir/(asset+"_ewma_vol.csv"),span);
}
}
