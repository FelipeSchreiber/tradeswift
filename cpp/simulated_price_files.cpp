#include "simulated_price_files.hpp"
#include "legacy_numpy_random.hpp"
#include <algorithm>
#include <array>
#include <charconv>
#include <cctype>
#include <cmath>
#include <fstream>
#include <stdexcept>
#include <string>
#include <vector>

namespace tradeswift::etl {
namespace {
struct Date{int year,month,day;};
std::int64_t days_from_civil(int y,unsigned m,unsigned d){y-=m<=2;const int era=(y>=0?y:y-399)/400;const unsigned yoe=static_cast<unsigned>(y-era*400);const unsigned doy=(153*(m+(m>2?-3:9))+2)/5+d-1;const unsigned doe=yoe*365+yoe/4-yoe/100+doy;return static_cast<std::int64_t>(era)*146097+doe-719468;}
Date civil_from_days(std::int64_t z){z+=719468;const auto era=(z>=0?z:z-146096)/146097;const auto doe=static_cast<unsigned>(z-era*146097);const auto yoe=(doe-doe/1460+doe/36524-doe/146096)/365;int y=static_cast<int>(yoe)+static_cast<int>(era)*400;const auto doy=doe-(365*yoe+yoe/4-yoe/100);const auto mp=(5*doy+2)/153;const auto d=doy-(153*mp+2)/5+1;const auto m=mp+(mp<10?3:-9);y+=(m<=2);return {y,static_cast<int>(m),static_cast<int>(d)};}
Date parse_date(const std::string& s){if(s.size()!=10||s[4]!='-'||s[7]!='-')throw std::invalid_argument("date must use YYYY-MM-DD");return {std::stoi(s.substr(0,4)),std::stoi(s.substr(5,2)),std::stoi(s.substr(8,2))};}
std::string iso(std::int64_t serial){const auto d=civil_from_days(serial);auto pad=[](int n,int width){auto s=std::to_string(n);return std::string(static_cast<std::size_t>(std::max(0,width-static_cast<int>(s.size()))),'0')+s;};return pad(d.year,4)+"-"+pad(d.month,2)+"-"+pad(d.day,2);}
std::string number_string(double value){std::array<char,64>b{};auto [end,ec]=std::to_chars(b.data(),b.data()+b.size(),value,std::chars_format::general);if(ec!=std::errc{})throw std::runtime_error("could not format simulated price");std::string s(b.data(),end);if(s.find_first_of(".eE")==std::string::npos)s+=".0";return s;}
}
std::vector<SimulatedPriceRow> generate_simulated_prices(double mu,double sigma,std::uint32_t seed,const std::string& start_text,const std::string& end_text){
  const auto start=parse_date(start_text),end=parse_date(end_text);const auto first=days_from_civil(start.year,start.month,start.day),last=days_from_civil(end.year,end.month,end.day);
  std::vector<std::string> dates;for(auto day=first;day<=last;++day){int weekday=static_cast<int>((day+4)%7);if(weekday<0)weekday+=7;if(weekday!=0&&weekday!=6)dates.push_back(iso(day));}
  const double dt=1.0/252.0;tradeswift::LegacyNumpyRandom rng(seed);std::vector<double> random_component(dates.size());for(auto& v:random_component)v=std::sqrt(dt)*rng.normal();
  std::vector<double> prices(dates.size());if(!prices.empty()){prices[0]=100.0;for(std::size_t i=1;i<prices.size();++i)prices[i]=prices[i-1]*std::exp((mu-.5*sigma*sigma)*dt+sigma*random_component[i]);}
  std::vector<SimulatedPriceRow> result;result.reserve(prices.size());for(std::size_t i=0;i<prices.size();++i){std::optional<double> r;if(i>0)r=std::log(prices[i])-std::log(prices[i-1]);result.push_back({dates[i],prices[i],r});}return result;
}
std::filesystem::path generate_and_save_simulated_prices(const std::filesystem::path& output_dir,const std::string& suffix,double mu,double sigma,std::uint32_t seed){
  if(suffix.empty()||!std::all_of(suffix.begin(),suffix.end(),[](unsigned char c){return std::isalnum(c)||c=='_'||c=='-';}))throw std::invalid_argument("invalid asset suffix");
  std::filesystem::create_directories(output_dir);const auto path=output_dir/("price_data_"+suffix+".csv");std::ofstream out(path,std::ios::binary);if(!out)throw std::runtime_error("cannot write simulated price CSV: "+path.string());out<<"date,C,returns\n";
  for(const auto& row:generate_simulated_prices(mu,sigma,seed)){out<<row.date<<','<<number_string(row.close)<<',';if(row.log_return)out<<number_string(*row.log_return);out<<'\n';}return path;
}
std::vector<std::filesystem::path> generate_default_simulated_price_set(const std::filesystem::path& output_dir){
  const std::vector<SimulatedPriceAsset> assets={{"usdbrl",.05,.2,42},{"ibov",.07,.25,43},{"di",.06,.22,44}};std::vector<std::filesystem::path> paths;for(const auto& a:assets)paths.push_back(generate_and_save_simulated_prices(output_dir,a.suffix,a.mu,a.sigma,a.seed));return paths;
}
}
