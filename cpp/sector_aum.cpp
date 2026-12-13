#include "sector_aum.hpp"
#include "csv.hpp"
#include "../third_party/nlohmann/json.hpp"
#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <map>
#include <string>
#include <vector>
namespace tradeswift {
namespace {
using J=nlohmann::ordered_json;
using Row=std::map<std::string,std::string>;
std::filesystem::path directory(){const char* p=std::getenv("TRADESWIFT_FUNDS_DIR");return p&&*p?p:"data_lake/funds";}
std::vector<Row> read(const std::string& name){std::ifstream f(directory()/name,std::ios::binary);if(!f)return {};std::string content((std::istreambuf_iterator<char>(f)),{});auto records=parse_csv(content);std::vector<Row> rows;if(records.empty())return rows;for(std::size_t i=1;i<records.size();++i){Row row;for(std::size_t j=0;j<records[0].size();++j)row[records[0][j]]=j<records[i].size()?records[i][j]:"";rows.push_back(std::move(row));}return rows;}
std::string get(const Row&r,const std::string&k){auto it=r.find(k);return it==r.end()?"":it->second;}
J number(const std::string&s,double divisor,int decimals){try{double x=std::stod(s)/divisor;if(!std::isfinite(x))return nullptr;double factor=std::pow(10.0,decimals);return std::round(x*factor)/factor;}catch(...){return nullptr;}}
}
EvaluationResponse sector_aum_response(){try{auto rows=read("aum_by_category.csv");auto unknown=read("aum_unknown_pct.csv");if(rows.empty())return {200,J{{"title","AUM da Indústria de Fundos por Categoria"},{"series",J::object()}}.dump()};std::map<std::string,std::vector<Row>> groups;for(auto&r:rows)groups[get(r,"CATEGORIA")].push_back(r);J series=J::object();for(auto&[category,items]:groups){std::sort(items.begin(),items.end(),[](auto&a,auto&b){return get(a,"year_month")<get(b,"year_month");});J dates=J::array(),values=J::array();for(auto&r:items){dates.push_back(get(r,"year_month"));values.push_back(number(get(r,"aum_total"),1e9,3));}series[category]={{"dates",dates},{"values",values}};}J total=J::object();if(!unknown.empty()){std::sort(unknown.begin(),unknown.end(),[](auto&a,auto&b){return get(a,"year_month")<get(b,"year_month");});J dates=J::array(),values=J::array(),pct=J::array(),amount=J::array();for(auto&r:unknown){dates.push_back(get(r,"year_month"));values.push_back(number(get(r,"aum_total"),1e9,3));pct.push_back(number(get(r,"pct_desconhecido"),1,6));amount.push_back(number(get(r,"aum_desconhecido"),1e9,3));}total={{"dates",dates},{"values",values},{"unknown_pct",pct},{"unknown_aum_bi",amount}};}return {200,J{{"title","AUM da Indústria de Fundos por Categoria (R$ bi)"},{"series",series},{"total",total}}.dump()};}catch(...){return {500,"{\"detail\":\"internal server error\"}"};}}
}
