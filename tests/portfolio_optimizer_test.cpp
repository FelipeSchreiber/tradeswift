#include "../cpp/portfolio_optimizer.hpp"
#include "../cpp/legacy_numpy_random.hpp"
#include "../third_party/nlohmann/json.hpp"
#include <fstream>
#include <cassert>
#include <cmath>
#include <iostream>
static void differential_evolution_reference() {
    nlohmann::json cases;
    std::ifstream("tests/fixtures/differential-evolution.json") >> cases;
    assert(cases.size() == 6);
    for (const auto& test : cases) {
        tradeswift::LegacyNumpyRandom rng(43);
        std::vector<std::vector<double>> data(60, std::vector<double>(test["assets"].get<int>()));
        for (auto& row : data)
            for (auto& value : row) value = .0005 + .01 * rng.normal();
        auto result = tradeswift::optimize_portfolio(data, test["metric"], test["direction"],
            "differential_evolution", test["seed"]);
        assert(result.evaluations == test["n_eval"]);
        assert(result.history.size() == test["history"].size());
        for (std::size_t i = 0; i < result.weights.size(); ++i)
            assert(std::abs(result.weights[i] - test["weights"][i].get<double>()) <= 1e-6);
        for (std::size_t i = 0; i < result.history.size(); ++i) {
            const auto& expected = test["history"][i];
            assert(result.history[i].first == expected["n"]);
            assert(std::abs(result.history[i].second - expected["value"].get<double>()) <= 1e-9);
        }
    }
}

static void slsqp_reference() {
    nlohmann::json cases;
    std::ifstream("tests/fixtures/slsqp.json") >> cases;
    assert(cases.size() == 16);
    for (const auto& test : cases) {
        tradeswift::LegacyNumpyRandom rng(43);
        std::vector<std::vector<double>> data(60, std::vector<double>(test["assets"].get<int>()));
        for (auto& row : data)
            for (auto& value : row) value = .0005 + .01 * rng.normal();
        auto result = tradeswift::optimize_portfolio(data, test["metric"], test["direction"],
            "slsqp", test["seed"]);
        assert(result.evaluations == test["n_eval"]);
        for (std::size_t i = 0; i < result.weights.size(); ++i)
            assert(std::abs(result.weights[i] - test["weights"][i].get<double>()) <= 1e-5);
        const auto& history = test["history"];
        double actual = 0, expected = 0;
        for (std::size_t i = 1, k = 0, l = 0; i <= result.evaluations; ++i) {
            if (k < result.history.size() && result.history[k].first == i)
                actual = result.history[k++].second;
            if (l < history.size() && history[l]["n"] == i)
                expected = history[l++]["value"];
            assert(std::abs(actual - expected) <= 1e-5);
        }
        assert(std::abs(actual - expected) <= 1e-9);
    }
}

