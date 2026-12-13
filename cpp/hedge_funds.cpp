#include "hedge_funds.hpp"
#include "csv.hpp"
#include "../third_party/nlohmann/json.hpp"

#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <map>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

namespace tradeswift {
namespace {
using J = nlohmann::json;

bool valid_date(const std::string& date) {
  if (date.size() != 10 || date[4] != '-' || date[7] != '-') return false;
  for (std::size_t i = 0; i < date.size(); ++i)
    if (i != 4 && i != 7 && (date[i] < '0' || date[i] > '9')) return false;
  int year = std::stoi(date.substr(0, 4));
  int month = std::stoi(date.substr(5, 2));
  int day = std::stoi(date.substr(8, 2));
  if (year < 1 || month < 1 || month > 12) return false;
  const int days[] = {31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};
  int limit = days[month - 1];
  if (month == 2 && year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) ++limit;
  return day >= 1 && day <= limit;
}

struct CsvData { std::vector<std::string> header; std::vector<std::vector<std::string>> rows; };

std::filesystem::path funds_directory() {
  const char* configured=std::getenv("TRADESWIFT_HEDGE_FUNDS_DIRECTORY");
  return configured?configured:"data/processors/funds";
}

CsvData read_funds_csv(const std::filesystem::path& path) {
  if(!std::filesystem::exists(path))return {};
  std::ifstream file(path,std::ios::binary);if(!file)throw std::runtime_error("cannot open hedge-fund CSV: "+path.string());
  const std::string content((std::istreambuf_iterator<char>(file)),{});if(file.bad())throw std::runtime_error("cannot read hedge-fund CSV: "+path.string());
  auto records=parse_csv(content);if(records.empty())return {};
  CsvData result;result.header=std::move(records.front());
  for(std::size_t i=1;i<records.size();++i)if(!(records[i].size()==1&&records[i][0].empty()))result.rows.push_back(std::move(records[i]));
  return result;
}

std::size_t column(const CsvData& data,const std::string& name) {
  auto found=std::find(data.header.begin(),data.header.end(),name);
  if(found==data.header.end())throw std::invalid_argument("missing hedge-fund CSV column: "+name);
  return static_cast<std::size_t>(found-data.header.begin());
}

std::string cell(const CsvData& data,const std::vector<std::string>& row,std::size_t col) {
  (void)data;
  if(col>=row.size())throw std::invalid_argument("malformed hedge-fund CSV row");
  return row[col];
}

double number(const std::string& text) {
  std::size_t consumed=0;double value=std::stod(text,&consumed);
  while(consumed<text.size()&&std::isspace(static_cast<unsigned char>(text[consumed])))++consumed;
  if(consumed!=text.size()||!std::isfinite(value))throw std::invalid_argument("invalid hedge-fund CSV number");
  return value;
}

struct DatedValue { std::string date; double value; };

void add_series(nlohmann::json& series,const std::string& name,std::vector<DatedValue> points) {
  std::stable_sort(points.begin(),points.end(),[](const auto&a,const auto&b){return a.date<b.date;});
  nlohmann::json dates=nlohmann::json::array(),values=nlohmann::json::array();
  for(const auto&p:points){dates.push_back(p.date);values.push_back(p.value);}
  series[name]={{"dates",dates},{"values",values}};
}
}

EvaluationResponse hedge_fund_aum_response() {
  try {
    const char* configured = std::getenv("TRADESWIFT_HEDGE_FUNDS_DIRECTORY");
    const std::filesystem::path directory =
        configured ? configured : "data/processors/funds";
    const auto path = directory / "index_master_aum_weighted_pct.csv";
    const J empty = {{"title", "Quant Sector AUM"}, {"series", J::object()}};
    if (!std::filesystem::exists(path)) {
      std::cerr << "hedge fund AUM data not found: " << path << '\n';
      return {200, empty.dump()};
    }
    std::ifstream file(path, std::ios::binary);
    if (!file) throw std::runtime_error("cannot open AUM CSV: " + path.string());
    const std::string content((std::istreambuf_iterator<char>(file)), {});
    if (file.bad()) throw std::runtime_error("cannot read AUM CSV: " + path.string());
    auto rows = parse_csv(content);
    rows.erase(std::remove_if(rows.begin(), rows.end(), [](const auto& row) {
      return row.size() == 1 && row.front().empty();
    }), rows.end());
    if (rows.empty()) throw std::invalid_argument("empty AUM CSV");
    const auto& header = rows.front();
    const auto date = std::find(header.begin(), header.end(), "DT_COMPTC");
    const auto value = std::find(header.begin(), header.end(), "VL_PATRIM_LIQ");
    if (rows.size() == 1 || date == header.end() || value == header.end())
      return {200, empty.dump()};
    const auto date_column = static_cast<std::size_t>(date - header.begin());
    const auto value_column = static_cast<std::size_t>(value - header.begin());
    std::vector<std::pair<std::string, double>> points;
    for (std::size_t i = 1; i < rows.size(); ++i) {
      if (rows[i].size() <= std::max(date_column, value_column) ||
          !valid_date(rows[i][date_column]))
        throw std::invalid_argument("invalid AUM date or row");
      const auto& text = rows[i][value_column];
      std::size_t consumed = 0;
      double amount = std::stod(text, &consumed);
      while (consumed < text.size() &&
             std::isspace(static_cast<unsigned char>(text[consumed]))) ++consumed;
      if (consumed != text.size() || !std::isfinite(amount))
        throw std::invalid_argument("invalid AUM value");
      points.emplace_back(rows[i][date_column], amount / 1e9);
    }
    std::stable_sort(points.begin(), points.end(),
                     [](const auto& a, const auto& b) { return a.first < b.first; });
    J dates = J::array(), values = J::array();
    for (const auto& point : points) {
      dates.push_back(point.first);
      values.push_back(point.second);
    }
    return {200, J({{"title", "Quant Sector AUM Over Time"},
                    {"series", {{"AUM", {{"dates", dates}, {"values", values}}}}}}).dump()};
  } catch (const std::exception& error) {
    std::cerr << "hedge fund AUM endpoint failed: " << error.what() << '\n';
    return {500, "Internal Server Error"};
  }
}

EvaluationResponse hedge_fund_table_response() {
  try {
    const auto data=read_funds_csv(funds_directory()/"cdi_quant_feeder_funds.csv");
    if(data.rows.empty())return {200,J({{"title","Fund Table"},{"data",J::array()}}).dump()};
    const auto id=column(data,"CNPJ_FUNDO"),date=column(data,"DT_COMPTC"),aum=column(data,"VL_PATRIM_LIQ");
    std::size_t name=data.header.size();auto name_it=std::find(data.header.begin(),data.header.end(),"nome_fundo_42000");if(name_it!=data.header.end())name=static_cast<std::size_t>(name_it-data.header.begin());
    struct Latest {std::string cnpj,date,name;double aum;std::size_t order;bool complete;};
    std::map<std::string,Latest> latest;std::size_t order=0;
    for(const auto&row:data.rows){const auto fund=cell(data,row,id),dt=cell(data,row,date);if(!valid_date(dt))throw std::invalid_argument("invalid fund date");const double value=number(cell(data,row,aum));const bool complete=row.size()>=data.header.size()&&std::all_of(row.begin(),row.end(),[](const auto&v){return !v.empty()&&v!="NaN"&&v!="nan";});auto it=latest.find(fund);if(it==latest.end()||dt>it->second.date)latest[fund]={fund,dt,name<row.size()?row[name]:"",value,order,complete};++order;}
    std::vector<Latest> active;double total=0;for(const auto&[_,entry]:latest)if(entry.aum>0&&entry.complete){active.push_back(entry);total+=entry.aum;}
    std::stable_sort(active.begin(),active.end(),[](const auto&a,const auto&b){return a.aum>b.aum;});
    J rows=J::array();for(const auto&entry:active)rows.push_back({{"cnpj",entry.cnpj},{"name",entry.name},{"aum_mm",std::nearbyint(entry.aum/1e4)/100},{"pct_total",std::nearbyint(entry.aum/total*10000)/100}});
    return {200,J({{"title","Active Quant Funds"},{"data",rows}}).dump()};
  } catch(const std::exception&e){std::cerr<<"hedge fund table endpoint failed: "<<e.what()<<'\n';return {500,"Internal Server Error"};}
}

EvaluationResponse hedge_fund_performance_response(const std::string& route) {
  try {
    std::string file,title;
    if(route=="top-quant-funds"){file="top_funds_quant.csv";title="Top Quant Funds";}
    else if(route=="selected-quant-funds"){file="selected_funds_quant.csv";title="Selected Quant Funds";}
    else if(route=="all-quant-funds"){file="all_funds_quant.csv";title="All Quant Funds";}
    else if(route=="industry-funds"){file="top_funds_industry.csv";title="Industry Funds";}
    else throw std::invalid_argument("unknown hedge-fund performance route");
    const auto directory=funds_directory();const auto funds=read_funds_csv(directory/file);
    if(funds.rows.empty())return {200,J({{"title",title},{"series",J::object()}}).dump()};
    const auto fname=column(funds,"fund_name"),fdate=column(funds,"DT_COMPTC"),fvalue=column(funds,"same_base_VL_QUOTA");
    const auto cdi=read_funds_csv(directory/"cdi_data.csv");
    const auto cdate=column(cdi,"data_90200"),cvalue=column(cdi,"indice_di_90200");
    std::map<std::string,std::vector<DatedValue>> groups;
    for(const auto&row:funds.rows){const auto dt=cell(funds,row,fdate);if(!valid_date(dt))throw std::invalid_argument("invalid fund date");groups[cell(funds,row,fname)].push_back({dt,number(cell(funds,row,fvalue))});}
    std::vector<DatedValue> cdi_values;for(const auto&row:cdi.rows){const auto dt=cell(cdi,row,cdate);if(!valid_date(dt))throw std::invalid_argument("invalid CDI date");cdi_values.push_back({dt,number(cell(cdi,row,cvalue))});}
    J series=J::object();for(auto&[name,values]:groups)add_series(series,name,std::move(values));add_series(series,"CDI",std::move(cdi_values));
    return {200,J({{"title",title+" Performance"},{"series",series}}).dump()};
  }catch(const std::exception&e){std::cerr<<"hedge-fund performance endpoint failed: "<<e.what()<<'\n';return {500,"Internal Server Error"};}
}
}
