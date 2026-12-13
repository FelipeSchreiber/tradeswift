#include "binance_fit.hpp"
#include "binance_surface.hpp"
#include "black_scholes.hpp"
#include "smile_interpolation.hpp"
#include "volatility_models.hpp"
#include "../third_party/nlohmann/json.hpp"
#include <algorithm>
#include <cmath>
#include <map>
#include <string>
#include <vector>

namespace tradeswift {
namespace {
using J=nlohmann::ordered_json;
std::string param(std::string_view q,std::string_view key,const std::string& fallback){if(!q.empty()&&q.front()=='?')q.remove_prefix(1);while(!q.empty()){std::size_t amp=0;while(amp<q.size()&&q[amp]!='&')++amp;auto part=q.substr(0,amp);std::size_t eq=0;while(eq<part.size()&&part[eq]!='=')++eq;if(eq==key.size()&&std::equal(key.begin(),key.end(),part.begin()))return eq==part.size()?"":std::string(part.begin()+static_cast<std::ptrdiff_t>(eq+1),part.end());if(amp==q.size())break;q.remove_prefix(amp+1);}return fallback;}
std::vector<double> linspace(double a,double b,int n){std::vector<double>v(static_cast<std::size_t>(n));for(int i=0;i<n;++i)v[static_cast<std::size_t>(i)]=i==n-1?b:a+(b-a)*i/(n-1);return v;}
double interp(const std::vector<double>&x,const std::vector<double>&y,double q){if(q<=x.front())return y.front();if(q>=x.back())return y.back();auto hi=std::lower_bound(x.begin(),x.end(),q);auto i=static_cast<std::size_t>(hi-x.begin()-1);double w=(q-x[i])/(x[i+1]-x[i]);return y[i]*(1-w)+y[i+1]*w;}
}
EvaluationResponse binance_fit_response(std::string_view query){
 try{
  auto response=binance_surface_response(query);if(response.status!=200)return response;J surf=J::parse(response.body);const double spot=surf.at("spot").get<double>();std::string method=param(query,"method","poly");if(method!="linear"&&method!="spline"&&method!="poly"&&method!="svi"&&method!="sabr")method="poly";
  std::map<std::string,std::vector<J>> groups;for(const auto&p:surf.at("points"))groups[p.at("tenor").get<std::string>()].push_back(p);J slices=J::array();
  for(auto&[tenor,rows]:groups){if(rows.size()<3)continue;try{
   std::sort(rows.begin(),rows.end(),[](const J&a,const J&b){return a.at("k").get<double>()<b.at("k").get<double>();});std::vector<double>k,iv,strikes;J market=J::array();for(auto&r:rows){k.push_back(r.at("k").get<double>());iv.push_back(r.at("iv").get<double>());strikes.push_back(r.at("K").get<double>());market.push_back({{"k",k.back()},{"iv",iv.back()}});}double time=rows.front().at("T").get<double>(),forward=spot;auto fine=linspace(k.front()-.02,k.back()+.02,160);std::vector<double>fitted;J params=J::object();double error=0;
   if(method=="svi"){auto fit=volatility_models::fit_svi_slice(k,iv,time);auto p=fit.params;error=fit.rmse;params={{"a",p.a},{"b",p.b},{"rho",p.rho},{"m",p.m},{"sigma",p.sigma}};for(double x:fine)fitted.push_back(volatility_models::svi_implied_vol(x,time,p));}
   else if(method=="sabr"){auto fit=volatility_models::fit_sabr_slice(forward,strikes,iv,time,.5);auto p=fit.params;error=fit.rmse;params={{"alpha",p.alpha},{"beta",p.beta},{"rho",p.rho},{"nu",p.nu}};for(double x:fine)fitted.push_back(volatility_models::sabr_vol(forward,forward*std::exp(x),time,p));}
   else{smile_interpolation::Smile fit(k,iv,method);for(std::size_t i=0;i<k.size();++i){double d=fit(k[i])-iv[i];error+=d*d;}error=std::sqrt(error/k.size());auto p=fit.params();if(p)params={{"c2",p->c2},{"c1",p->c1},{"c0",p->c0}};for(double x:fine)fitted.push_back(fit(x));}
   J curve=J::array();std::vector<std::pair<double,double>> deltas;for(std::size_t i=0;i<fine.size();++i){curve.push_back({{"k",fine[i]},{"iv",fitted[i]}});deltas.emplace_back(black_scholes::gk_delta(spot,spot*std::exp(fine[i]),time,0,0,fitted[i],"call"),fine[i]);}std::sort(deltas.begin(),deltas.end());J delta_points=J::array();for(double target:{.10,.25,.50,.75,.90}){if(target<deltas.front().first||target>deltas.back().first)continue;auto hi=std::lower_bound(deltas.begin(),deltas.end(),target,[](const auto&a,double d){return a.first<d;});double x;if(hi==deltas.begin())x=hi->second;else{auto lo=hi-1;double w=(target-lo->first)/(hi->first-lo->first);x=lo->second*(1-w)+hi->second*w;}double vol=interp(fine,fitted,x);auto rounded=[](double v,int d){return std::nearbyint(v*std::pow(10.0,d))/std::pow(10.0,d);};delta_points.push_back({{"delta",target},{"k",rounded(x,6)},{"K",rounded(spot*std::exp(x),4)},{"iv",rounded(vol,6)}});}
   slices.push_back({{"tenor",tenor},{"T",time},{"market",market},{"curve",curve},{"params",params},{"rmse",error},{"delta_points",delta_points}});
  }catch(const std::exception&){continue;}}
  return {200,J{{"method",method},{"underlying",surf.at("underlying")},{"spot",spot},{"deltas",{.10,.25,.50,.75,.90}},{"slices",slices}}.dump()};
 }catch(const std::exception&e){return {502,J{{"detail",std::string("Binance EAPI: ")+e.what()}}.dump()};}
}
}
