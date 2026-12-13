#include "cvm_open_funds_collector.hpp"

#include "cvm_fund_registry_collector.hpp"

#include <algorithm>
#include <cctype>
#include <set>
#include <stdexcept>

namespace tradeswift::cvm {
namespace {
struct Date{int year,month,day;};
Date parse(const std::string& s){if(s.size()!=10||s[4]!='-'||s[7]!='-')throw std::invalid_argument("date must be ISO YYYY-MM-DD");return {std::stoi(s.substr(0,4)),std::stoi(s.substr(5,2)),std::stoi(s.substr(8,2))};}
bool leap(int y){return y%4==0&&(y%100!=0||y%400==0);}
int month_days(int y,int m){static const int n[]{31,28,31,30,31,30,31,31,30,31,30,31};if(m<1||m>12)throw std::invalid_argument("month outside 1..12");return m==2?n[1]+(leap(y)?1:0):n[m-1];}
long long day_number(int y,unsigned m,unsigned d){y-=m<=2;const int era=(y>=0?y:y-399)/400;const unsigned yoe=static_cast<unsigned>(y-era*400);const unsigned mp=m>2?m-3:m+9;const unsigned doy=(153*mp+2)/5+d-1;const unsigned doe=yoe*365+yoe/4-yoe/100+doy;return era*146097LL+static_cast<long long>(doe);}
int weekday(Date d){long long value=(day_number(d.year,static_cast<unsigned>(d.month),static_cast<unsigned>(d.day))+2)%7;if(value<0)value+=7;return static_cast<int>(value);}
Date previous(Date d){if(--d.day==0){if(--d.month==0){d.month=12;--d.year;}d.day=month_days(d.year,d.month);}return d;}
std::string format(Date d){auto pad=[](int n){return n<10?"0"+std::to_string(n):std::to_string(n);};return std::to_string(d.year)+"-"+pad(d.month)+"-"+pad(d.day);}
Date easter(int y){const int a=y%19,b=y/100,c=y%100,d=b/4,e=b%4,f=(b+8)/25,g=(b-f+1)/3;const int h=(19*a+b-d-g+15)%30,i=c/4,k=c%4,l=(32+2*e+2*i-h-k)%7,m=(a+11*h+22*l)/451;const int month=(h+l-7*m+114)/31,day=(h+l-7*m+114)%31+1;return {y,month,day};}
std::set<std::string> holidays(int y){std::set<std::string> result={format({y,1,1}),format({y,9,7}),format({y,11,2}),format({y,11,15})};if(y!=1931&&y!=1932)result.insert(format({y,4,21}));if(y>=1925)result.insert(format({y,5,1}));if(y>=1980)result.insert(format({y,10,12}));if(y>=2024)result.insert(format({y,11,20}));if(y>=1922)result.insert(format({y,12,25}));auto good=easter(y);good=previous(previous(good));result.insert(format(good));return result;}
}
bool is_brazil_business_day(const std::string& text){const auto date=parse(text);const int day=weekday(date);if(day==5||day==6)return false;const auto national=holidays(date.year);return national.find(text)==national.end();}
std::string two_brazil_business_days_ago(const std::string& value){Date date=parse(value);int remaining=2;while(remaining){date=previous(date);if(is_brazil_business_day(format(date)))--remaining;}return format(date);}
std::vector<OpenFundArchive> plan_open_fund_archives(int first_year,const std::string& today){
  std::vector<OpenFundArchive> result;
  for(int year=first_year;year<2021;++year){const auto name="inf_diario_fi_"+std::to_string(year)+".zip";result.push_back({"https://dados.cvm.gov.br/dados/FI/DOC/INF_DIARIO/DADOS/HIST/"+name,name,false});}
  const auto cutoff=parse(two_brazil_business_days_ago(today));
  for(int year=2021;year<=cutoff.year;++year){const int last=year==cutoff.year?cutoff.month:12;for(int month=1;month<=last;++month){const std::string mm=month<10?"0"+std::to_string(month):std::to_string(month);const auto name="inf_diario_fi_"+std::to_string(year)+mm+".zip";result.push_back({"https://dados.cvm.gov.br/dados/FI/DOC/INF_DIARIO/DADOS/"+name,name,true});}}
  return result;
}
std::vector<bool> download_open_fund_data(int first_year,const std::string& today,const std::filesystem::path& dir){
  std::filesystem::create_directories(dir);std::vector<bool> result;for(const auto& archive:plan_open_fund_archives(first_year,today))result.push_back(download_consolidated_registry(archive.url,dir));return result;
}
}
