#include "portfolio_optimizer.hpp"
#include <algorithm>
#include <cmath>
#include <numeric>
#include <limits>
#include <random>
#include <stdexcept>
#include <set>

namespace tradeswift {
namespace {
const std::vector<std::string> metric_ids={"sharpe","sortino","calmar","ann_return","total_return","hit_ratio","ann_vol","max_drawdown","mdd_vol","var","cvar","worst"};
bool better(double a,double b,const std::string& d){return std::isfinite(a)&&(d=="higher"?a>b:a<b);}
std::vector<double> combine(const std::vector<std::vector<double>>& r,const std::vector<double>& w){
 std::vector<double> p(r.size(),0);
 for(std::size_t i=0;i<r.size();++i)for(std::size_t j=0;j<w.size();++j)p[i]+=r[i][j]*w[j];
 return p;
}
std::vector<double> random_weights(std::mt19937_64& gen,std::size_t n){
 std::gamma_distribution<double> gamma(1.0,1.0);std::vector<double>w(n);double s=0;
 for(auto&x:w){x=gamma(gen);s+=x;}for(auto&x:w)x/=s;return w;
}
std::vector<double> solve(std::vector<std::vector<double>> a){
 const auto n=a.size();
 for(std::size_t p=0;p<n;++p){std::size_t pivot=p;for(std::size_t i=p+1;i<n;++i)if(std::abs(a[i][p])>std::abs(a[pivot][p]))pivot=i;
 std::swap(a[p],a[pivot]);if(std::abs(a[p][p])<1e-14)throw std::invalid_argument("singular covariance matrix");
 double d=a[p][p];for(std::size_t j=p;j<=n;++j)a[p][j]/=d;
 for(std::size_t i=0;i<n;++i)if(i!=p){double f=a[i][p];for(std::size_t j=p;j<=n;++j)a[i][j]-=f*a[p][j];}}
 std::vector<double>x(n);for(std::size_t i=0;i<n;++i)x[i]=a[i][n];return x;
}
std::vector<double> analytic(const std::vector<std::vector<double>>&r,const std::string&algo){
 const std::size_t n=r[0].size(),t=r.size();std::vector<double>mu(n,0);
 for(const auto&row:r)for(std::size_t j=0;j<n;++j)mu[j]+=row[j]/t;
 std::vector<std::vector<double>> a(n,std::vector<double>(n+1,0));
 for(const auto&row:r)for(std::size_t i=0;i<n;++i)for(std::size_t j=0;j<n;++j)a[i][j]+=(row[i]-mu[i])*(row[j]-mu[j])/std::max<std::size_t>(1,t-1);
 for(std::size_t i=0;i<n;++i){a[i][i]+=1e-10;a[i][n]=algo=="min_variance"?1.0:mu[i];}
 return solve(std::move(a));
}
double risk_budget_objective(const std::vector<std::vector<double>>&cov,const std::vector<double>&w,const std::vector<double>&budget){
 const auto n=w.size();std::vector<double> sigma_w(n,0);double variance=0;
 for(std::size_t i=0;i<n;++i)for(std::size_t j=0;j<n;++j)sigma_w[i]+=cov[i][j]*w[j];
 for(std::size_t i=0;i<n;++i)variance+=w[i]*sigma_w[i];
 if(!(variance>0))return std::numeric_limits<double>::infinity();
 double objective=0;for(std::size_t i=0;i<n;++i){double delta=w[i]*sigma_w[i]/variance-budget[i];objective+=delta*delta;}return objective;
}
std::vector<double> risk_budget_gradient(const std::vector<std::vector<double>>&cov,const std::vector<double>&w,const std::vector<double>&budget){
 const auto n=w.size();std::vector<double> sigma_w(n,0),denominator_gradient(n,0),contribution(n,0),gradient(n,0);
 for(std::size_t i=0;i<n;++i)for(std::size_t j=0;j<n;++j){sigma_w[i]+=cov[i][j]*w[j];denominator_gradient[i]+=(cov[i][j]+cov[j][i])*w[j];}
 double variance=0;for(std::size_t i=0;i<n;++i)variance+=w[i]*sigma_w[i];
 for(std::size_t i=0;i<n;++i)contribution[i]=w[i]*sigma_w[i]/variance;
 for(std::size_t k=0;k<n;++k)for(std::size_t i=0;i<n;++i){const double derivative=((i==k?sigma_w[i]:0)+w[i]*cov[i][k])/variance-w[i]*sigma_w[i]*denominator_gradient[k]/(variance*variance);gradient[k]+=2*(contribution[i]-budget[i])*derivative;}
 return gradient;
}
}
std::vector<double> project_portfolio_simplex(const std::vector<double>&v){
 if(v.empty())throw std::invalid_argument("weights cannot be empty");
 auto u=v;std::sort(u.begin(),u.end(),std::greater<double>());double sum=0,theta=0;
 for(std::size_t i=0;i<u.size();++i){sum+=u[i];double t=(sum-1.0)/(i+1);if(u[i]-t>0)theta=t;}
 std::vector<double>w(v.size());double total=0;for(std::size_t i=0;i<v.size();++i){w[i]=std::max(v[i]-theta,0.0);total+=w[i];}
 if(!(total>0)){std::fill(w.begin(),w.end(),1.0/w.size());return w;}for(auto&x:w)x/=total;return w;
}
std::vector<double> calculate_risk_budget_weights(const std::vector<std::vector<double>>&cov,const std::vector<double>&budget){
 if(budget.empty())throw std::invalid_argument("risk_budget_weights list cannot be empty");
 const auto n=budget.size();
 if(cov.size()!=n)throw std::invalid_argument("covariance shape must match risk budgets");
 for(std::size_t i=0;i<n;++i){if(cov[i].size()!=n)throw std::invalid_argument("covariance must be square");if(!(budget[i]>0)||!std::isfinite(budget[i]))throw std::invalid_argument("risk budgets must be positive");for(double value:cov[i])if(!std::isfinite(value))throw std::invalid_argument("covariance must be finite");}
 std::vector<double>w(n,1.0/n);double objective=risk_budget_objective(cov,w,budget);if(!std::isfinite(objective))throw std::invalid_argument("covariance must have positive portfolio variance");
 for(int iteration=0;iteration<10000;++iteration){const auto gradient=risk_budget_gradient(cov,w,budget);double step=1;auto next=w;double next_objective=objective;
   for(int backtrack=0;backtrack<60;++backtrack,step*=.5){std::vector<double>trial(n);for(std::size_t i=0;i<n;++i)trial[i]=w[i]-step*gradient[i];trial=project_portfolio_simplex(trial);const double value=risk_budget_objective(cov,trial,budget);if(value<objective){next=std::move(trial);next_objective=value;break;}}
   double movement=0;for(std::size_t i=0;i<n;++i)movement=std::max(movement,std::abs(next[i]-w[i]));if(next==w||movement<1e-12)break;w=std::move(next);objective=next_objective;
 }
 return w;
}
std::map<std::string,double> portfolio_metrics(const std::vector<double>&r){
 if(r.empty())throw std::invalid_argument("returns cannot be empty");
 int hits=0,neg=0;double capital=1,peak=1,mdd=0,sum=0,gains=0,losses=0,neg_sum=0;
 auto sorted=r;
 for(double x:r){if(!std::isfinite(x)||x<=-1)throw std::invalid_argument("invalid return");sum+=x;if(x>0){++hits;gains+=x;}if(x<0){++neg;losses-=x;neg_sum+=x;}capital*=1+x;peak=std::max(peak,capital);mdd=std::min(mdd,capital/peak-1);}
 const double n=r.size(),mean=sum/n,neg_mean=neg?neg_sum/neg:0;double varsum=0,down=0,m3=0,m4=0;
 for(double x:r){const double delta=x-mean,square=delta*delta;varsum+=square;m3+=square*delta;m4+=square*square;if(x<0)down+=(x-neg_mean)*(x-neg_mean);}
 const double daily=r.size()>1?std::sqrt(varsum/(n-1)):0,vol=daily*std::sqrt(252.0),dvol=neg>1?std::sqrt(down/(neg-1))*std::sqrt(252.0):0;
 const double ann=std::pow(capital,252.0/n)-1,popvar=varsum/n;
 const double skew=r.size()<=2?0:(popvar==0?std::numeric_limits<double>::quiet_NaN():(m3/n)/std::pow(popvar,1.5));
 const double kurt=r.size()<=3?0:(popvar==0?std::numeric_limits<double>::quiet_NaN():(m4/n)/(popvar*popvar)-3);
 const double omega=losses>0?gains/losses:std::numeric_limits<double>::infinity();
 std::sort(sorted.begin(),sorted.end());double q=.05*(n-1);auto lo=static_cast<std::size_t>(q);double value=sorted[lo]+(sorted[static_cast<std::size_t>(std::ceil(q))]-sorted[lo])*(q-lo);
 double tail=0;int count=0;for(double x:r)if(x<=value){tail+=x;++count;}
 return {{"sharpe",vol>0?ann/vol:0},{"sortino",dvol>0?ann/dvol:0},{"calmar",mdd!=0?ann/std::abs(mdd):0},{"ann_return",ann},{"total_return",capital-1},{"hit_ratio",hits/n},{"ann_vol",vol},{"max_drawdown",mdd},{"mdd_vol",vol>0?std::abs(mdd)/vol:0},{"var",value},{"cvar",count?tail/count:value},{"worst",sorted.front()},{"n",n},{"omega",omega},{"skew",skew},{"kurtosis",kurt},{"best",sorted.back()},{"mean_daily",mean},{"vol_daily",daily}};
}
PortfolioOptimizationResult optimize_portfolio(const std::vector<std::vector<double>>&r,const std::string&metric,const std::string&direction,const std::string&algorithm,std::uint64_t seed,std::size_t iterations){
 if(r.empty()||r.front().empty())throw std::invalid_argument("returns matrix cannot be empty");
 const auto n=r.front().size();
 for(const auto&row:r){if(row.size()!=n)throw std::invalid_argument("returns matrix must be rectangular");for(double x:row)if(!std::isfinite(x)||x<=-1)throw std::invalid_argument("invalid return");}
 if(std::find(metric_ids.begin(),metric_ids.end(),metric)==metric_ids.end())throw std::invalid_argument("unknown metric");
 if(direction!="higher"&&direction!="lower")throw std::invalid_argument("invalid direction");
 if(algorithm!="equal_weight"&&algorithm!="random_search"&&algorithm!="min_variance"&&algorithm!="max_sharpe")throw std::invalid_argument("unsupported algorithm");
 if(iterations>1000000)throw std::invalid_argument("iteration limit exceeded");
 PortfolioOptimizationResult out;out.weights.assign(n,1.0/n);out.metrics=portfolio_metrics(combine(r,out.weights));out.evaluations=1;double best=out.metrics.at(metric);out.history.push_back({1,best});
 auto consider=[&](std::vector<double>w){auto m=portfolio_metrics(combine(r,w));++out.evaluations;double v=m.at(metric);if(better(v,best,direction)){best=v;out.weights=std::move(w);out.metrics=std::move(m);out.history.push_back({out.evaluations,v});}};
 if(algorithm=="random_search"){std::mt19937_64 gen(seed);for(std::size_t i=0;i<iterations;++i)consider(random_weights(gen,n));}
 else if(algorithm=="min_variance"||algorithm=="max_sharpe")consider(project_portfolio_simplex(analytic(r,algorithm)));
 return out;
}
}
