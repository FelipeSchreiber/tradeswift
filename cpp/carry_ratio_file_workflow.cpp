#include "carry_ratio_file_workflow.hpp"
#include "csv.hpp"
#include "technical_indicators.hpp"
#include <algorithm>
#include <charconv>
#include <cmath>
#include <fstream>
#include <iterator>
#include <stdexcept>
#include <unordered_map>
namespace tradeswift::indicators {
namespace {std::vector<std::vector<std::string>> read_csv(const std::filesystem::path&p){std::ifstream in(p,std::ios::binary);if(!in)throw std::runtime_error("Cannot open carry-ratio input: "+p.string());const std::string content((std::istreambuf_iterator<char>(in)),{});return tradeswift::parse_csv(content);}std::string esc(const std::string&s){if(s.find_first_of(",\"\r\n")==std::string::npos)return s;std::string o="\"";for(char c:s){o.push_back(c);if(c=='"')o.push_back('"');}o.push_back('"');return o;}std::string num(double v){if(std::isnan(v))return {};char b[64];auto r=std::to_chars(b,b+sizeof(b),v,std::chars_format::general);if(r.ec!=std::errc{})throw std::runtime_error("Cannot format carry-ratio value");std::string s(b,r.ptr);if(s.find_first_of(".eE")==std::string::npos)s+=".0";return s;}}
std::size_t process_carry_ratio_csv(const std::filesystem::path&cdi_path,const std::filesystem::path&vol_path,const std::filesystem::path&output_path){const auto cdi=read_csv(cdi_path),vol=read_csv(vol_path);if(cdi.empty()||vol.empty())throw std::invalid_argument("Carry-ratio CSV input is empty");auto index=[](const std::vector<std::string>&h,const std::string&name){const auto it=std::find(h.begin(),h.end(),name);if(it==h.end())throw std::invalid_argument("Missing required carry-ratio column: "+name);return static_cast<std::size_t>(it-h.begin());};const auto date_left=index(cdi[0],"data"),value_col=index(cdi[0],"valor"),date_right=index(vol[0],"date"),vol_col=index(vol[0],"Volatility");std::unordered_map<std::string,std::vector<const std::vector<std::string>*>> matches;for(std::size_t i=1;i<vol.size();++i)if(vol[i].size()>std::max(date_right,vol_col))matches[vol[i][date_right]].push_back(&vol[i]);if(output_path.has_parent_path())std::filesystem::create_directories(output_path.parent_path());std::ofstream out(output_path,std::ios::binary);if(!out)throw std::runtime_error("Cannot open carry-ratio output: "+output_path.string());out<<"date,Indicator,signal\n";std::size_t count=0;for(std::size_t i=1;i<cdi.size();++i){if(cdi[i].size()<=std::max(date_left,value_col))throw std::invalid_argument("Malformed CDI CSV row");for(const auto*right:matches[cdi[i][date_left]]){const auto result=tradeswift::technical_indicators::carry_signal({std::stod(cdi[i][value_col])},{std::stod((*right)[vol_col])});out<<esc((*right)[date_right])<<','<<num(result.indicator[0])<<','<<num(result.signal[0])<<'\n';++count;}}if(!out)throw std::runtime_error("Failed writing carry-ratio CSV");return count;}
}
