#include "binance_options.hpp"
#include "../third_party/nlohmann/json.hpp"
#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <ctime>
#include <map>
#include <mutex>
#include <optional>
#include <sstream>
#include <stdexcept>
#include <string>
#include <sys/wait.h>
#include <vector>
namespace tradeswift {
namespace {
using J=nlohmann::ordered_json;using Clock=std::chrono::steady_clock;
std::mutex cache_lock;J info_cache;Clock::time_point info_time{};
std::string eapi(){const char*p=std::getenv("TRADESWIFT_BINANCE_EAPI");return p&&*p?p:"https://eapi.binance.com";}
std::string spot_api(){const char*p=std::getenv("TRADESWIFT_BINANCE_SPOT");return p&&*p?p:"https://api.binance.com";}
std::string shell_quote(const std::string&s){std::string out="'";for(char c:s){if(c=='\'')out+="'\\''";else out+=c;}return out+'\'';}
J get(const std::string&url,int timeout=12){std::string command="curl --fail --silent --show-error --location --max-time "+std::to_string(timeout)+" --user-agent tradeswift "+shell_quote(url)+" 2>/dev/null";FILE*p=popen(command.c_str(),"r");if(!p)throw std::runtime_error("could not start HTTP client");std::string body;char buffer[8192];while(std::fgets(buffer,sizeof(buffer),p))body+=buffer;int status=pclose(p);if(status==-1||!WIFEXITED(status)||WEXITSTATUS(status)!=0)throw std::runtime_error("HTTP request failed: "+url);return J::parse(body);}
J info(){std::lock_guard<std::mutex>g(cache_lock);auto now=Clock::now();if(!info_cache.is_null()&&now-info_time<std::chrono::seconds(300))return info_cache;info_cache=get(eapi()+"/eapi/v1/exchangeInfo");info_time=now;return info_cache;}
std::string query_param(std::string_view q,const std::string&name,const std::string&fallback){if(!q.empty()&&q.front()=='?')q.remove_prefix(1);while(!q.empty()){auto amp=q.find('&');auto part=q.substr(0,amp);auto eq=part.find('=');if(part.substr(0,eq)==name)return eq==part.npos?"":std::string(part.substr(eq+1));if(amp==q.npos)break;q.remove_prefix(amp+1);}return fallback;}
int parse_int(const std::string&s){std::size_t used=0;int x=std::stoi(s,&used);if(used!=s.size())throw std::invalid_argument("invalid integer");return x;}
std::optional<double> price(const J*q,const char*key){if(!q||!q->is_object()||!q->contains(key))return std::nullopt;try{auto x=std::stod((*q)[key].get<std::string>());return x>0&&std::isfinite(x)?std::optional<double>(x):std::nullopt;}catch(...){return std::nullopt;}}
int slice_end(int size,int count){return count>=0?std::min(size,count):std::max(0,size+count);}
std::string expiry_label(long long expiry){std::time_t t=static_cast<std::time_t>(expiry/1000);std::tm tm{};gmtime_r(&t,&tm);char buffer[16];std::strftime(buffer,sizeof(buffer),"%Y-%m-%d",&tm);return buffer;}
J check(const std::string&name,const std::string&url,bool system){auto start=Clock::now();try{J response=get(url,8);bool ok=!system||(response.value("status",-1)==0);double latency=std::chrono::duration<double,std::milli>(Clock::now()-start).count();return J{{"service",name},{"ok",ok},{"latency_ms",system?J(nullptr):J(std::round(latency*10)/10)},{"detail",system?response.value("msg",std::string{}):"operacional"}};}catch(const std::exception&e){return J{{"service",name},{"ok",false},{"latency_ms",nullptr},{"detail",e.what()}};}
}
}
EvaluationResponse binance_status_response(){J services=J::array();services.push_back(check("Binance · Spot API",spot_api()+"/api/v3/ping",false));services.push_back(check("Binance · Options API (EAPI)",eapi()+"/eapi/v1/ping",false));services.push_back(check("Binance · System Status",spot_api()+"/sapi/v1/system/status",true));bool overall=true;for(auto&s:services)overall=overall&&s["ok"].get<bool>();return {200,J{{"overall",overall},{"services",services},{"time",std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::system_clock::now().time_since_epoch()).count()}}.dump()};}
EvaluationResponse binance_options_chain_response(std::string_view query){try{const std::string underlying=query_param(query,"underlying","BTCUSDT");int n_expiries=parse_int(query_param(query,"n_expiries","14")),n_strikes=parse_int(query_param(query,"n_strikes","16"));J index=get(eapi()+"/eapi/v1/index?underlying="+underlying);double spot=std::stod(index.at("indexPrice").get<std::string>());J exchange=info(),ticker=get(eapi()+"/eapi/v1/ticker");std::map<std::string,J>quotes;if(ticker.is_array())for(auto&q:ticker)quotes[q.value("symbol",std::string{})]=q;
 std::map<long long,std::map<double,std::map<std::string,std::string>>>groups;long long now=std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::system_clock::now().time_since_epoch()).count();if(exchange.contains("optionSymbols")&&exchange["optionSymbols"].is_array())for(auto&symbol:exchange["optionSymbols"]){if(symbol.value("underlying",std::string{})!=underlying)continue;long long exp=symbol.value("expiryDate",0LL);if(exp<now)continue;double strike=std::stod(symbol.at("strikePrice").get<std::string>());groups[exp][strike][symbol.value("side",std::string{})]=symbol.value("symbol",std::string{});}
 J expiries=J::array();int exp_count=slice_end(static_cast<int>(groups.size()),n_expiries),exp_i=0;for(auto&[expiry,strikes_map]:groups){if(exp_i++>=exp_count)break;std::vector<double>strikes;for(auto&x:strikes_map)strikes.push_back(x.first);std::vector<double>below,above;for(double k:strikes)(k<spot?below:above).push_back(k);int start=n_strikes>=0?std::max(0,static_cast<int>(below.size())-n_strikes):std::min(static_cast<int>(below.size()),-n_strikes);std::vector<double>selected(below.begin()+start,below.end());int end=slice_end(static_cast<int>(above.size()),n_strikes);selected.insert(selected.end(),above.begin(),above.begin()+end);J rows=J::array();for(double strike:selected){J row={{"strike",strike},{"atm",false}};auto&symbols=strikes_map[strike];for(const std::string side:{"CALL","PUT"}){const std::string key=side=="CALL"?"call":"put";auto si=symbols.find(side);std::string sym=si==symbols.end()?"":si->second;auto qi=quotes.find(sym);const J*q=qi==quotes.end()?nullptr:&qi->second;auto bid=price(q,"bidPrice"),ask=price(q,"askPrice");row[key]={{"symbol",sym.empty()?J(nullptr):J(sym)},{"bid",bid?J(*bid):J(nullptr)},{"ask",ask?J(*ask):J(nullptr)},{"mid",bid&&ask?J((*bid+*ask)/2):J(nullptr)}};}rows.push_back(std::move(row));}if(!rows.empty()){std::size_t atm=0;for(std::size_t i=1;i<rows.size();++i)if(std::abs(rows[i]["strike"].get<double>()-spot)<std::abs(rows[atm]["strike"].get<double>()-spot))atm=i;rows[atm]["atm"]=true;}expiries.push_back({{"expiry",expiry},{"expiry_label",expiry_label(expiry)},{"rows",rows}});}
 J timestamp=index.contains("time")?index["time"]:J(nullptr);return {200,J{{"underlying",underlying},{"spot",spot},{"time",timestamp},{"expiries",expiries}}.dump()};
 }catch(const std::exception&e){return {502,J{{"detail",std::string("Binance EAPI: ")+e.what()}}.dump()};}}
}
