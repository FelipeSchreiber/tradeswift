#include "strategy_allocation.hpp"
#include "strategy_simulation.hpp"
namespace tradeswift {
std::vector<Strategy> simulate_allocation_strategies(std::uint64_t seed, int periods) {
    std::vector<Strategy> strategies;
    for (const auto& spec : simulate_strategies(periods, .12, .18, seed)) {
        const std::string name = spec.at("name"), model = spec.at("model");
        std::vector<StrategyJson> data;
        for (const auto& point : spec.at("returns"))
            data.push_back({{"date", point.at("date").get<std::string>() + "T00:00:00"},
                            {"returns", point.at("return").get<double>()}});
        StrategyJson metadata = spec.at("params"), params = metadata;
        metadata["model"] = model;
        params["id"] = spec.at("id").get<std::string>();
        params["seed"] = seed;
        strategies.push_back({name, "SIMULATED", model, Portfolio(name, std::move(data), metadata),
                              params, std::nullopt});
    }
    return strategies;
}
}
