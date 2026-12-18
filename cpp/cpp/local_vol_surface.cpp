#include "local_vol_surface.hpp"
#include "black_scholes.hpp"
#include "numpy_random.hpp"

#include <algorithm>
#include <cmath>
#include <limits>
#include <stdexcept>
#include <utility>

namespace tradeswift {

LocalVolSurface::LocalVolSurface(std::vector<Slice> slices, double spot,
                                 double domestic_rate, double foreign_rate)
    : slices_(std::move(slices)), spot_(spot),
      domestic_rate_(domestic_rate), foreign_rate_(foreign_rate) {
  std::sort(slices_.begin(), slices_.end(),
            [](const Slice& a, const Slice& b) {
              return !std::isnan(a.time) && (std::isnan(b.time) || a.time < b.time);
            });
}

double LocalVolSurface::total_variance(double k, double time) const {
  if (slices_.empty()) throw std::out_of_range("At least one slice is required");
  const auto& first = slices_.front();
  const auto& last = slices_.back();
  if (time <= first.time) return first.variance(k) * (time / first.time);
  if (time >= last.time) return last.variance(k) * (time / last.time);
  auto high = std::lower_bound(slices_.begin(), slices_.end(), time,
                              [](const Slice& slice, double t) { return slice.time < t; });
  if (high == slices_.begin() || high == slices_.end())
    throw std::invalid_argument("Time is not comparable");
  const auto& low = *(high - 1);
  const double weight = (time - low.time) / (high->time - low.time);
  return (1 - weight) * low.variance(k) + weight * high->variance(k);
}

double LocalVolSurface::implied_vol(double k, double time) const {
  return std::sqrt(std::max(total_variance(k, time), 1e-10) / time);
}

LocalVolSurface::Decomposition LocalVolSurface::decompose(double k, double time) const {
  const double dk = 1e-3;
  const double dt = std::max(1e-4, time * 1e-3);
  const double w = std::max(total_variance(k, time), 1e-8);
  const double plus = total_variance(k + dk, time), minus = total_variance(k - dk, time);
  const double dwdk = (plus - minus) / (2 * dk);
  const double d2wdk2 = (plus - 2 * w + minus) / (dk * dk);
  const double tp = time + dt, tm = std::max(time - dt, 1e-6);
  const double dwdt = (total_variance(k, tp) - total_variance(k, tm)) / (tp - tm);
  const double skew = -(k / w) * dwdk;
  const double quartic = .25 * (-.25 - 1 / w + k * k / (w * w)) * dwdk * dwdk;
  const double curvature = .5 * d2wdk2;
  const double denominator = std::max(1 + skew + quartic + curvature, 1e-6);
  const double variance = std::max(std::max(dwdt, 1e-8) / denominator, 1e-8);
  return {k, time, w, std::sqrt(std::max(w, 1e-10) / time), dwdk, d2wdk2,
          dwdt, skew, quartic, curvature, denominator, variance, std::sqrt(variance)};
}

double LocalVolSurface::local_vol(double k, double time) const {
  return decompose(k, time).local_vol;
}

double LocalVolSurface::local_vol_from_spot(double spot, double time) const {
  const double effective_time = std::max(time, 1e-6);
  const double forward = black_scholes::forward(spot_, domestic_rate_, foreign_rate_, effective_time);
  return local_vol(std::log(spot / forward), effective_time);
}

LocalVolSurface::PathSummary LocalVolSurface::simulate_paths(const std::string& model,double time,
    std::optional<double> sigma,std::optional<double> v0,double kappa,
    std::optional<double> theta,double xi,double rho,int paths,int keep,int bins,std::uint64_t seed) const {
  if(!(time>0)||paths<2||bins<1)throw std::invalid_argument("time must be positive, paths at least two, and bins positive");
  constexpr int steps=60;const double dt=time/steps,sqrt_dt=std::sqrt(dt),drift=(domestic_rate_-foreign_rate_)*dt;
  NumpyRandom random(seed);std::vector<double> log_spot(static_cast<std::size_t>(paths),std::log(spot_)),variance(static_cast<std::size_t>(paths));
  std::vector<std::vector<double>> matrix(static_cast<std::size_t>(steps+1),std::vector<double>(static_cast<std::size_t>(paths)));
  matrix[0]=log_spot;
  if(model=="gbm"){
    if(!sigma||!std::isfinite(*sigma)||*sigma<=0)sigma=implied_vol(0,time);
    std::vector<double> z(static_cast<std::size_t>(paths));
    for(int step=0;step<steps;++step){for(double&x:z)x=random.normal();for(int i=0;i<paths;++i){auto j=static_cast<std::size_t>(i);log_spot[j]+=drift-.5*(*sigma)*(*sigma)*dt+(*sigma)*sqrt_dt*z[j];}matrix[static_cast<std::size_t>(step+1)]=log_spot;}
  }else if(model=="slv"){
    const double atm=implied_vol(0,time),initial=(!v0||!std::isfinite(*v0)||*v0<=0)?atm*atm:*v0,long_run=(!theta||!std::isfinite(*theta)||*theta<=0)?atm*atm:*theta;
    std::fill(variance.begin(),variance.end(),initial);rho=std::clamp(rho,-.999,.999);
    std::vector<double> spot_vol(static_cast<std::size_t>(paths)),zv(static_cast<std::size_t>(paths)),zp(static_cast<std::size_t>(paths));
    for(int step=0;step<steps;++step){const double t=step*dt,expected=std::max(long_run+(initial-long_run)*std::exp(-kappa*t),1e-8);for(int i=0;i<paths;++i)spot_vol[static_cast<std::size_t>(i)]=std::clamp(local_vol_from_spot(std::exp(log_spot[static_cast<std::size_t>(i)]),t+dt/2),1e-3,5.0);for(double&z:zv)z=random.normal();for(double&z:zp)z=random.normal();for(int i=0;i<paths;++i){auto j=static_cast<std::size_t>(i);const double vp=std::max(variance[j],0.0),lev=std::clamp(spot_vol[j]/std::sqrt(expected),1e-3,20.0),vol=lev*std::sqrt(vp),zs=rho*zv[j]+std::sqrt(1-rho*rho)*zp[j];log_spot[j]+=drift-.5*vol*vol*dt+vol*sqrt_dt*zs;variance[j]+=kappa*(long_run-vp)*dt+xi*std::sqrt(vp)*sqrt_dt*zv[j];}matrix[static_cast<std::size_t>(step+1)]=log_spot;}
  }else{
    std::vector<double> z(static_cast<std::size_t>(paths)),vol(static_cast<std::size_t>(paths));
    for(int step=0;step<steps;++step){const double t=step*dt;for(int i=0;i<paths;++i)vol[static_cast<std::size_t>(i)]=std::clamp(local_vol_from_spot(std::exp(log_spot[static_cast<std::size_t>(i)]),t+dt/2),1e-3,5.0);for(double&x:z)x=random.normal();for(int i=0;i<paths;++i){auto j=static_cast<std::size_t>(i);log_spot[j]+=drift-.5*vol[j]*vol[j]*dt+vol[j]*sqrt_dt*z[j];}matrix[static_cast<std::size_t>(step+1)]=log_spot;}
  }
  PathSummary out;for(int step=0;step<=steps;++step)out.times.push_back(time*step/steps);const int count=keep<0?std::max(0,paths+keep):std::min(paths,keep);for(int p=0;p<count;++p){std::vector<double> row;row.reserve(steps+1);for(int step=0;step<=steps;++step)row.push_back(std::exp(matrix[static_cast<std::size_t>(step)][static_cast<std::size_t>(p)]));out.paths.push_back(std::move(row));}
  std::vector<double> terminal;terminal.reserve(static_cast<std::size_t>(paths));double mean=0,m2=0,minimum=std::numeric_limits<double>::infinity(),maximum=-minimum;for(int i=0;i<paths;++i){double x=std::exp(log_spot[static_cast<std::size_t>(i)]);terminal.push_back(x);double delta=x-mean;mean+=delta/(i+1);m2+=delta*(x-mean);minimum=std::min(minimum,x);maximum=std::max(maximum,x);}if(minimum==maximum){minimum-=.5;maximum+=.5;}const double width=(maximum-minimum)/bins;std::vector<int> counts(static_cast<std::size_t>(bins));for(double x:terminal){int index=static_cast<int>((x-minimum)/width);index=std::clamp(index,0,bins-1);++counts[static_cast<std::size_t>(index)];}for(int i=0;i<bins;++i){out.terminal_x.push_back(minimum+(i+.5)*width);out.terminal_density.push_back(counts[static_cast<std::size_t>(i)]/(paths*width));}out.mean=mean;out.standard_deviation=std::sqrt(m2/(paths-1));out.forward=black_scholes::forward(spot_,domestic_rate_,foreign_rate_,time);return out;
}

LocalVolSurface::PriceEstimate LocalVolSurface::least_squares_price(double strike,double time,
    const std::string& option,int paths,std::uint64_t seed) const {
  if(!(time>0)||paths<2)throw std::invalid_argument("time must be positive and paths at least two");
  constexpr int steps=60;const double dt=time/steps,sqrt_dt=std::sqrt(dt),drift=(domestic_rate_-foreign_rate_)*dt,discount=std::exp(-domestic_rate_*dt);
  NumpyRandom random(seed);std::vector<double> log_spot(static_cast<std::size_t>(paths),std::log(spot_));std::vector<std::vector<double>> matrix(static_cast<std::size_t>(steps+1),std::vector<double>(static_cast<std::size_t>(paths)));matrix[0]=log_spot;
  std::vector<double> vol(static_cast<std::size_t>(paths)),z(static_cast<std::size_t>(paths));for(int step=0;step<steps;++step){for(int i=0;i<paths;++i)vol[static_cast<std::size_t>(i)]=std::clamp(local_vol_from_spot(std::exp(log_spot[static_cast<std::size_t>(i)]),step*dt+dt/2),1e-3,5.0);for(double&x:z)x=random.normal();for(int i=0;i<paths;++i){auto j=static_cast<std::size_t>(i);log_spot[j]+=drift-.5*vol[j]*vol[j]*dt+vol[j]*sqrt_dt*z[j];}matrix[static_cast<std::size_t>(step+1)]=log_spot;}
  auto intrinsic=[&](double s){return option=="call"?std::max(s-strike,0.0):std::max(strike-s,0.0);};std::vector<double>cash(static_cast<std::size_t>(paths));for(int i=0;i<paths;++i)cash[static_cast<std::size_t>(i)]=intrinsic(std::exp(matrix.back()[static_cast<std::size_t>(i)]));
  for(int step=steps-1;step>=1;--step){for(double&x:cash)x*=discount;std::vector<int>itm;for(int i=0;i<paths;++i)if(intrinsic(std::exp(matrix[static_cast<std::size_t>(step)][static_cast<std::size_t>(i)]))>0)itm.push_back(i);if(itm.size()<3)continue;
    std::vector<std::vector<double>>q(3,std::vector<double>(itm.size()));for(std::size_t j=0;j<itm.size();++j){double s=std::exp(matrix[static_cast<std::size_t>(step)][static_cast<std::size_t>(itm[j])]);q[0][j]=1;q[1][j]=s;q[2][j]=s*s;}double r[3][3]{};
    for(int c=0;c<3;++c){for(int k=0;k<c;++k){double dot=0;for(std::size_t j=0;j<itm.size();++j)dot+=q[static_cast<std::size_t>(k)][j]*q[static_cast<std::size_t>(c)][j];r[k][c]=dot;for(std::size_t j=0;j<itm.size();++j)q[static_cast<std::size_t>(c)][j]-=dot*q[static_cast<std::size_t>(k)][j];}double norm=0;for(double x:q[static_cast<std::size_t>(c)])norm+=x*x;norm=std::sqrt(norm);r[c][c]=norm;if(norm>0)for(double&x:q[static_cast<std::size_t>(c)])x/=norm;}
    double rhs[3]{},beta[3]{};for(int c=0;c<3;++c)for(std::size_t j=0;j<itm.size();++j)rhs[c]+=q[static_cast<std::size_t>(c)][j]*cash[static_cast<std::size_t>(itm[j])];for(int c=2;c>=0;--c){double value=rhs[c];for(int k=c+1;k<3;++k)value-=r[c][k]*beta[k];beta[c]=r[c][c]==0?0:value/r[c][c];}
    for(int i:itm){auto j=static_cast<std::size_t>(i);double s=std::exp(matrix[static_cast<std::size_t>(step)][j]),exercise=intrinsic(s),continuation=beta[0]+beta[1]*s+beta[2]*s*s;if(exercise>=continuation)cash[j]=exercise;}
  }
  double mean=0,m2=0;for(int i=0;i<paths;++i){auto j=static_cast<std::size_t>(i);cash[j]*=discount;double delta=cash[j]-mean;mean+=delta/(i+1);m2+=delta*(cash[j]-mean);}return {mean,std::sqrt(m2/(paths-1)/paths)};
}

std::pair<double,double> LocalVolSurface::monte_carlo_price(double strike, double time,
    const std::string& option, int paths, int steps, std::uint64_t seed) const {
  if (!(time > 0) || paths < 2 || steps < 1)
    throw std::invalid_argument("time must be positive, paths at least two, and steps positive");
  NumpyRandom random(seed);
  const double dt=time/steps, sqrt_dt=std::sqrt(dt), drift=(domestic_rate_-foreign_rate_)*dt;
  std::vector<double> log_spot(static_cast<std::size_t>(paths),std::log(spot_));
  std::vector<double> normals(static_cast<std::size_t>(paths));
  for(int step=0;step<steps;++step) {
    const double t=step*dt;
    for(double& z:normals) z=random.normal();
    for(int i=0;i<paths;++i) {
      const auto index=static_cast<std::size_t>(i);
      const double value=std::exp(log_spot[index]);
      const double sigma=std::clamp(local_vol_from_spot(value,t+dt/2),1e-3,5.0);
      log_spot[index]+=drift-.5*sigma*sigma*dt+sigma*sqrt_dt*normals[index];
    }
  }
  double mean=0,m2=0;const double discount=std::exp(-domestic_rate_*time);
  for(int i=0;i<paths;++i) {
    const double terminal=std::exp(log_spot[static_cast<std::size_t>(i)]);
    const double payoff=option=="call"?std::max(terminal-strike,0.0):std::max(strike-terminal,0.0);
    const double value=payoff*discount,delta=value-mean;
    mean+=delta/(i+1);m2+=delta*(value-mean);
  }
  return {mean,std::sqrt(m2/(paths-1)/paths)};
}

}  // namespace tradeswift
