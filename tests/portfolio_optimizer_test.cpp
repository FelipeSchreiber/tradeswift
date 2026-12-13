#include "../cpp/portfolio_optimizer.hpp"
#include <cassert>
#include <cmath>
#include <iostream>
int main(){
 auto w=tradeswift::project_portfolio_simplex({-.2,.4,1.1});
 assert(std::abs(w[0])<1e-12&&std::abs(w[1]-.15)<1e-12&&std::abs(w[2]-.85)<1e-12);
 std::vector<std::vector<double>> r={{.01,.02},{-.01,.01},{.02,-.01},{0,.03}};
 auto a=tradeswift::optimize_portfolio(r,"ann_return","higher","random_search",42,50);
 auto b=tradeswift::optimize_portfolio(r,"ann_return","higher","random_search",42,50);
 assert(a.weights==b.weights&&a.evaluations==50);
 assert(std::abs(a.weights[0]+a.weights[1]-1)<1e-12);
 auto baseline=tradeswift::optimize_portfolio(r,"sharpe","higher","equal_weight");
 assert(baseline.evaluations==1&&std::abs(baseline.weights[0]-.5)<1e-12);
 const auto metrics=tradeswift::portfolio_metrics({.1,-.1,.2,-.2});
 assert(metrics.at("n")==4&&std::abs(metrics.at("best")-.2)<1e-12);
 assert(std::abs(metrics.at("worst")+.2)<1e-12&&std::abs(metrics.at("mean_daily"))<1e-12);
 assert(std::abs(metrics.at("vol_daily")-std::sqrt(.1/3))<1e-12);
 assert(std::abs(metrics.at("omega")-1)<1e-12&&std::abs(metrics.at("skew"))<1e-12);
 assert(std::abs(metrics.at("kurtosis")+1.64)<1e-12);
 bool rejected=false;try{tradeswift::optimize_portfolio(r,"sharpe","higher","unknown");}catch(const std::invalid_argument&){rejected=true;}assert(rejected);
 for(const auto& algorithm:std::vector<std::string>{"slsqp","differential_evolution"}){auto optimized=tradeswift::optimize_portfolio(r,"ann_return","higher",algorithm,42,50);auto repeat=tradeswift::optimize_portfolio(r,"ann_return","higher",algorithm,42,50);assert(optimized.evaluations>1&&optimized.evaluations==repeat.evaluations&&optimized.weights==repeat.weights);double sum=0;for(double weight:optimized.weights){assert(weight>=0);sum+=weight;}assert(std::abs(sum-1)<1e-10);}
 const auto risk=tradeswift::calculate_risk_budget_weights({{1,0},{0,4}},{.5,.5});
 assert(std::abs(risk[0]-2.0/3)<1e-7&&std::abs(risk[1]-1.0/3)<1e-7);
 bool empty_budget_rejected=false;try{tradeswift::calculate_risk_budget_weights({{1}},{});}catch(const std::invalid_argument&){empty_budget_rejected=true;}assert(empty_budget_rejected);
 std::cout<<"Portfolio optimizer tests passed\n";
}
