#include "binance_localvol.hpp"
#include "binance_surface.hpp"
#include "local_vol_surface.hpp"
#include "smile_interpolation.hpp"
#include "volatility_models.hpp"
#include "../third_party/nlohmann/json.hpp"
#include <algorithm>
#include <cmath>
#include <map>
#include <limits>
#include <memory>
#include <optional>
#include <stdexcept>
#include <string>
#include <vector>
namespace tradeswift {
namespace {
using J=nlohmann::ordered_json;
struct Built{LocalVolSurface lv;std::string method;double min_k,max_k,min_t,max_t;};
std::vector<double> linspace(double a,double b,int n){std::vector<double>v(static_cast<std::size_t>(n));for(int i=0;i<n;++i)v[static_cast<std::size_t>(i)]=i==n-1?b:a+(b-a)*i/(n-1);return v;}
std::optional<double> optional_number(const J&j,const char*k){if(!j.contains(k)||j[k].is_null())return std::nullopt;if(!j[k].is_number())throw std::invalid_argument(std::string(k)+" must be numeric");return j[k].get<double>();}
Built build(const std::string&body){J input=J::parse(body);std::string underlying=input.value("underlying",std::string("BTCUSDT")),method=input.value("method",std::string("poly"));if(method!="linear"&&method!="spline"&&method!="poly"&&method!="svi"&&method!="sabr")method="poly";auto response=binance_surface_response("?underlying="+underlying);if(response.status!=200)throw std::runtime_error(response.body);J surf=J::parse(response.body);double spot=surf.at("spot").get<double>();std::map<std::string,std::vector<J>>groups;for(const auto&p:surf.at("points"))groups[p.at("tenor").get<std::string>()].push_back(p);std::vector<LocalVolSurface::Slice>slices;double min_t=std::numeric_limits<double>::infinity(),max_t=0;
 for(auto&[tenor,rows]:groups){(void)tenor;if(rows.size()<3)continue;std::sort(rows.begin(),rows.end(),[](const J&a,const J&b){return a.at("k").get<double>()<b.at("k").get<double>();});std::vector<double>k,iv,strikes;for(const auto&r:rows){k.push_back(r.at("k").get<double>());iv.push_back(r.at("iv").get<double>());strikes.push_back(r.at("K").get<double>());}double time=rows.front().at("T").get<double>();std::function<double(double)>vol;
  if(method=="svi"){auto p=volatility_models::fit_svi_slice(k,iv,time).params;vol=[p,time](double x){return volatility_models::svi_implied_vol(x,time,p);};}
  else if(method=="sabr"){auto p=volatility_models::fit_sabr_slice(spot,strikes,iv,time,.5).params;vol=[p,time,spot](double x){return volatility_models::sabr_vol(spot,spot*std::exp(x),time,p);};}
  else{auto fit=std::make_shared<smile_interpolation::Smile>(k,iv,method);vol=[fit](double x){return (*fit)(x);};}
  slices.push_back({time,[vol,time](double x){double v=std::max(vol(x),1e-8);return v*v*time;}});min_t=std::min(min_t,time);max_t=std::max(max_t,time);
 }
 if(slices.empty()) throw std::runtime_error("Binance: sem cotações de opções válidas");
 const auto&grid=surf.at("ks");
 if(grid.empty()) throw std::runtime_error("Binance: superfície observada vazia");
 return {LocalVolSurface(std::move(slices),spot,0,0),method,grid.front().get<double>(),grid.back().get<double>(),min_t,max_t};}
J error(const std::exception&e){return {{"detail",std::string("Binance EAPI: ")+e.what()}};}
}
EvaluationResponse binance_localvol_surface_response(const std::string&body){try{auto b=build(body);auto ks=linspace(b.min_k,b.max_k,41),ts=linspace(b.min_t,b.max_t,30);J local=J::array(),implied=J::array();for(double t:ts){J lr=J::array(),ir=J::array();for(double k:ks){lr.push_back(b.lv.local_vol(k,t));ir.push_back(b.lv.implied_vol(k,t));}local.push_back(std::move(lr));implied.push_back(std::move(ir));}return {200,J{{"method",b.method},{"ks",ks},{"Ts",ts},{"local",local},{"implied",implied}}.dump()};}catch(const std::exception&e){return {502,error(e).dump()};}}
EvaluationResponse binance_localvol_decompose_response(const std::string&body){try{J input=J::parse(body);auto b=build(body);double k=input.value("k",0.0),requested=input.value("T",.25),t=std::clamp(requested,b.min_t,b.max_t);auto d=b.lv.decompose(k,t);return {200,J{{"method",b.method},{"T_min",b.min_t},{"T_max",b.max_t},{"k",d.k},{"T",d.time},{"w",d.w},{"implied_vol",d.implied_vol},{"dwdk",d.dwdk},{"d2wdk2",d.d2wdk2},{"dwdT",d.dwdt},{"term_skew",d.term_skew},{"term_quartic",d.term_quartic},{"term_curv",d.term_curvature},{"denom",d.denominator},{"v_loc",d.local_variance},{"sigma_lv",d.local_vol}}.dump()};}catch(const std::exception&e){return {502,error(e).dump()};}}
EvaluationResponse binance_simulation_response(const std::string&body){try{J input=J::parse(body);auto b=build(body);double time=input.value("T",.25);std::string requested=input.value("model",std::string("local_vol")),model=requested=="gbm"||requested=="slv"?requested:"local_vol";auto s=b.lv.simulate_paths(model,time,optional_number(input,"sigma"),optional_number(input,"v0"),input.value("kappa",2.0),optional_number(input,"theta"),input.value("xi",.5),input.value("rho",-.5),input.value("n_paths",20000),input.value("n_keep",80),60,7);return {200,J{{"t",s.times},{"paths",s.paths},{"ST",{{"x",s.terminal_x},{"density",s.terminal_density}}},{"mean",s.mean},{"std",s.standard_deviation},{"F",s.forward},{"model",requested},{"method",b.method},{"T",time}}.dump()};}catch(const std::exception&e){return {502,error(e).dump()};}}
}
