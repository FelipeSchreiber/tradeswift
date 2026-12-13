#include "moving_average_file_workflow.hpp"
#include "csv.hpp"
#include "technical_indicators.hpp"
#include <algorithm>
#include <charconv>
#include <cmath>
#include <fstream>
#include <iterator>
#include <stdexcept>
namespace tradeswift::indicators {
namespace {
std::string csv_escape(const std::string& value){if(value.find_first_of(",\"\r\n")==std::string::npos)return value;std::string out="\"";for(char c:value){out.push_back(c);if(c=='"')out.push_back('"');}out.push_back('"');return out;}
std::string csv_number(double value){if(std::isnan(value))return {};char b[64];auto r=std::to_chars(b,b+sizeof(b),value,std::chars_format::general);if(r.ec!=std::errc{})throw std::runtime_error("Cannot format moving-average CSV value");std::string s(b,r.ptr);if(s.find_first_of(".eE")==std::string::npos)s+=".0";return s;}
}
std::size_t process_moving_average_csv(const std::filesystem::path& input_path,const std::filesystem::path& output_path,std::size_t fast_short,std::size_t slow_short,std::size_t fast_long,std::size_t slow_long){
  std::ifstream input(input_path,std::ios::binary);if(!input)throw std::runtime_error("Cannot open moving-average input: "+input_path.string());const std::string content((std::istreambuf_iterator<char>(input)),{});const auto parsed=tradeswift::parse_csv(content);if(parsed.empty())throw std::invalid_argument("Moving-average input CSV is empty");auto columns=parsed.front();const auto ci=std::find(columns.begin(),columns.end(),"C");if(ci==columns.end())throw std::invalid_argument("Price CSV must contain C column: "+input_path.string());const auto c=static_cast<std::size_t>(ci-columns.begin());
  std::vector<std::vector<std::string>> rows(parsed.begin()+1,parsed.end());rows.erase(std::remove_if(rows.begin(),rows.end(),[](const auto&r){return r.size()==1&&r[0].empty();}),rows.end());std::vector<double> close;close.reserve(rows.size());for(const auto&r:rows){if(r.size()<=c)throw std::invalid_argument("Malformed moving-average CSV row");close.push_back(std::stod(r[c]));}
  const auto short_pair=tradeswift::technical_indicators::moving_average(close,fast_short,slow_short),long_pair=tradeswift::technical_indicators::moving_average(close,fast_long,slow_long);const auto signals=tradeswift::technical_indicators::moving_average_signals(rows.size());
  const std::vector<std::string> added={"fast_MA_"+std::to_string(fast_short),"slow_MA_"+std::to_string(slow_short),"fast_ma_signal","fast_MA_"+std::to_string(fast_long),"slow_MA_"+std::to_string(slow_long),"slow_ma_signal","signal"};columns.insert(columns.end(),added.begin(),added.end());
  if(output_path.has_parent_path()) std::filesystem::create_directories(output_path.parent_path());
  std::ofstream output(output_path,std::ios::binary);
  if(!output) throw std::runtime_error("Cannot open moving-average output: "+output_path.string());
  for(std::size_t j=0;j<columns.size();++j) output<<(j?",":"")<<csv_escape(columns[j]);
  output<<'\n';
  for(std::size_t i=0;i<rows.size();++i){for(std::size_t j=0;j<rows[i].size();++j)output<<(j?",":"")<<csv_escape(rows[i][j]);output<<','<<csv_number(short_pair.fast[i])<<','<<csv_number(short_pair.slow[i])<<','<<csv_number(short_pair.difference[i])<<','<<csv_number(long_pair.fast[i])<<','<<csv_number(long_pair.slow[i])<<','<<csv_number(long_pair.difference[i])<<',';if(i)output<<signals[i-1]<<".0";output<<'\n';}
  if(!output) throw std::runtime_error("Failed writing moving-average output: "+output_path.string());
  return rows.size();
}
}
