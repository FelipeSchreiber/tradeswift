#include "binance_surface.hpp"
#include "binance_options.hpp"
#include "black_scholes.hpp"
#include "../third_party/nlohmann/json.hpp"
#include <algorithm>
#include <cmath>
#include <limits>
#include <string>
#include <vector>
namespace tradeswift {
namespace {
using J=nlohmann::ordered_json;
struct Point{double k,iv;};struct Slice{std::string tenor;double time;std::vector<Point> points;};
double rounded(double x,int digits){double scale=std::pow(10.0,digits);return std::nearbyint(x*scale)/scale;}
double interp(const std::vector<Point>&p,double x){if(x<=p.front().k)return p.front().iv;if(x>=p.back().k)return p.back().iv;auto hi=std::lower_bound(p.begin(),p.end(),x,[](const Point&a,double v){return a.k<v;});auto lo=hi-1;double w=(x-lo->k)/(hi->k-lo->k);return lo->iv*(1-w)+hi->iv*w;}
std::vector<double> linspace(double a,double b,int n){std::vector<double>out(static_cast<std::size_t>(n));for(int i=0;i<n;++i)out[static_cast<std::size_t>(i)]=i==n-1?b:a+(b-a)*i/(n-1);return out;}
}
EvaluationResponse binance_surface_response(std::string_view query){try{auto chain_response=binance_options_chain_response(query);if(chain_response.status!=200)return {502,chain_response.body};J chain=J::parse(chain_response.body);const double spot=chain.at("spot").get<double>(),now=chain.value("time",0.0),year_ms=365.0*24*3600*1000;std::vector<J>points;std::vector<Slice>slices;
 for(auto&expiry:chain.at("expiries")){double time=(expiry.at("expiry").get<double>()-now)/year_ms;if(time<1.0/365)continue;std::string tenor=expiry.at("expiry_label").get<std::string>();std::vector<Point>current;
  for(auto&row:expiry.at("rows")){double strike=row.at("strike").get<double>();std::string option=strike<spot?"put":"call";const auto&quote=row.at(option);if(!quote.contains("mid")||quote["mid"].is_null())continue;double mid=quote["mid"].get<double>();if(!(mid>0))continue;double iv=black_scholes::implied_vol(mid,spot,strike,time,0,0,option);if(!std::isfinite(iv)||!(iv>0))continue;double k=std::log(strike/spot);points.push_back({{"tenor",tenor},{"T",time},{"F",spot},{"k",rounded(k,6)},{"K",rounded(strike,4)},{"option",option},{"price",rounded(mid,5)},{"iv",rounded(iv,6)}});current.push_back({k,iv});}
  std::sort(current.begin(),current.end(),[](auto&a,auto&b){return a.k<b.k;});if(current.size()>=3)slices.push_back({tenor,time,std::move(current)});
 }
 double kmin=std::numeric_limits<double>::infinity(),kmax=-kmin;for(auto&s:slices){kmin=std::min(kmin,s.points.front().k);kmax=std::max(kmax,s.points.back().k);}if(slices.empty()){kmin=-.2;kmax=.2;}auto grid=linspace(kmin,kmax,61);J ks=J::array(),times=J::array(),z=J::array(),tenors=J::array(),smile=J::array();for(double k:grid)ks.push_back(rounded(k,4));
 for(auto&s:slices){times.push_back(s.time);tenors.push_back(s.tenor);J row=J::array();for(double k:grid)row.push_back(interp(s.points,k));z.push_back(std::move(row));
  const double forward=black_scholes::forward(spot,0,0,s.time);std::vector<std::pair<double,double>> dense;dense.reserve(201);for(int i=0;i<201;++i){double k=grid.front()+(grid.back()-grid.front())*i/200.0;double iv=interp(s.points,k);dense.emplace_back(black_scholes::gk_delta(spot,forward*std::exp(k),s.time,0,0,iv,"call"),iv);}std::sort(dense.begin(),dense.end());auto delta_iv=[&](double target)->J{if(target<dense.front().first||target>dense.back().first)return nullptr;auto hi=std::lower_bound(dense.begin(),dense.end(),target,[](const auto&a,double d){return a.first<d;});if(hi==dense.begin())return rounded(hi->second,6);auto lo=hi-1;double w=(target-lo->first)/(hi->first-lo->first);return rounded(lo->second*(1-w)+hi->second*w,6);};
  smile.push_back({{"tenor",s.tenor},{"T",s.time},{"du",static_cast<int>(std::nearbyint(s.time*252))},{"c5",delta_iv(.05)},{"c10",delta_iv(.10)},{"c25",delta_iv(.25)},{"atm",delta_iv(.50)},{"p25",delta_iv(.75)},{"p10",delta_iv(.90)},{"p5",delta_iv(.95)}});
 }
 return {200,J{{"underlying",chain.at("underlying")},{"spot",spot},{"ks",ks},{"Ts",times},{"z",z},{"tenors",tenors},{"points",points},{"smile",smile}}.dump()};
 }catch(const std::exception&e){return {502,J{{"detail",std::string("Binance EAPI: ")+e.what()}}.dump()};}}
}
