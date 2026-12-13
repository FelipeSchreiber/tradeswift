#include "mock_ohlcv.hpp"
#include "numpy_random.hpp"
#include <algorithm>
#include <array>
#include <cctype>
#include <charconv>
#include <cmath>
#include <cstdio>
#include <ctime>
#include <fstream>
#include <stdexcept>
#include <string>
#include <vector>

namespace tradeswift::etl {
namespace {
struct Date { int year,month,day; };
std::int64_t days_from_civil(int y,unsigned m,unsigned d){
  y-=m<=2;const int era=(y>=0?y:y-399)/400;const unsigned yoe=static_cast<unsigned>(y-era*400);
  const unsigned doy=(153*(m+(m>2?-3:9))+2)/5+d-1;const unsigned doe=yoe*365+yoe/4-yoe/100+doy;
  return static_cast<std::int64_t>(era)*146097+static_cast<std::int64_t>(doe)-719468;
}
Date civil_from_days(std::int64_t z){
  z+=719468;const std::int64_t era=(z>=0?z:z-146096)/146097;const unsigned doe=static_cast<unsigned>(z-era*146097);
  const unsigned yoe=(doe-doe/1460+doe/36524-doe/146096)/365;int y=static_cast<int>(yoe)+static_cast<int>(era)*400;
  const unsigned doy=doe-(365*yoe+yoe/4-yoe/100);const unsigned mp=(5*doy+2)/153;
  const unsigned d=doy-(153*mp+2)/5+1;const unsigned m=mp+(mp<10?3:-9);y+=(m<=2);
  return {y,static_cast<int>(m),static_cast<int>(d)};
}
Date parse_date(const std::string& value){
  if(value.size()!=10||value[4]!='-'||value[7]!='-')throw std::invalid_argument("end_date must use YYYY-MM-DD");
  try{return {std::stoi(value.substr(0,4)),std::stoi(value.substr(5,2)),std::stoi(value.substr(8,2))};}
  catch(const std::exception&){throw std::invalid_argument("invalid end_date: "+value);}
}
std::string date_string(std::int64_t serial){const auto d=civil_from_days(serial);char out[11];std::snprintf(out,sizeof(out),"%04d-%02d-%02d",d.year,d.month,d.day);return out;}
std::vector<std::string> business_dates(const std::string& end,std::size_t count){
  const auto d=parse_date(end);std::int64_t day=days_from_civil(d.year,d.month,d.day);std::vector<std::string> reverse;reverse.reserve(count);
  while(reverse.size()<count){int weekday=static_cast<int>((day+4)%7);if(weekday<0)weekday+=7;if(weekday!=0&&weekday!=6)reverse.push_back(date_string(day));--day;}
  return std::vector<std::string>(reverse.rbegin(),reverse.rend());
}
double round4(double x){return std::nearbyint(x*10000.0)/10000.0;}
std::string number_string(double value){
  std::array<char,64> buffer{};auto [end,error]=std::to_chars(buffer.data(),buffer.data()+buffer.size(),value,std::chars_format::general);
  if(error!=std::errc{})throw std::runtime_error("could not format mock price");
  std::string out(buffer.data(),end);if(out.find_first_of(".eE")==std::string::npos)out+=".0";return out;
}
}

std::vector<MockOhlcvBar> generate_mock_ohlcv(std::size_t n_days,double start_price,
    std::uint64_t seed,double annual_vol,double drift,const std::string& end_date){
  tradeswift::NumpyRandom rng(seed);const auto dates=business_dates(end_date,n_days);const double dt=1.0/252.0;
  std::vector<double> close(n_days);double cumulative=0;
  for(std::size_t i=0;i<n_days;++i){const double shock=rng.normal();const double log_return=(drift-.5*annual_vol*annual_vol)*dt+annual_vol*std::sqrt(dt)*shock;cumulative+=log_return;close[i]=start_price*std::exp(cumulative);}
  std::vector<double> open(n_days),high_extra(n_days),low_extra(n_days);std::vector<std::int64_t> volume(n_days);
  for(std::size_t i=0;i<n_days;++i){const double gap=rng.normal()*.002;open[i]=(i==0?start_price:close[i-1])*(1+gap);}
  for(auto& v:high_extra)v=std::exp(-6.0+.5*rng.normal());
  for(auto& v:low_extra)v=std::exp(-6.0+.5*rng.normal());
  for(auto& v:volume)v=static_cast<std::int64_t>(std::exp(std::log(1000000.0)+.4*rng.normal()));
  std::vector<MockOhlcvBar> bars;bars.reserve(n_days);
  for(std::size_t i=0;i<n_days;++i){const double hi=std::max(open[i],close[i])*(1+high_extra[i]);const double lo=std::min(open[i],close[i])*(1-low_extra[i]);bars.push_back({dates[i],round4(open[i]),round4(hi),round4(lo),round4(close[i]),volume[i]});}
  return bars;
}

std::filesystem::path save_mock_ohlcv(const std::string& asset,const std::filesystem::path& output_root,
    std::size_t n_days,double start_price,std::uint64_t seed,double annual_vol,double drift,const std::string& end_date){
  if(asset.empty()||!std::all_of(asset.begin(),asset.end(),[](unsigned char c){return std::isalnum(c)||c=='_'||c=='-';}))throw std::invalid_argument("Invalid asset name: "+asset);
  std::string end=end_date;if(end.empty()){
    const auto now=std::time(nullptr);const auto* local=std::localtime(&now);
    if(!local)throw std::runtime_error("could not determine current date");
    const int year=local->tm_year+1900,month=local->tm_mon+1,day=local->tm_mday;
    if(year<0||year>9999)throw std::runtime_error("current date is outside the supported range");
    auto pad=[](int value,int width){auto s=std::to_string(value);return std::string(static_cast<std::size_t>(std::max(0,width-static_cast<int>(s.size()))),'0')+s;};
    end=pad(year,4)+"-"+pad(month,2)+"-"+pad(day,2);
  }
  const auto directory=output_root/"data_extracted"/"data_base"/"equity_b3";std::filesystem::create_directories(directory);
  const auto target=directory/("prices_"+asset+".csv");std::ofstream out(target,std::ios::binary);if(!out)throw std::runtime_error("cannot write mock OHLCV CSV: "+target.string());
  out<<"date,O,H,L,C,V\n";for(const auto& b:generate_mock_ohlcv(n_days,start_price,seed,annual_vol,drift,end))out<<b.date<<','<<number_string(b.open)<<','<<number_string(b.high)<<','<<number_string(b.low)<<','<<number_string(b.close)<<','<<b.volume<<'\n';
  return target;
}
}
