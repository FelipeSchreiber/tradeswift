#include "income_statement_processor.hpp"

#include "cvm_financial_utils.hpp"

#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdlib>
#include <map>
#include <tuple>

namespace tradeswift::cvm {
namespace {
std::string trim(std::string text) {
  const auto first=text.find_first_not_of(" \t\r\n\f\v");
  if(first==std::string::npos)return "";
  return text.substr(first,text.find_last_not_of(" \t\r\n\f\v")-first+1);
}
bool valid_date(const std::string& d) {
  if(d.size()!=10||d[4]!='-'||d[7]!='-')return false;
  for(std::size_t i:{0U,1U,2U,3U,5U,6U,8U,9U})if(d[i]<'0'||d[i]>'9')return false;
  return true;
}
int year(const std::string& d){return std::stoi(d.substr(0,4));}
int month(const std::string& d){return std::stoi(d.substr(5,2));}
int day(const std::string& d){return std::stoi(d.substr(8,2));}
bool leap(int y){return y%4==0&&(y%100!=0||y%400==0);}
int month_days(int y,int m){static const int n[]{31,28,31,30,31,30,31,31,30,31,30,31};return m==2?n[m-1]+(leap(y)?1:0):n[m-1];}
std::string pad(int value){auto text=std::to_string(value);return text.size()<2?"0"+text:text;}
std::string date_string(int y,int m,int d){return std::to_string(y)+"-"+pad(m)+"-"+pad(d);}
std::string minus_year(const std::string& d){int y=year(d)-1,m=month(d);return date_string(y,m,std::min(day(d),month_days(y,m)));}
// Civil date to an integer day count, used only for Python's >=360 day annual check.
long long day_number(int y,unsigned m,unsigned d){
  y-=m<=2; const int era=(y>=0?y:y-399)/400; const unsigned yoe=static_cast<unsigned>(y-era*400);
  const unsigned mp=m>2?m-3:m+9;
  const unsigned doy=(153*mp+2)/5+d-1;
  const unsigned doe=yoe*365+yoe/4-yoe/100+doy; return era*146097LL+static_cast<long long>(doe);
}
std::string minus_day(const std::string& d){
  int y=year(d),m=month(d),dd=day(d)-1;
  if(dd==0){if(--m==0){m=12;--y;}dd=month_days(y,m);}
  return date_string(y,m,dd);
}
double version_value(const std::string& text){char* end=nullptr;double v=std::strtod(text.c_str(),&end);return end==text.c_str()||*end!='\0'||std::isnan(v)?1.0:v;}
struct Candidate{std::size_t original;const IncomeInput* row;std::string item;double amount;};
using YtdKey=std::tuple<std::string,std::string,std::string,std::string,std::string>;
using SeriesKey=std::tuple<std::string,std::string,std::string,std::string>;
using PeriodKey=std::tuple<std::string,std::string,std::string>;
int filing_compare(const Candidate& a,const Candidate& b){
  const bool av=valid_date(a.row->refer_date),bv=valid_date(b.row->refer_date);
  if(av!=bv)return av?1:-1;
  if(av&&a.row->refer_date!=b.row->refer_date)return a.row->refer_date<b.row->refer_date?-1:1;
  const double va=version_value(a.row->version),vb=version_value(b.row->version);
  return va<vb?-1:va>vb?1:0;
}
}

std::vector<IncomeRow> build_income_statement(const std::vector<IncomeInput>& input){
  std::vector<Candidate> candidates;
  for(std::size_t i=0;i<input.size();++i){
    const auto& row=input[i];
    std::string order=row.order;std::transform(order.begin(),order.end(),order.begin(),[](unsigned char c){return static_cast<char>(std::toupper(c));});
    if(order.rfind("PEN",0)==0||!valid_date(row.start_date)||!valid_date(row.end_date))continue;
    std::string statement=row.statement;std::transform(statement.begin(),statement.end(),statement.begin(),[](unsigned char c){return static_cast<char>(std::toupper(c));});
    std::string item;
    if(statement=="DVA"){if(row.account_code!="7.04.01")continue;item="da";}
    else if(statement=="DRE"){
      if(std::count(row.account_code.begin(),row.account_code.end(),'.')!=1)continue;
      const auto classified=income_statement_item(row.account_code,row.account_description);if(!classified)continue;item=*classified;
    }else continue;
    const auto amount=to_reais(row.value,row.currency_scale);if(!amount||std::isnan(*amount))continue;
    candidates.push_back({i,&row,item,*amount});
  }
  std::map<YtdKey,Candidate> earliest;
  for(const auto& c:candidates){const auto& r=*c.row;YtdKey key{r.cvm_code,r.refer_date,r.version,c.item,r.end_date};auto it=earliest.find(key);if(it==earliest.end()||r.start_date<it->second.row->start_date)earliest[key]=c;}
  std::map<SeriesKey,Candidate> latest;
  for(const auto& pair:earliest){const auto& c=pair.second;const auto& r=*c.row;SeriesKey key{r.cvm_code,r.scope,c.item,r.end_date};auto it=latest.find(key);if(it==latest.end()||filing_compare(c,it->second)>0||(filing_compare(c,it->second)==0&&c.original>it->second.original))latest[key]=c;}
  std::map<PeriodKey,bool> nonzero;
  for(const auto& pair:latest){const auto& c=pair.second;const auto& r=*c.row;nonzero[{r.cvm_code,r.scope,r.end_date}] = nonzero[{r.cvm_code,r.scope,r.end_date}]||c.amount!=0.0;}
  std::vector<Candidate> selected;
  for(const auto& pair:latest){const auto& c=pair.second;const auto& r=*c.row;if(nonzero[{r.cvm_code,r.scope,r.end_date}])selected.push_back(c);}
  std::stable_sort(selected.begin(),selected.end(),[](const auto& a,const auto& b){return std::tie(a.row->company_name,a.row->scope,a.item,a.row->end_date)<std::tie(b.row->company_name,b.row->scope,b.item,b.row->end_date);});
  std::map<SeriesKey,double> ytd;
  for(const auto& c:selected){const auto& r=*c.row;ytd[{r.cvm_code,r.scope,c.item,r.end_date}]=c.item=="da"?std::abs(c.amount):c.amount;}
  std::vector<IncomeRow> result;
  for(const auto& c:selected){const auto& r=*c.row;const double value=ytd.at({r.cvm_code,r.scope,c.item,r.end_date});
    bool has_ltm=false;double ltm=0.0;
    if(day_number(year(r.end_date),static_cast<unsigned>(month(r.end_date)),static_cast<unsigned>(day(r.end_date)))-day_number(year(r.start_date),static_cast<unsigned>(month(r.start_date)),static_cast<unsigned>(day(r.start_date)))>=360){has_ltm=true;ltm=value;}
    else{
      const auto prev_same=ytd.find({r.cvm_code,r.scope,c.item,minus_year(r.end_date)});
      const auto prev_fy=ytd.find({r.cvm_code,r.scope,c.item,minus_day(r.start_date)});
      if(prev_same!=ytd.end()&&prev_fy!=ytd.end()){has_ltm=true;ltm=value+prev_fy->second-prev_same->second;}
    }
    result.push_back({r.cnpj,trim(r.cvm_code),trim(r.company_name),r.scope,r.start_date,r.end_date,
        quarter_label(year(r.end_date),month(r.end_date)),c.item,r.account_code,trim(r.account_description),value,has_ltm,ltm});
  }
  return result;
}
}
