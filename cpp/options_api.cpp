#include "options_api.hpp"
#include "black_scholes.hpp"
#include "local_vol_surface.hpp"
#include "market_surface.hpp"
#include "volatility_models.hpp"
#include "smile_interpolation.hpp"
#include "../third_party/nlohmann/json.hpp"
#include <algorithm>
#include <cmath>
#include <map>
#include <memory>
#include <stdexcept>

namespace tradeswift {
namespace {
using Json=nlohmann::ordered_json;
MarketParameters market(const Json& input) {
  MarketParameters p;
  if(!input.is_object())throw std::invalid_argument("request must be an object");
  auto read=[&](const char* key,double& value){if(input.contains(key)) {if(!input[key].is_number())throw std::invalid_argument(std::string(key)+" must be numeric");value=input[key].get<double>();}};
  read("spot",p.spot);read("rd",p.domestic_rate);read("rf",p.foreign_rate);read("noise_bps",p.noise_bps);
  if(input.contains("seed")) {
    if(input["seed"].is_number_unsigned()) p.seed=input["seed"].get<std::uint64_t>();
    else if(input["seed"].is_number_integer()) {const auto seed=input["seed"].get<std::int64_t>();if(seed<0)throw std::invalid_argument("seed must be non-negative");p.seed=static_cast<std::uint64_t>(seed);}
    else throw std::invalid_argument("seed must be an integer");
  }
  return p;
}
std::vector<std::string> tenors(const std::vector<MarketPoint>& pts){std::vector<std::string> names;for(const auto& p:pts)if(names.empty()||names.back()!=p.tenor)names.push_back(p.tenor);return names;}
std::vector<MarketPoint> slice(const std::vector<MarketPoint>& pts,const std::string& tenor){std::vector<MarketPoint> result;for(const auto&p:pts)if(p.tenor==tenor)result.push_back(p);return result;}
std::string method_name(std::string method){if(method!="svi"&&method!="sabr"&&method!="poly"&&method!="spline"&&method!="linear")return "svi";return method;}
LocalVolSurface local_surface(const MarketParameters& p,const std::vector<MarketPoint>& pts,const std::string& requested="svi"){const std::string method=method_name(requested);auto names=tenors(pts);std::vector<LocalVolSurface::Slice>slices;for(const auto&name:names){auto g=slice(pts,name);std::vector<double>k,iv,strikes;for(const auto&x:g){k.push_back(x.log_moneyness);iv.push_back(x.implied_volatility);strikes.push_back(x.strike);}double t=g.front().time,forward=g.front().forward;std::function<double(double)> vol;
 if(method=="svi"){auto fit=volatility_models::fit_svi_slice(k,iv,t);auto params=fit.params;vol=[params,t](double x){return volatility_models::svi_implied_vol(x,t,params);};}
 else if(method=="sabr"){auto fit=volatility_models::fit_sabr_slice(forward,strikes,iv,t,.5);auto params=fit.params;vol=[params,t,forward](double x){return volatility_models::sabr_vol(forward,forward*std::exp(x),t,params);};}
 else{auto fit=std::make_shared<smile_interpolation::Smile>(k,iv,method);vol=[fit](double x){return (*fit)(x);};}
 slices.push_back({t,[vol,t](double x){double v=std::max(vol(x),1e-8);return v*v*t;}});}return LocalVolSurface(std::move(slices),p.spot,p.domestic_rate,p.foreign_rate);}
Json fail(const std::exception& e){return {{"detail",e.what()}};}
std::vector<double> linspace(double lo,double hi,int n){std::vector<double> v(static_cast<std::size_t>(n));for(int i=0;i<n;++i)v[static_cast<std::size_t>(i)]=i==n-1?hi:lo+(hi-lo)*i/(n-1);return v;}
}

EvaluationResponse interpolation_response(const std::string& body) {
  try {
    const Json root = Json::parse(body);
    const Json input = root.value("market", Json::object());
    const auto p = market(input);
    // Only the 18-tenor UI contract includes a method in InterpIn.
    const auto pts = root.contains("method") ? simulate_market_surface(p)
                                             : simulate_options_surface(p);
    const auto names = tenors(pts);
    std::string tenor = root.value("tenor", std::string("3M"));
    if (std::find(names.begin(), names.end(), tenor) == names.end())
      tenor = names[names.size() / 2];
    const auto g = slice(pts, tenor);
    std::vector<double> k, iv, strikes;
    for (const auto& x : g) {
      k.push_back(x.log_moneyness);
      iv.push_back(x.implied_volatility);
      strikes.push_back(x.strike);
    }
    double beta = root.value("beta", .5);
    auto sf = volatility_models::fit_svi_slice(k, iv, g.front().time);
    auto bf = volatility_models::fit_sabr_slice(g.front().forward, strikes, iv,
                                                g.front().time, beta);
    auto fine = linspace(k.front() - .02, k.back() + .02, 160);
    Json market_json = Json::array(), sc = Json::array(), bc = Json::array();
    for (std::size_t i = 0; i < k.size(); ++i)
      market_json.push_back({{"k", k[i]}, {"iv", iv[i]}});
    for (double x : fine) {
      sc.push_back({{"k", x},
                    {"iv", volatility_models::svi_implied_vol(x, g.front().time,
                                                              sf.params)}});
      bc.push_back(
          {{"k", x},
           {"iv", volatility_models::sabr_vol(g.front().forward,
                                              g.front().forward * std::exp(x),
                                              g.front().time, bf.params)}});
    }
    const auto method = method_name(root.value("method", std::string("svi")));
    // The original UI uses the request beta for the selected smile only.
    const auto surface = local_surface(p, pts, method);
    const auto kg = linspace(-.25, .25, 50);
    Json z = Json::array(), ts = Json::array();
    for (const auto& name : names) {
      const auto t = slice(pts, name).front().time;
      ts.push_back(t);
      Json row = Json::array();
      for (double x : kg)
        row.push_back(
            std::sqrt(std::max(surface.total_variance(x, t), 1e-10) / t));
      z.push_back(std::move(row));
    }
    Json methods = Json::object();
    for (const std::string id : {"linear", "spline", "poly"}) {
      const smile_interpolation::Smile smile(k, iv, id);
      Json curve = Json::array(), params = nullptr;
      double error = 0;
      for (std::size_t i = 0; i < k.size(); ++i) {
        const auto diff = smile(k[i]) - iv[i];
        error += diff * diff;
      }
      for (double x : fine) curve.push_back({{"k", x}, {"iv", smile(x)}});
      if (auto c = smile.params())
        params = {{"c2", c->c2}, {"c1", c->c1}, {"c0", c->c0}};
      methods[id] = {{"params", params},
                     {"rmse", std::sqrt(error / k.size())},
                     {"curve", std::move(curve)}};
    }
    Json svi = {{"params",
                 {{"a", sf.params.a},
                  {"b", sf.params.b},
                  {"rho", sf.params.rho},
                  {"m", sf.params.m},
                  {"sigma", sf.params.sigma}}},
                {"rmse", sf.rmse},
                {"curve", sc}};
    Json sabr = {{"params",
                  {{"alpha", bf.params.alpha},
                   {"beta", bf.params.beta},
                   {"rho", bf.params.rho},
                   {"nu", bf.params.nu}}},
                 {"rmse", bf.rmse},
                 {"curve", bc}};
    methods["svi"] = svi;
    methods["sabr"] = sabr;
    const Json labels = {{"linear", "Linear por partes"},
                         {"spline", "Spline cubico"},
                         {"poly", "Polinomial (grau 2)"},
                         {"svi", "SVI (Gatheral)"},
                         {"sabr", "SABR (Hagan)"}};
    return {200, Json({{"tenor", tenor},
                       {"T", g.front().time},
                       {"F", g.front().forward},
                       {"market", market_json},
                       {"method", method},
                       {"labels", labels},
                       {"methods", methods},
                       {"svi", svi},
                       {"sabr", sabr},
                       {"surface", {{"ks", kg}, {"Ts", ts}, {"z", z}}},
                       {"tenors", names}})
                     .dump()};
  } catch (const std::exception& e) {
    return {422, fail(e).dump()};
  }
}

EvaluationResponse local_vol_surface_response(const std::string& body) {
  try {
    const Json root=Json::parse(body);const auto p=market(root.value("market",root));
    const bool extended = root.contains("market") || root.contains("method");
    const auto pts = extended ? simulate_market_surface(p) : simulate_options_surface(p);
    const auto method = method_name(root.value("method", std::string("svi")));
    const auto lv = local_surface(p, pts, method);
    auto ks=linspace(-.22,.22,45),ts=linspace(pts.front().time,pts.back().time,35);Json local=Json::array(),implied=Json::array();
    for(double t:ts){Json lr=Json::array(),ir=Json::array();for(double k:ks){lr.push_back(lv.local_vol(k,t));ir.push_back(lv.implied_vol(k,t));}local.push_back(std::move(lr));implied.push_back(std::move(ir));}
    Json result = {{"ks",ks},{"Ts",ts},{"local",local},{"implied",implied}};
    if (extended) result["method"] = method;
    return {200,result.dump()};
  }catch(const std::exception&e){return {422,fail(e).dump()};}
}

EvaluationResponse local_vol_decompose_response(const std::string& body) {
  try {
    const Json root=Json::parse(body);
    const auto p=market(root.value("market",root));
    const auto pts=simulate_market_surface(p);
    std::string method=method_name(root.value("method",std::string("svi")));const auto lv=local_surface(p,pts,method);
    const double lo=pts.front().time,hi=pts.back().time;
    const double k=root.value("k",0.0),requested=root.value("T",.5),t=std::clamp(requested,lo,hi);
    const auto d=lv.decompose(k,t);
    return {200,Json({{"method",method},{"T_min",lo},{"T_max",hi},{"k",d.k},{"T",d.time},
      {"w",d.w},{"implied_vol",d.implied_vol},{"dwdk",d.dwdk},{"d2wdk2",d.d2wdk2},
      {"dwdT",d.dwdt},{"term_skew",d.term_skew},{"term_quartic",d.term_quartic},
      {"term_curv",d.term_curvature},{"denom",d.denominator},{"v_loc",d.local_variance},
      {"sigma_lv",d.local_vol}}).dump()};
  }catch(const std::exception&e){return {422,fail(e).dump()};}
}

EvaluationResponse local_vol_price_response(const std::string& body) {
  try {
    const Json root=Json::parse(body);const auto p=market(root.value("market",root));const auto pts=simulate_options_surface(p);const std::string method=method_name(root.value("method",std::string("svi")));const auto lv=local_surface(p,pts,method);
    const double t=root.value("T",.5),strike=root.value("K",5.4);const std::string option=root.value("option",std::string("call"));const int paths=root.value("n_paths",40000);
    if(!(t>0)||!(strike>0)||paths<2)throw std::invalid_argument("time and strike must be positive and n_paths at least two");
    const double f=black_scholes::forward(p.spot,p.domestic_rate,p.foreign_rate,t),k=std::log(strike/f),iv=lv.implied_vol(k,t);
    const double bs=black_scholes::gk_price(p.spot,strike,t,p.domestic_rate,p.foreign_rate,iv,option);const auto mc=lv.monte_carlo_price(strike,t,option,paths,60,7);
    return {200,Json({{"style",root.value("style",std::string("european"))},{"method",method},{"price",mc.first},{"stderr",mc.second},{"european_mc",mc.first},{"early_exercise",0.0},{"bs",bs},{"iv",iv},{"F",f},{"k",k},{"local_vol",lv.local_vol(k,t)},{"diff",mc.first-bs}}).dump()};
  }catch(const std::exception&e){return {422,fail(e).dump()};}
}

EvaluationResponse greeks_response(const std::string& body) {
  try {
    const Json root=Json::parse(body);const auto p=market(root.value("market",root));
    const auto pts=simulate_market_surface(p);const std::string method=method_name(root.value("method",std::string("svi")));const auto lv=local_surface(p,pts,method);
    const double t=root.value("T",.5),strike=root.value("K",5.4);
    const std::string option=root.value("option",std::string("call"));
    if(!(t>0)||!(strike>0))throw std::invalid_argument("time and strike must be positive");
    Json spots=Json::array(),iv=Json::array(),delta=Json::array(),gamma=Json::array(),vega=Json::array(),theta=Json::array(),rho=Json::array();
    for(int i=0;i<60;++i){const double spot=.8*p.spot+.4*p.spot*i/59.0;const double f=black_scholes::forward(spot,p.domestic_rate,p.foreign_rate,t),k=std::log(strike/f),vol=lv.implied_vol(k,t);
      spots.push_back(spot);iv.push_back(vol);delta.push_back(black_scholes::gk_delta(spot,strike,t,p.domestic_rate,p.foreign_rate,vol,option));
      gamma.push_back(black_scholes::gk_gamma(spot,strike,t,p.domestic_rate,p.foreign_rate,vol));
      vega.push_back(black_scholes::gk_vega(spot,strike,t,p.domestic_rate,p.foreign_rate,vol)/100.0);
      theta.push_back(black_scholes::gk_theta(spot,strike,t,p.domestic_rate,p.foreign_rate,vol,option)/365.0);
      rho.push_back(black_scholes::gk_rho(spot,strike,t,p.domestic_rate,p.foreign_rate,vol,option)/100.0);
    }
    return {200,Json({{"spots",spots},{"iv",iv},{"delta",delta},{"gamma",gamma},{"vega",vega},{"theta",theta},{"rho",rho},{"method",method},{"style",root.value("style",std::string("european"))},{"spot",p.spot},{"K",strike},{"T",t}}).dump()};
  }catch(const std::exception&e){return {422,fail(e).dump()};}
}

EvaluationResponse simulation_response(const std::string& body) {
  try {
    const Json root=Json::parse(body);const auto p=market(root.value("market",root));
    const auto pts=simulate_market_surface(p);const std::string method=method_name(root.value("method",std::string("svi")));const auto lv=local_surface(p,pts,method);const double t=root.value("T",.5);
    const std::string requested=root.value("model",std::string("local_vol"));
    const std::string model=requested=="gbm"||requested=="slv"?requested:"local_vol";
    auto optional_number=[&](const char*key)->std::optional<double>{if(!root.contains(key)||root[key].is_null())return std::nullopt;if(!root[key].is_number())throw std::invalid_argument(std::string(key)+" must be numeric");return root[key].get<double>();};
    const auto summary=lv.simulate_paths(model,t,optional_number("sigma"),optional_number("v0"),root.value("kappa",2.0),optional_number("theta"),root.value("xi",.5),root.value("rho",-.5),root.value("n_paths",20000),root.value("n_keep",80),60,7);
    Json paths=Json::array();for(const auto&row:summary.paths)paths.push_back(row);
    return {200,Json({{"t",summary.times},{"paths",paths},{"ST",{{"x",summary.terminal_x},{"density",summary.terminal_density}}},{"mean",summary.mean},{"std",summary.standard_deviation},{"F",summary.forward},{"model",requested},{"method",method},{"T",t}}).dump()};
  }catch(const std::exception&e){return {422,fail(e).dump()};}
}

EvaluationResponse price_response(const std::string& body) {
  try {
    const Json root=Json::parse(body);const auto p=market(root.value("market",root));const auto pts=simulate_market_surface(p);const std::string method=method_name(root.value("method",std::string("svi")));const auto lv=local_surface(p,pts,method);
    const double t=root.value("T",.5),strike=root.value("K",5.4);const int paths=root.value("n_paths",40000);const std::string option=root.value("option",std::string("call")),style=root.value("style",std::string("european"));
    if(!(t>0)||!(strike>0)||paths<2)throw std::invalid_argument("time and strike must be positive and n_paths at least two");
    const double f=black_scholes::forward(p.spot,p.domestic_rate,p.foreign_rate,t),k=std::log(strike/f),iv=lv.implied_vol(k,t),bs=black_scholes::gk_price(p.spot,strike,t,p.domestic_rate,p.foreign_rate,iv,option);const auto euro=lv.monte_carlo_price(strike,t,option,paths,60,7);
    double price=euro.first,stderr=euro.second,early=0;if(style=="american"){const auto amer=lv.least_squares_price(strike,t,option,paths,7);price=amer.price;stderr=amer.standard_error;early=price-euro.first;}
    return {200,Json({{"style",style},{"method",method},{"price",price},{"stderr",stderr},{"european_mc",euro.first},{"early_exercise",early},{"bs",bs},{"iv",iv},{"F",f},{"k",k},{"local_vol",lv.local_vol(k,t)},{"diff",price-bs}}).dump()};
  }catch(const std::exception&e){return {422,fail(e).dump()};}
}
}
