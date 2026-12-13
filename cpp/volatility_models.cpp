#include "volatility_models.hpp"

#include <algorithm>
#include <cmath>
#include <functional>
#include <stdexcept>
#include <limits>

namespace tradeswift::volatility_models {

double market_volatility(double k, double time) {
  const double atm = .105 + .035 * std::sqrt(time);
  const double skew = .10 + .22 * std::exp(-1.5 * time);
  const double curvature = .20 + .90 * std::exp(-2 * time);
  return atm + skew * k + curvature * k * k;
}

double svi_total_variance(double k, const SviParams& p) {
  const double d = k - p.m;
  return p.a + p.b * (p.rho * d + std::sqrt(d * d + p.sigma * p.sigma));
}

double svi_implied_vol(double k, double time, const SviParams& p) {
  return std::sqrt(std::max(svi_total_variance(k, p), 1e-10) / time);
}

double sabr_vol(double forward, double strike, double time, const SabrParams& p) {
  const double one_minus_beta = 1 - p.beta;
  const double fk_beta = std::pow(forward * strike, one_minus_beta / 2);
  const double log_fk = std::log(forward / strike);
  const double z = (p.nu / p.alpha) * fk_beta * log_fk;
  const double root = std::sqrt(1 - 2 * p.rho * z + z * z);
  const double xz = std::log((root + z - p.rho) / (1 - p.rho));
  const double z_over_x = std::abs(z) < 1e-7 ? 1 : z / (xz == 0 ? 1e-12 : xz);
  const double log_squared = log_fk * log_fk;
  const double beta_squared = one_minus_beta * one_minus_beta;
  const double a = p.alpha / (fk_beta * (1 + beta_squared * log_squared / 24 +
      beta_squared * beta_squared * log_squared * log_squared / 1920));
  const double b = 1 + (beta_squared * p.alpha * p.alpha / (24 * fk_beta * fk_beta) +
      p.rho * p.beta * p.nu * p.alpha / (4 * fk_beta) +
      (2 - 3 * p.rho * p.rho) * p.nu * p.nu / 24) * time;
  return a * z_over_x * b;
}

namespace {
using Residual = std::function<std::vector<double>(const std::vector<double>&)>;
double squared_norm(const std::vector<double>& x) { double s=0;for(double v:x)s+=v*v;return s; }
std::vector<double> solve(std::vector<std::vector<double>> a,std::vector<double> b) {
  const auto n=b.size();
  for(std::size_t p=0;p<n;++p){std::size_t q=p;for(std::size_t i=p+1;i<n;++i)if(std::abs(a[i][p])>std::abs(a[q][p]))q=i;std::swap(a[p],a[q]);std::swap(b[p],b[q]);
    if(std::abs(a[p][p])<1e-20) a[p][p]+=1e-12;
    double d=a[p][p];
    for(std::size_t j=p;j<n;++j) a[p][j]/=d;
    b[p]/=d;
    for(std::size_t i=0;i<n;++i)if(i!=p){double z=a[i][p];for(std::size_t j=p;j<n;++j)a[i][j]-=z*a[p][j];b[i]-=z*b[p];}}
  return b;
}
std::vector<double> bounded_least_squares(const Residual& residual,std::vector<double> x,
    const std::vector<double>& lower,const std::vector<double>& upper) {
  const auto n=x.size();for(std::size_t i=0;i<n;++i)x[i]=std::clamp(x[i],lower[i],upper[i]);
  auto f=residual(x);double cost=squared_norm(f)*.5,lambda=1e-3;
  for(int iteration=0;iteration<5000;++iteration){
    std::vector<std::vector<double>> j(f.size(),std::vector<double>(n));
    for(std::size_t c=0;c<n;++c){double h=std::sqrt(std::numeric_limits<double>::epsilon())*std::max(std::abs(x[c]),1.0),old=x[c];x[c]=std::min(upper[c],old+h);auto plus=residual(x);x[c]=std::max(lower[c],old-h);auto minus=residual(x);x[c]=old;double den=std::min(upper[c],old+h)-std::max(lower[c],old-h);for(std::size_t r=0;r<f.size();++r)j[r][c]=den==0?0:(plus[r]-minus[r])/den;}
    std::vector<std::vector<double>> normal(n,std::vector<double>(n));std::vector<double> gradient(n);double gmax=0;
    for(std::size_t a=0;a<n;++a){for(std::size_t r=0;r<f.size();++r)gradient[a]+=j[r][a]*f[r];gmax=std::max(gmax,std::abs(gradient[a]));for(std::size_t b=0;b<n;++b)for(std::size_t r=0;r<f.size();++r)normal[a][b]+=j[r][a]*j[r][b];}
    if(gmax<1e-8) break;
    for(std::size_t a=0;a<n;++a) normal[a][a]+=lambda*std::max(normal[a][a],1e-12);
    auto rhs=gradient;for(auto&v:rhs)v=-v;auto step=solve(std::move(normal),std::move(rhs));auto trial=x;double movement=0;
    for(std::size_t i=0;i<n;++i){trial[i]=std::clamp(x[i]+step[i],lower[i],upper[i]);movement=std::max(movement,std::abs(trial[i]-x[i]));}
    auto next=residual(trial);double next_cost=squared_norm(next)*.5;
    if(next_cost<cost){double improvement=cost-next_cost;x=std::move(trial);f=std::move(next);if(improvement<1e-14||movement<1e-10)break;cost=next_cost;lambda=std::max(lambda/3,1e-12);}else lambda=std::min(lambda*10,1e12);
  }
  return x;
}
double interpolate(const std::vector<double>& x,const std::vector<double>& y,double at){
  if(at<=x.front()) return y.front();
  if(at>=x.back()) return y.back();
  for(std::size_t i=1;i<x.size();++i)
    if(at<=x[i]) return y[i-1]+(y[i]-y[i-1])*(at-x[i-1])/(x[i]-x[i-1]);
  return y.back();
}
void validate_slice(const std::vector<double>& x,const std::vector<double>& iv,double time){
  if(x.empty()||x.size()!=iv.size()||!(time>0)||!std::isfinite(time)) throw std::invalid_argument("invalid volatility slice");
  for(std::size_t i=0;i<x.size();++i)
    if(!std::isfinite(x[i])||!std::isfinite(iv[i])) throw std::invalid_argument("slice values must be finite");
}
}

SviFit fit_svi_slice(const std::vector<double>& k,const std::vector<double>& iv,double time){
  validate_slice(k,iv,time);std::vector<double>w(k.size());for(std::size_t i=0;i<k.size();++i)w[i]=iv[i]*iv[i]*time;
  std::vector<double>x0={std::max(interpolate(k,w,0)*.5,1e-4),.1,-.3,0,.1};
  const Residual residual=[&](const std::vector<double>&v){SviParams p{v[0],v[1],v[2],v[3],v[4]};std::vector<double>e(k.size());for(std::size_t i=0;i<k.size();++i)e[i]=svi_total_variance(k[i],p)-w[i];return e;};
  const std::vector<std::vector<double>> starts{x0,{x0[0],3,.99,.5,.1},{x0[0],4,.99,.7,.1}};
  std::vector<double>x;double best_cost=std::numeric_limits<double>::infinity();
  for(const auto&start:starts){auto candidate=bounded_least_squares(residual,start,{-1,1e-6,-.999,-1,1e-4},{1,5,.999,1,2});const double cost=squared_norm(residual(candidate));if(cost<best_cost){x=std::move(candidate);best_cost=cost;}}
  SviParams p{x[0],x[1],x[2],x[3],x[4]};double error=0;for(std::size_t i=0;i<k.size();++i){double d=svi_implied_vol(k[i],time,p)-iv[i];error+=d*d;}return {p,std::sqrt(error/k.size())};
}

SabrFit fit_sabr_slice(double forward,const std::vector<double>& strikes,const std::vector<double>& iv,double time,double beta){
  validate_slice(strikes,iv,time);if(!(forward>0)||!(beta>=0&&beta<=1))throw std::invalid_argument("forward and beta are invalid");
  for(double strike:strikes)if(!(strike>0))throw std::invalid_argument("strikes must be positive");
  double atm=0;for(double v:iv)atm+=v/iv.size();if(strikes.front()<forward&&forward<strikes.back())atm=interpolate(strikes,iv,forward);
  auto x=bounded_least_squares([&](const std::vector<double>&v){SabrParams p{v[0],beta,v[1],v[2]};std::vector<double>e(iv.size());for(std::size_t i=0;i<iv.size();++i)e[i]=sabr_vol(forward,strikes[i],time,p)-iv[i];return e;},{atm*std::pow(forward,1-beta),-.3,.6},{1e-4,-.999,1e-4},{5,.999,5});
  SabrParams p{x[0],beta,x[1],x[2]};double error=0;for(std::size_t i=0;i<iv.size();++i){double d=sabr_vol(forward,strikes[i],time,p)-iv[i];error+=d*d;}return {p,std::sqrt(error/iv.size())};
}

std::map<std::string,SviParams> fit_svi_surface(std::vector<SurfacePoint> points){
  std::map<std::string,std::vector<SurfacePoint>> groups;
  for(auto& point:points)groups[point.tenor].push_back(std::move(point));
  std::map<std::string,SviParams> fitted;
  for(auto& [tenor,group]:groups){
    std::stable_sort(group.begin(),group.end(),[](const auto&a,const auto&b){return a.log_moneyness<b.log_moneyness;});
    if(group.empty())continue;
    std::vector<double> k,iv;k.reserve(group.size());iv.reserve(group.size());
    for(const auto& point:group){k.push_back(point.log_moneyness);iv.push_back(point.implied_volatility);}
    fitted[tenor]=fit_svi_slice(k,iv,group.front().time).params;
  }
  return fitted;
}

}  // namespace tradeswift::volatility_models
