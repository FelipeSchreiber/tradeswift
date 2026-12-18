#include "quant_hedge_fund_index_files.hpp"
#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdlib>
#include <deque>
#include <fstream>
#include <iomanip>
#include <map>
#include <optional>
#include <stdexcept>
#include <string>
#include <tuple>
#include <unordered_map>
#include <utility>
#include <vector>

namespace tradeswift::funds {
namespace {
using Row = std::vector<std::string>;
bool read_record(std::istream& input, Row& fields) {
  fields.clear(); std::string field; bool quoted = false, consumed = false; char ch;
  while (input.get(ch)) {
    consumed = true;
    if (quoted) {
      if (ch == '"') { if (input.peek() == '"') { input.get(ch); field += '"'; } else quoted = false; }
      else field += ch;
      continue;
    }
    if (ch == '"' && field.empty()) { quoted = true; continue; }
    if (ch == ',') { fields.push_back(std::move(field)); field.clear(); continue; }
    if (ch == '\n') { fields.push_back(std::move(field)); return true; }
    if (ch == '\r') continue;
    field += ch;
  }
  if (!consumed) return false;
  fields.push_back(std::move(field)); return true;
}
std::string trim(std::string value) {
  auto not_space=[](unsigned char c){return !std::isspace(c);};
  value.erase(value.begin(),std::find_if(value.begin(),value.end(),not_space));
  value.erase(std::find_if(value.rbegin(),value.rend(),not_space).base(),value.end());
  return value;
}
std::string lower(std::string value) {
  std::transform(value.begin(),value.end(),value.begin(),[](unsigned char c){return std::tolower(c);}); return value;
}
bool missing(const std::string& raw) { const auto v=lower(trim(raw));return v.empty()||v=="nan"||v=="na"||v=="null"; }
std::map<std::string,std::size_t> headers(const Row& row) {
  std::map<std::string,std::size_t> out;
  for(std::size_t i=0;i<row.size();++i){auto n=row[i];if(i==0&&n.size()>=3&&static_cast<unsigned char>(n[0])==0xef&&static_cast<unsigned char>(n[1])==0xbb&&static_cast<unsigned char>(n[2])==0xbf)n.erase(0,3);out[n]=i;}
  return out;
}
std::size_t col(const std::map<std::string,std::size_t>& h,const std::string& name){auto i=h.find(name);if(i==h.end())throw std::invalid_argument("required registry column is missing: "+name);return i->second;}
std::string date_only(const std::string& raw){auto s=trim(raw);if(s.size()>=10&&s[4]=='-'&&s[7]=='-')return s.substr(0,10);throw std::invalid_argument("Invalid fund date: "+raw);}
std::optional<double> number(const std::string& raw){if(missing(raw))return {};auto s=trim(raw);char* end=nullptr;double d=std::strtod(s.c_str(),&end);if(end==s.c_str()||*end!='\0'||!std::isfinite(d))return {};return d;}
std::string csv_quote(const std::string& v){if(v.find_first_of(",\"\r\n")==std::string::npos)return v;std::string o="\"";for(char c:v){if(c=='"')o+='"';o+=c;}return o+'"';}
void ensure_parent(const std::filesystem::path& p){if(!p.parent_path().empty())std::filesystem::create_directories(p.parent_path());}
using Key = std::tuple<std::string,std::string,bool,double>;
Key nav_key(const NavObservation& row){return {row.fund,row.date,row.quota.has_value(),row.quota.value_or(0)};}
}

std::unordered_map<std::string,RegistryFund> eligible_quant_funds(
    const std::filesystem::path& registry_csv, bool di_only) {
  std::ifstream registry(registry_csv,std::ios::binary);if(!registry)throw std::runtime_error("cannot read funds CSV: "+registry_csv.string());
  Row row;if(!read_record(registry,row))throw std::invalid_argument("Funds CSV is empty");const auto h=headers(row);
  const auto cnpj=col(h,"cnpj_fundo_42000"),quant=col(h,"flag_fundo_quant_42000"),benchmark=di_only?col(h,"fk_benchmark_43100_42000"):cnpj,master=col(h,"fk_master_referencia_42000_42000"),flagship=col(h,"flagship_42000"),group=col(h,"fk_economic_group_43002_42000"),liquidation=col(h,"liquidacao_fundo_42000");
  std::unordered_map<std::string,RegistryFund> eligible;
  while(read_record(registry,row)){
    if(row.size()<=std::max({cnpj,quant,benchmark,master,flagship,group,liquidation}))throw std::invalid_argument("malformed funds CSV row");
    const auto id=trim(row[cnpj]),q=lower(trim(row[quant])),m=trim(row[master]),f=lower(trim(row[flagship])),g=trim(row[group]);
    const auto benchmark_value=di_only?number(row[benchmark]):std::optional<double>{2.0};
    if(missing(id)||!(q=="true"||q=="1")||!benchmark_value||*benchmark_value!=2.0||!missing(m)||((f=="false"||f=="0")&&!missing(g)))continue;
    const bool has_end=!missing(row[liquidation]);
    eligible[id]={has_end,has_end?date_only(row[liquidation]):std::string{}};
  }

  return eligible;
}

QuantHedgeFundIndexResult run_quant_hedge_fund_index_csv(
    const std::filesystem::path& registry_csv,const std::filesystem::path& combined_csv,
    const std::filesystem::path& fund_returns_csv,const std::filesystem::path& index_csv){
  const auto eligible=eligible_quant_funds(registry_csv,true);
  Row row;
  std::ifstream combined(combined_csv,std::ios::binary);if(!combined)throw std::runtime_error("cannot read CVM combined CSV: "+combined_csv.string());
  if(!read_record(combined,row))throw std::invalid_argument("CVM combined CSV is empty");
  const auto ch=headers(row);
  const auto c_fund=col(ch,"CNPJ_FUNDO"),c_date=col(ch,"DT_COMPTC"),c_quota=col(ch,"VL_QUOTA");
  std::unordered_map<std::string,double> previous;
  std::vector<NavObservation> observations;
  std::vector<double> nav_return_values;
  while(read_record(combined,row)){
    if(row.size()<=std::max({c_fund,c_date,c_quota}))throw std::invalid_argument("malformed CVM combined CSV row");
    const auto id=trim(row[c_fund]),raw_date=trim(row[c_date]);auto it=eligible.find(id);
    if(it==eligible.end()||missing(raw_date))continue;
    if(it->second.has_liquidation&&date_only(raw_date)>it->second.liquidation)continue;
    auto quota=number(row[c_quota]);double r=0;auto p=previous.find(id);
    if(quota&&p!=previous.end()&&p->second!=0)r=*quota/p->second-1;
    observations.push_back({id,raw_date,quota});nav_return_values.push_back(r);
    if(quota)previous[id]=*quota;
  }
  const auto calculated=calculate_ewma_volatility(observations,.94);
  std::map<Key,std::deque<double>> nav_returns;
  for(std::size_t i=0;i<observations.size();++i)nav_returns[nav_key(observations[i])].push_back(nav_return_values[i]);
  ensure_parent(fund_returns_csv);std::ofstream fund_out(fund_returns_csv,std::ios::binary);if(!fund_out)throw std::runtime_error("cannot write fund returns CSV");
  fund_out<<"CNPJ_FUNDO,DT_COMPTC,VL_QUOTA,NAV_Returns,EWMA_Volatility\n"<<std::setprecision(17);
  for(const auto& r:calculated){auto found=nav_returns.find({r.fund,r.date,r.quota.has_value(),r.quota.value_or(0)});double nr=0;if(found!=nav_returns.end()&&!found->second.empty()){nr=found->second.front();found->second.pop_front();}
    fund_out<<csv_quote(r.fund)<<','<<csv_quote(r.date)<<',';if(r.quota)fund_out<<*r.quota;fund_out<<','<<nr<<',';if(r.ewma_volatility)fund_out<<*r.ewma_volatility;fund_out<<'\n';}
  const auto equity=generate_equity_curve(create_risk_parity_index(calculated),100);
  ensure_parent(index_csv);std::ofstream index_out(index_csv,std::ios::binary);if(!index_out)throw std::runtime_error("cannot write hedge-fund index CSV");
  index_out<<"date,Returns,EquityCurve\n"<<std::setprecision(17);for(const auto& p:equity)index_out<<csv_quote(p.date)<<','<<p.returns<<','<<p.equity_curve<<'\n';
  return {calculated.size(),equity.size()};
}
}
