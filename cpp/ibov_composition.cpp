#include "ibov_composition.hpp"
#include "csv.hpp"
#include "../third_party/nlohmann/json.hpp"
#include <algorithm>
#include <cmath>
#include <cctype>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <map>
#include <regex>
#include <string>
#include <vector>
namespace tradeswift {
namespace {
using J=nlohmann::ordered_json;using Row=std::map<std::string,std::string>;
std::filesystem::path root(){const char*p=std::getenv("TRADESWIFT_IBOV_DIR");return p&&*p?p:"data_lake/b3/ibov";}
std::vector<Row> read(const std::filesystem::path&p){std::ifstream f(p,std::ios::binary);if(!f)return {};std::string content((std::istreambuf_iterator<char>(f)),{});auto records=parse_csv(content);std::vector<Row> out;if(records.empty())return out;for(std::size_t i=1;i<records.size();++i){Row row;for(std::size_t j=0;j<records[0].size();++j)row[records[0][j]]=j<records[i].size()?records[i][j]:"";out.push_back(std::move(row));}return out;}
std::string get(const Row&r,const std::string&k){auto i=r.find(k);return i==r.end()?"":i->second;}
J numeric(const std::string&s){try{double x=std::stod(s);return std::isfinite(x)?J(x):J(nullptr);}catch(...){return nullptr;}}
std::string upper(std::string s){for(char&c:s)c=static_cast<char>(std::toupper(static_cast<unsigned char>(c)));return s;}
}
EvaluationResponse ibov_composition_response(){try{std::vector<std::filesystem::path> files;auto dir=root()/"composition";if(std::filesystem::exists(dir))for(auto&e:std::filesystem::directory_iterator(dir))if(e.is_regular_file()&&e.path().filename().string().rfind("ibov_decomposition_",0)==0&&e.path().extension()==".csv")files.push_back(e.path());if(files.empty())return {503,"{\"detail\":\"composição do IBOV não encontrada\"}"};std::sort(files.begin(),files.end());auto rows=read(files.back());if(rows.empty())return {503,"{\"detail\":\"composição do IBOV não encontrada\"}"};auto maps=read(root()/"processed"/"ibov_ticker_map.csv");std::map<std::string,Row> by_ticker;for(auto&m:maps)by_ticker[get(m,"ticker")]=m;double total=0;for(auto&r:rows){auto w=numeric(get(r,"weight"));if(!w.is_null())total+=w.get<double>();}std::sort(rows.begin(),rows.end(),[](const Row&a,const Row&b){auto x=numeric(get(a,"weight")),y=numeric(get(b,"weight"));return (x.is_null()?0.0:x.get<double>())>(y.is_null()?0.0:y.get<double>());});std::string filename=files.back().stem().string(),date=filename;std::smatch match;std::regex re("(\\d{4})_(\\d{2})_(\\d{2})");if(std::regex_search(filename,match,re))date=match[1].str()+"-"+match[2].str()+"-"+match[3].str();J out=J::array();for(auto&r:rows){auto ticker=upper(get(r,"ticker"));auto it=by_ticker.find(ticker);const Row empty;const auto&m=it==by_ticker.end()?empty:it->second;J weight=numeric(get(r,"weight"));if(!weight.is_null())weight=total==0?J(nullptr):J(weight.get<double>()/total);bool financial=get(m,"financeira")=="True"||get(m,"financeira")=="true"||get(m,"financeira")=="1";out.push_back({{"ticker",ticker},{"weight",weight},{"position",numeric(get(r,"position"))},{"cd_cvm",get(m,"cd_cvm").empty()?J(nullptr):J(get(m,"cd_cvm"))},{"denom_cia",get(m,"denom_cia").empty()?J(nullptr):J(get(m,"denom_cia"))},{"setor",get(m,"setor").empty()?J(nullptr):J(get(m,"setor"))},{"financeira",financial},{"match_method",get(m,"match_method")}});}return {200,J{{"date",date},{"rows",out}}.dump()};}catch(...){return {500,"{\"detail\":\"internal server error\"}"};}}
}
