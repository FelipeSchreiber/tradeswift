#include "adx_file_workflow.hpp"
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
std::string escape_csv(const std::string&s){if(s.find_first_of(",\"\r\n")==std::string::npos)return s;std::string o="\"";for(char c:s){o.push_back(c);if(c=='"')o.push_back('"');}o.push_back('"');return o;}
std::string number_csv(double v){if(std::isnan(v))return {};if(std::isinf(v))return v>0?"inf":"-inf";char b[64];auto r=std::to_chars(b,b+sizeof(b),v,std::chars_format::general);if(r.ec!=std::errc{})throw std::runtime_error("Cannot format ADX CSV value");std::string s(b,r.ptr);if(s.find_first_of(".eE")==std::string::npos)s+=".0";return s;}
}
std::size_t process_adx_csv(const std::filesystem::path& ip,const std::filesystem::path& op,std::size_t window,double threshold){
 std::ifstream in(ip,std::ios::binary);if(!in)throw std::runtime_error("Cannot open ADX input: "+ip.string());const std::string content((std::istreambuf_iterator<char>(in)),{});const auto parsed=tradeswift::parse_csv(content);if(parsed.empty())throw std::invalid_argument("ADX input CSV is empty");auto cols=parsed.front();
 const auto hi=std::find(cols.begin(),cols.end(),"H"),li=std::find(cols.begin(),cols.end(),"L"),ci=std::find(cols.begin(),cols.end(),"C");if(hi==cols.end()||li==cols.end()||ci==cols.end())throw std::invalid_argument("Price CSV must contain H, L, C columns: "+ip.string());const auto h=static_cast<std::size_t>(hi-cols.begin()),l=static_cast<std::size_t>(li-cols.begin()),c=static_cast<std::size_t>(ci-cols.begin());
 std::vector<std::vector<std::string>> rows(parsed.begin()+1,parsed.end());rows.erase(std::remove_if(rows.begin(),rows.end(),[](const auto&r){return r.size()==1&&r[0].empty();}),rows.end());std::vector<double> high,low,close;for(const auto&r:rows){if(r.size()<=std::max({h,l,c}))throw std::invalid_argument("Malformed ADX CSV row");high.push_back(std::stod(r[h]));low.push_back(std::stod(r[l]));close.push_back(std::stod(r[c]));}
 const auto result=tradeswift::technical_indicators::adx(high,low,close,window);const auto signals=tradeswift::technical_indicators::adx_signals(result.plus_di,result.minus_di,result.signal,threshold);cols.insert(cols.end(),{"plus_di","minus_di","adx","ADX_signal","signal"});if(op.has_parent_path())std::filesystem::create_directories(op.parent_path());std::ofstream out(op,std::ios::binary);if(!out)throw std::runtime_error("Cannot open ADX output: "+op.string());
 for(std::size_t j=0;j<cols.size();++j) out<<(j?",":"")<<escape_csv(cols[j]);
 out<<'\n';
 for(std::size_t i=0;i<rows.size();++i){
  for(std::size_t j=0;j<rows[i].size();++j) out<<(j?",":"")<<escape_csv(rows[i][j]);
  out<<','<<number_csv(result.plus_di[i])<<','<<number_csv(result.minus_di[i])<<','<<number_csv(result.adx[i])<<','<<number_csv(result.signal[i])<<',';
  if(i) out<<signals[i-1]<<".0";
  out<<'\n';
 }
 if(!out) throw std::runtime_error("Failed writing ADX output: "+op.string());
 return rows.size();
}
}
