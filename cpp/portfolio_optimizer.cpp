#include "portfolio_optimizer.hpp"
#include "numpy_random.hpp"
#include <algorithm>
#include <cmath>
#include <numeric>
#include <limits>
#include "differential_evolution.hpp"
#include <stdexcept>
#include <set>

namespace tradeswift {
namespace {
const std::vector<std::string> metric_ids={"sharpe","sortino","calmar","ann_return","total_return","hit_ratio","ann_vol","max_drawdown","mdd_vol","var","cvar","worst"};
bool better(double a,double b,const std::string& d){return d=="higher"?a>b:a<b;}
std::vector<double> combine(const std::vector<std::vector<double>>& r,const std::vector<double>& w){
 std::vector<double> p(r.size(),0);
 for(std::size_t i=0;i<r.size();++i)for(std::size_t j=0;j<w.size();++j)p[i]+=r[i][j]*w[j];
 return p;
}
std::vector<double> random_weights(NumpyRandom& rng,std::size_t n){
 std::vector<double>w(n);double s=0;
 for(auto&x:w){x=rng.standard_exponential();s+=x;}for(auto&x:w)x/=s;return w;
}
std::vector<double> softmax(const std::vector<double>& logits){const auto maximum=*std::max_element(logits.begin(),logits.end());std::vector<double>w(logits.size());double sum=0;for(std::size_t i=0;i<w.size();++i){w[i]=std::exp(logits[i]-maximum);sum+=w[i];}for(auto&x:w)x/=sum;return w;}
std::vector<double> solve(std::vector<std::vector<double>> a){
 const auto n=a.size();
 for(std::size_t p=0;p<n;++p){std::size_t pivot=p;for(std::size_t i=p+1;i<n;++i)if(std::abs(a[i][p])>std::abs(a[pivot][p]))pivot=i;
 std::swap(a[p],a[pivot]);if(std::abs(a[p][p])<1e-14)throw std::invalid_argument("singular covariance matrix");
 double d=a[p][p];for(std::size_t j=p;j<=n;++j)a[p][j]/=d;
 for(std::size_t i=0;i<n;++i)if(i!=p){double f=a[i][p];for(std::size_t j=p;j<=n;++j)a[i][j]-=f*a[p][j];}}
 std::vector<double>x(n);for(std::size_t i=0;i<n;++i)x[i]=a[i][n];return x;
}
// Cyclic Jacobi diagonalization of the symmetric sample covariance.
// Apply the Moore-Penrose inverse to the RHS without constructing the inverse.
std::vector<double> analytic(const std::vector<std::vector<double>>& r, const std::string& algorithm) {
    const auto n = r.front().size();
    std::vector<double> rhs(n), result(n);
    std::vector<std::vector<double>> a(n, std::vector<double>(n)), v = a;
    for (const auto& row : r)
        for (std::size_t j = 0; j < n; ++j) rhs[j] += row[j];
    for (auto& x : rhs) x /= r.size();
    for (const auto& row : r)
        for (std::size_t i = 0; i < n; ++i)
            for (std::size_t j = i; j < n; ++j)
                a[i][j] += (row[i] - rhs[i]) * (row[j] - rhs[j]);
    for (std::size_t i = 0; i < n; ++i) {
        v[i][i] = 1;
        for (std::size_t j = i; j < n; ++j)
            a[j][i] = a[i][j] = a[i][j] / std::max<std::size_t>(1, r.size() - 1);
    }
    if (algorithm == "min_variance") std::fill(rhs.begin(), rhs.end(), 1.);
    for (int sweep = 0; sweep < 64; ++sweep) {
        bool changed = false;
        for (std::size_t p = 0; p < n; ++p) for (std::size_t q = p + 1; q < n; ++q) {
            const double off = a[p][q];
            if (std::abs(off) <= std::numeric_limits<double>::epsilon() *
                std::max(std::abs(a[p][p]), std::abs(a[q][q]))) continue;
            changed = true;
            double tau = (a[q][q] - a[p][p]) / (2 * off);
            double t = std::copysign(1., tau) / (std::abs(tau) + std::hypot(1., tau));
            double c = 1 / std::sqrt(1 + t*t), s = t*c;
            a[p][p] -= t * off;
            a[q][q] += t * off;
            a[p][q] = a[q][p] = 0;
            for (std::size_t i = 0; i < n; ++i) {
                if (i != p && i != q) {
                    double x = a[i][p], y = a[i][q];
                    a[p][i] = a[i][p] = c*x - s*y;
                    a[q][i] = a[i][q] = s*x + c*y;
                }
                double x = v[i][p], y = v[i][q];
                v[i][p] = c*x - s*y;
                v[i][q] = s*x + c*y;
            }
        }
        if (!changed) break;
    }
    double largest = 0;
    for (std::size_t i = 0; i < n; ++i) largest = std::max(largest, std::abs(a[i][i]));
    for (std::size_t k = 0; k < n; ++k) {
        if (std::abs(a[k][k]) <= 1e-15 * largest) continue;
        double projection = 0;
        for (std::size_t i = 0; i < n; ++i) projection += v[i][k] * rhs[i];
        for (std::size_t i = 0; i < n; ++i) result[i] += v[i][k] * (projection / a[k][k]);
    }
    return result;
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
std::vector<double> solve_system(const std::vector<std::vector<double>>& matrix,const std::vector<double>& rhs){const auto n=rhs.size();std::vector<std::vector<double>> augmented(n,std::vector<double>(n+1));for(std::size_t i=0;i<n;++i){std::copy(matrix[i].begin(),matrix[i].end(),augmented[i].begin());augmented[i][n]=rhs[i];}return solve(std::move(augmented));}
template<class Evaluate>void sqp_search(std::vector<double> w,Evaluate evaluate,std::size_t max_iterations){
 const auto n=w.size();std::vector<std::vector<double>> hessian(n,std::vector<double>(n));for(std::size_t i=0;i<n;++i)hessian[i][i]=1;
 double value=evaluate(w);
 for(std::size_t iteration=0;iteration<max_iterations;++iteration){
   std::vector<double> gradient(n);for(std::size_t j=0;j<n;++j){auto shifted=w;shifted[j]+=1e-6;gradient[j]=(evaluate(project_portfolio_simplex(shifted))-value)/1e-6;}
   std::vector<double> inverse_gradient,inverse_ones;try{inverse_gradient=solve_system(hessian,gradient);inverse_ones=solve_system(hessian,std::vector<double>(n,1));}catch(...){break;}
   double numerator=0,denominator=0;for(std::size_t i=0;i<n;++i){numerator+=inverse_gradient[i];denominator+=inverse_ones[i];}if(std::abs(denominator)<1e-14)break;
   const double multiplier=-numerator/denominator;std::vector<double> direction(n);double norm=0;for(std::size_t i=0;i<n;++i){direction[i]=-inverse_gradient[i]-multiplier*inverse_ones[i];norm=std::max(norm,std::abs(direction[i]));}if(norm<1e-10)break;
   bool accepted=false;double step=1;std::vector<double> next;double next_value=value;
   for(int backtrack=0;backtrack<32;++backtrack,step*=.5){std::vector<double> trial(n);for(std::size_t i=0;i<n;++i)trial[i]=w[i]+step*direction[i];trial=project_portfolio_simplex(trial);const double candidate=evaluate(trial);if(candidate<value-1e-12){next=std::move(trial);next_value=candidate;accepted=true;break;}}
   if(!accepted)break;
   std::vector<double> next_gradient(n);for(std::size_t j=0;j<n;++j){auto shifted=next;shifted[j]+=1e-6;next_gradient[j]=(evaluate(project_portfolio_simplex(shifted))-next_value)/1e-6;}
   std::vector<double> s(n),y(n),bs(n);double sy=0,sbs=0;for(std::size_t i=0;i<n;++i){s[i]=next[i]-w[i];y[i]=next_gradient[i]-gradient[i];for(std::size_t j=0;j<n;++j)bs[i]+=hessian[i][j]*s[j];sy+=s[i]*y[i];sbs+=s[i]*bs[i];}
   if(sy>1e-12&&sbs>1e-12)for(std::size_t i=0;i<n;++i)for(std::size_t j=0;j<n;++j)hessian[i][j]+=y[i]*y[j]/sy-bs[i]*bs[j]/sbs;
   w=std::move(next);value=next_value;
 }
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
 if(algorithm!="equal_weight"&&algorithm!="random_search"&&algorithm!="min_variance"&&algorithm!="max_sharpe"&&algorithm!="slsqp"&&algorithm!="differential_evolution")throw std::invalid_argument("unsupported algorithm");
 if(iterations>1000000)throw std::invalid_argument("iteration limit exceeded");
 PortfolioOptimizationResult out;out.weights.assign(n,1.0/n);out.evaluations=0;double best=0;bool has_best=false;
 auto evaluate=[&](const std::vector<double>&w){auto m=portfolio_metrics(combine(r,w));++out.evaluations;const double v=m.at(metric);if(!has_best||better(v,best,direction)){has_best=true;best=v;out.weights=w;out.metrics=std::move(m);out.history.push_back({out.evaluations,v});}return direction=="higher"?-v:v;};
 NumpyRandom numpy_rng(seed);
 if(algorithm=="equal_weight"){evaluate(out.weights);}
 else if(algorithm=="random_search"){for(std::size_t i=0;i<iterations;++i)evaluate(random_weights(numpy_rng,n));}
 else if(algorithm=="min_variance"||algorithm=="max_sharpe"){
   auto weights=analytic(r,algorithm);const double sum=std::accumulate(weights.begin(),weights.end(),0.0);
   if(std::abs(sum)>1e-12)for(auto&weight:weights)weight/=sum;
   else std::fill(weights.begin(),weights.end(),1.0/static_cast<double>(weights.size()));
   evaluate(project_portfolio_simplex(weights));
 }
 else if(algorithm=="slsqp"){
   const std::size_t restarts=6,maxiter=200;
   for(std::size_t restart=0;restart<restarts;++restart)sqp_search(random_weights(numpy_rng,n),evaluate,maxiter);
 }
 else {
   differential_evolution(n, numpy_rng, [&](const auto& logits) { return evaluate(softmax(logits)); });
 }
 return out;
}
PortfolioOptimizationResult optimize_markowitz(const std::vector<std::vector<double>>& r,
    double risk_free, double l2_regularization, std::size_t max_iterations) {
 if(r.empty()||r.front().empty())throw std::invalid_argument("returns matrix cannot be empty");
 const std::size_t n=r.front().size(),observations=r.size();
 if(!std::isfinite(risk_free)||!std::isfinite(l2_regularization)||l2_regularization<0)throw std::invalid_argument("risk_free and l2_reg must be finite; l2_reg must be non-negative");
 for(const auto&row:r){if(row.size()!=n)throw std::invalid_argument("returns matrix must be rectangular");for(double x:row)if(!std::isfinite(x)||x<=-1)throw std::invalid_argument("invalid return");}
 std::vector<double> mean(n,0);for(const auto&row:r)for(std::size_t j=0;j<n;++j)mean[j]+=row[j]/observations;
 std::vector<std::vector<double>> covariance(n,std::vector<double>(n,0));
 for(const auto&row:r)for(std::size_t i=0;i<n;++i)for(std::size_t j=0;j<n;++j)covariance[i][j]+=(row[i]-mean[i])*(row[j]-mean[j])/std::max<std::size_t>(1,observations-1);
 PortfolioOptimizationResult out;out.weights.assign(n,1.0/n);out.evaluations=0;double best=std::numeric_limits<double>::infinity();bool has_best=false;
 auto objective=[&](const std::vector<double>&w){++out.evaluations;double excess=0,variance=0,concentration=0;for(std::size_t i=0;i<n;++i){excess+=w[i]*(mean[i]-risk_free);concentration+=w[i]*w[i];for(std::size_t j=0;j<n;++j)variance+=w[i]*covariance[i][j]*w[j];}const double volatility=std::sqrt(std::max(0.0,variance+l2_regularization*concentration));const double value=volatility<=1e-12?0:-excess/volatility;if(!has_best||value<best){has_best=true;best=value;out.weights=w;out.metrics=portfolio_metrics(combine(r,w));out.history.push_back({out.evaluations,-value});}return value;};
 sqp_search(out.weights,objective,std::max<std::size_t>(1,max_iterations));
 return out;
}
}