int main(){
 slsqp_reference();
 differential_evolution_reference();
 auto w=tradeswift::project_portfolio_simplex({-.2,.4,1.1});
 assert(std::abs(w[0])<1e-12&&std::abs(w[1]-.15)<1e-12&&std::abs(w[2]-.85)<1e-12);
 std::vector<std::vector<double>> r={{.01,.02},{-.01,.01},{.02,-.01},{0,.03}};
 auto a=tradeswift::optimize_portfolio(r,"ann_return","higher","random_search",42,50);
 auto b=tradeswift::optimize_portfolio(r,"ann_return","higher","random_search",42,50);
 assert(a.weights==b.weights&&a.evaluations==50);
 assert(std::abs(a.weights[0]+a.weights[1]-1)<1e-12);
 const auto numpy_search=tradeswift::optimize_portfolio(r,"sharpe","higher","random_search",42,50);
 assert(std::abs(numpy_search.weights[0]-.04440664761639673)<1e-12&&std::abs(numpy_search.weights[1]-.9555933523836033)<1e-12);
 assert(std::abs(numpy_search.metrics.at("sharpe")-76.93168700663112)<1e-10&&numpy_search.evaluations==50);
 auto baseline=tradeswift::optimize_portfolio(r,"sharpe","higher","equal_weight");
 assert(baseline.evaluations==1&&std::abs(baseline.weights[0]-.5)<1e-12);
 const std::vector<std::vector<double>> analytical_returns={{.01,.03},{-.02,.01},{.04,-.01},{0,.02},{-.01,.04},{.02,0}};
 const auto min_variance=tradeswift::optimize_portfolio(analytical_returns,"sharpe","higher","min_variance");
 assert(std::abs(min_variance.weights[0]-.4563591022443891)<1e-12&&std::abs(min_variance.weights[1]-.543640897755611)<1e-12);
 const auto max_sharpe=tradeswift::optimize_portfolio(analytical_returns,"sharpe","higher","max_sharpe");
 assert(std::abs(max_sharpe.weights[0]-.41648106904231624)<1e-12&&std::abs(max_sharpe.weights[1]-.5835189309576838)<1e-12);
 auto singular = analytical_returns;
 for (auto& row : singular) {
     row.push_back(row[1]);
     row.push_back(0);
 }
 const auto mv = tradeswift::optimize_portfolio(singular,"sharpe","higher","min_variance");
 const auto ms = tradeswift::optimize_portfolio(singular,"sharpe","higher","max_sharpe");
 const double expected_mv[] = {.4563591022443891,.2718204488778055,.2718204488778054,0};
 const double expected_ms[] = {.41648106904231635,.29175946547884185,.2917594654788418,0};
 for (std::size_t i = 0; i < 4; ++i) {
     assert(std::abs(mv.weights[i] - expected_mv[i]) <= 1e-12);
     assert(std::abs(ms.weights[i] - expected_ms[i]) <= 1e-12);
 }
 const auto metrics=tradeswift::portfolio_metrics({.1,-.1,.2,-.2});
 assert(metrics.at("n")==4&&std::abs(metrics.at("best")-.2)<1e-12);
 assert(std::abs(metrics.at("worst")+.2)<1e-12&&std::abs(metrics.at("mean_daily"))<1e-12);
 assert(std::abs(metrics.at("vol_daily")-std::sqrt(.1/3))<1e-12);
 assert(std::abs(metrics.at("omega")-1)<1e-12&&std::abs(metrics.at("skew"))<1e-12);
 assert(std::abs(metrics.at("kurtosis")+1.64)<1e-12);
 bool rejected=false;try{tradeswift::optimize_portfolio(r,"sharpe","higher","unknown");}catch(const std::invalid_argument&){rejected=true;}assert(rejected);
 for(const auto& algorithm:std::vector<std::string>{"slsqp","differential_evolution"}){auto optimized=tradeswift::optimize_portfolio(r,"ann_return","higher",algorithm,42,50);auto repeat=tradeswift::optimize_portfolio(r,"ann_return","higher",algorithm,42,50);assert(optimized.evaluations>1&&optimized.evaluations==repeat.evaluations&&optimized.weights==repeat.weights);double sum=0;for(double weight:optimized.weights){assert(weight>=0);sum+=weight;}assert(std::abs(sum-1)<1e-10);}
 const auto risk=tradeswift::calculate_risk_budget_weights({{1,0},{0,4}},{.5,.5});
 assert(std::abs(risk[0]-.6665816473860343)<1e-7&&std::abs(risk[1]-.33341835261396563)<1e-7);
 const auto unequal = tradeswift::calculate_risk_budget_weights({{1,.2,.1},{.2,2,.2},{.1,.2,3}}, {.2,.3,.5});
 const double target[] = {.34850299747817803,.307955380115852,.3435416224059701};
 for (std::size_t i = 0; i < 3; ++i) assert(std::abs(unequal[i]-target[i]) < 1e-7);
 const auto parity = tradeswift::risk_parity_weights({{1,0},{0,4}});
 assert(std::abs(parity[0]-2.0/3)<1e-7&&std::abs(parity[1]-1.0/3)<1e-7);
 bool empty_budget_rejected=false;try{tradeswift::calculate_risk_budget_weights({{1}},{});}catch(const std::invalid_argument&){empty_budget_rejected=true;}assert(empty_budget_rejected);
 std::cout<<"Portfolio optimizer tests passed\n";
}
