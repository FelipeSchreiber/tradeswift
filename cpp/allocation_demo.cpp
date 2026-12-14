#include "strategy_allocation.hpp"
#include "strategy_simulation.hpp"
#include <algorithm>
#include <iomanip>
#include <iostream>
#include <numeric>
#include <stdexcept>

int main(int argc, char** argv) {
    using namespace tradeswift;
    try {
        if (argc > 3) throw std::invalid_argument("Usage: allocation-demo [seed [periods]]");
        const auto seed = argc > 1 ? std::stoull(argv[1]) : 7;
        int periods = argc > 2 ? std::stoi(argv[2]) : 756;
        if (periods < 2 || (argc > 1 && argv[1][0] == '-')) throw std::invalid_argument("Invalid seed or periods");
        const auto strategies = simulate_allocation_strategies(seed, periods);
        const auto matrix = strategy_returns_matrix(strategies);
        const std::string labels[] = {"equal_weight (1/N)", "markowitz", "risk_parity"};
        const NamedWeights allocations[] = {equal_weight(strategies), markowitz(strategies), risk_parity(strategies)};
        std::cout << std::fixed << std::setprecision(4)
                  << "Pesos por estrategia (colunas = alocadores):\n\n"
                  << std::string(29, ' ') << labels[0] << "  " << labels[1] << "  " << labels[2] << '\n';
        for (std::size_t i = 0; i < strategies.size(); ++i) {
            const auto& name = strategies[i].name;
            auto width = std::count_if(name.begin(), name.end(), [](unsigned char ch) { return (ch & 192) != 128; });
            std::cout << name << std::setw(47-width) << allocations[0][i].second
                      << std::setw(11) << allocations[1][i].second << std::setw(13) << allocations[2][i].second << '\n';
        }
        for (bool minimum : {false, true}) {
            std::cout << (minimum ? "\nMinimo peso (deve ser >= 0, sem short):\n" : "\nSoma dos pesos (deve ser 1):\n");
            for (int k = 0; k < 3; ++k) {
                double value = minimum ? 1 : 0;
                for (const auto& item : allocations[k]) value = minimum ? std::min(value, item.second) : value + item.second;
                std::cout << std::left << std::setw(21) << labels[k] << std::right << value << '\n';
            }
        }
        std::cout << "\nMetricas anualizadas da carteira combinada:\n\n"
                  << std::string(20, ' ') << "ret_anual  vol_anual  sharpe\n";
        for (int k = 0; k < 3; ++k) {
            const auto metrics = allocation_portfolio_metrics(matrix, allocations[k]);
            std::cout << std::left << std::setw(18) << labels[k] << std::right
                      << std::setw(11) << metrics.at("ret_anual") << std::setw(11) << metrics.at("vol_anual")
                      << std::setw(8) << metrics.at("sharpe") << '\n';
        }
    } catch (const std::exception& e) {
        std::cerr << e.what() << '\n';
        return 2;
    }
}
