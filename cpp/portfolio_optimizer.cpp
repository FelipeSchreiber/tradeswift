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
using Vec = std::vector<double>;
using Matrix = std::vector<Vec>;

Vec normalize_clip(Vec w) {
    double total = 0;
    for (auto& value : w) total += value = std::max(0., value);
    for (auto& value : w) value = total > 0 ? value / total : 1. / w.size();
    return w;
}

double dot(const Vec& a, const Vec& b) {
    return std::inner_product(a.begin(), a.end(), b.begin(), 0.);
}

// Solve the quadratic step on the current face. The upper bounds follow
// from non-negativity and unit sum. Release a bound if its multiplier is negative.
Vec quadratic_step(const Matrix& h, const Vec& w, const Vec& g, double floor) {
    const auto n = w.size();
    Vec step(n);
    std::vector<bool> active(n, false);
    for (std::size_t pass = 0; pass < 4*n+4; ++pass) {
        std::vector<std::size_t> free;
        for (std::size_t i = 0; i < n; ++i) if (!active[i]) free.push_back(i);
        const auto m = free.size();
        Matrix kkt(m+1, Vec(m+2));
        for (std::size_t i = 0; i < m; ++i) {
            for (std::size_t j = 0; j < m; ++j) kkt[i][j] = h[free[i]][free[j]];
            kkt[i][m] = kkt[m][i] = 1;
            kkt[i][m+1] = -g[free[i]] - dot(h[free[i]], step);
        }
        kkt[m][m+1] = 1 - std::accumulate(w.begin(), w.end(), 0.)
                        - std::accumulate(step.begin(), step.end(), 0.);
        auto delta = solve(std::move(kkt));
        double scale = 1;
        auto hit = n;
        for (std::size_t i = 0; i < m; ++i) {
            auto j = free[i];
            double slack = std::max(0., w[j] + step[j] - floor);
            if (delta[i] * scale < -slack - 1e-14) {
                scale = -slack / delta[i];
                hit = j;
            }
        }
        for (std::size_t i = 0; i < m; ++i) step[free[i]] += scale * delta[i];
        if (hit < n) {
            active[hit] = true;
            step[hit] = floor - w[hit];
            continue;
        }
        double lowest = -1e-12;
        for (std::size_t i = 0; i < n; ++i) if (active[i]) {
            double multiplier = g[i] + dot(h[i], step) + delta[m];
            if (multiplier < lowest) { lowest = multiplier; hit = i; }
        }
        if (hit == n) return step;
        active[hit] = false;
    }
    throw std::invalid_argument("simplex subproblem did not converge");
}

template<class Evaluate>
Vec sqp_search(const Vec& initial, Evaluate evaluate, std::size_t max_iterations,
               double tolerance = 1e-10, double floor = 0) {
    const auto n = initial.size();
    Vec w = initial;
    Matrix h(n, Vec(n));
    for (std::size_t i = 0; i < n; ++i) h[i][i] = 1;
    auto gradient = [&](Vec x, double f) {
        Vec result(n);
        for (std::size_t j = 0; j < n; ++j) {
            constexpr double eps = 0x1p-26;
            const auto original = x[j];
            x[j] += original + eps <= 1 ? eps : -eps;
            result[j] = (evaluate(x) - f) / (x[j] - original);
            x[j] = original;
        }
        return result;
    };
    double value = evaluate(w);
    auto g = gradient(w, value);
    for (std::size_t iter = 0; iter+1 < max_iterations; ++iter) {
        Vec d;
        try { d = quadratic_step(h, w, g, floor); }
        catch (const std::invalid_argument&) { return initial; }
        const auto slope = dot(g, d);
        if (slope >= -tolerance) return w;
        Vec next(n), step(n), y(n), bs(n);
        double candidate = value, alpha = 1;
        for (int line = 0; line <= 10; ++line) {
            for (std::size_t j = 0; j < n; ++j) {
                next[j] = std::clamp(w[j] + alpha*d[j], floor, 1.);
                step[j] = next[j] - w[j];
            }
            candidate = evaluate(next);
            const double change = candidate - value;
            if (change <= .1*alpha*slope) break;
            alpha *= std::max(.1, .5*alpha*slope / (alpha*slope - change));
        }
        if (std::abs(candidate-value) < tolerance || std::sqrt(dot(step,step)) < tolerance)
            return next;
        auto next_g = gradient(next, candidate);
        for (std::size_t i = 0; i < n; ++i) {
            y[i] = next_g[i] - g[i];
            bs[i] = dot(h[i], step);
        }
        double sy = dot(step, y), sbs = dot(step, bs);
        if (sy < .2*sbs) {
            double theta = .8*sbs / (sbs-sy);
            for (std::size_t i = 0; i < n; ++i) y[i] = theta*y[i] + (1-theta)*bs[i];
            sy = .2*sbs;
        }
        if (sy > 0 && sbs > 0)
            for (std::size_t i = 0; i < n; ++i)
                for (std::size_t j = 0; j < n; ++j)
                    h[i][j] += y[i]*y[j]/sy - bs[i]*bs[j]/sbs;
        w = std::move(next);
        g = std::move(next_g);
        value = candidate;
    }
    return initial;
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
 return sqp_search(w, [&](const Vec& x) { return risk_budget_objective(cov, x, budget); }, 100, 1e-6);
}

std::vector<double> risk_parity_weights(const Matrix& cov) {
    if (cov.empty()) throw std::invalid_argument("empty covariance");
    for (const auto& row : cov)
        if (row.size() != cov.size()) throw std::invalid_argument("covariance must be square");
    Vec target(cov.size(), 1. / cov.size());
    return normalize_clip(sqp_search(target, [&](const Vec& x) {
        double variance = 0;
        for (std::size_t i = 0; i < x.size(); ++i) variance += x[i] * dot(cov[i], x);
        return variance <= 1e-18 ? 0. : risk_budget_objective(cov, x, target);
    }, 1000, 1e-14, 1e-6));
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
   for(std::size_t restart=0;restart<restarts;++restart)sqp_search(random_weights(numpy_rng,n),[&](const Vec& x){return evaluate(normalize_clip(x));},maxiter);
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
 const auto initial = out.weights;
 out.weights = normalize_clip(sqp_search(initial, objective, std::max<std::size_t>(1,max_iterations)));
 out.metrics = portfolio_metrics(combine(r, out.weights));
 return out;
}
}
