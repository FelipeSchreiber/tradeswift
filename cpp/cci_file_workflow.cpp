#include "cci_file_workflow.hpp"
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
std::string csv_number(double value){if(std::isnan(value))return {};if(std::isinf(value))return value>0?"inf":"-inf";char b[64];auto r=std::to_chars(b,b+sizeof(b),value,std::chars_format::general);if(r.ec!=std::errc{})throw std::runtime_error("Cannot format CCI CSV value");std::string s(b,r.ptr);if(s.find_first_of(".eE")==std::string::npos)s+=".0";return s;}
}
std::size_t process_cci_csv(const std::filesystem::path& input_path,const std::filesystem::path& output_path,std::size_t window,double threshold){
  std::ifstream input(input_path,std::ios::binary);if(!input)throw std::runtime_error("Cannot open CCI input: "+input_path.string());
  const std::string content((std::istreambuf_iterator<char>(input)),{});const auto parsed=tradeswift::parse_csv(content);if(parsed.empty())throw std::invalid_argument("CCI input CSV is empty");auto columns=parsed.front();
  const auto hi=std::find(columns.begin(),columns.end(),"H"),li=std::find(columns.begin(),columns.end(),"L"),ci=std::find(columns.begin(),columns.end(),"C");
  if(hi==columns.end()||li==columns.end()||ci==columns.end())throw std::invalid_argument("Price CSV must contain H, L, C columns: "+input_path.string());
  const auto h=static_cast<std::size_t>(hi-columns.begin()),l=static_cast<std::size_t>(li-columns.begin()),c=static_cast<std::size_t>(ci-columns.begin());
  std::vector<std::vector<std::string>> rows(parsed.begin()+1,parsed.end());rows.erase(std::remove_if(rows.begin(),rows.end(),[](const auto&r){return r.size()==1&&r[0].empty();}),rows.end());
  std::vector<double> high,low,close;high.reserve(rows.size());low.reserve(rows.size());close.reserve(rows.size());for(const auto&r:rows){if(r.size()<=std::max({h,l,c}))throw std::invalid_argument("Malformed CCI CSV row");high.push_back(std::stod(r[h]));low.push_back(std::stod(r[l]));close.push_back(std::stod(r[c]));}
  const auto result=tradeswift::technical_indicators::cci(high,low,close,window);const auto signals=tradeswift::technical_indicators::cci_signals(result.cci,threshold);columns.insert(columns.end(),{"Tp","CCI_signal","signal"});
  if(output_path.has_parent_path()) std::filesystem::create_directories(output_path.parent_path());
  std::ofstream output(output_path,std::ios::binary);
  if(!output) throw std::runtime_error("Cannot open CCI output: "+output_path.string());
  for(std::size_t j=0;j<columns.size();++j) output<<(j?",":"")<<csv_escape(columns[j]);
  output<<'\n';
  for(std::size_t i=0;i<rows.size();++i){for(std::size_t j=0;j<rows[i].size();++j)output<<(j?",":"")<<csv_escape(rows[i][j]);output<<','<<csv_number(result.typical_price[i])<<','<<csv_number(result.cci[i])<<',';if(i)output<<signals[i-1]<<".0";output<<'\n';}
  if(!output) throw std::runtime_error("Failed writing CCI output: "+output_path.string());
  return rows.size();
}
}
