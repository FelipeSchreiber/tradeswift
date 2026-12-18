#include "macd_file_workflow.hpp"
#include "rsi_file_workflow.hpp"
#include "bollinger_file_workflow.hpp"
#include "stochastic_file_workflow.hpp"
#include "cci_file_workflow.hpp"
#include "moving_average_file_workflow.hpp"
#include "adx_file_workflow.hpp"
#include "psar_file_workflow.hpp"
#include "ichimoku_file_workflow.hpp"
#include "indicator_strategies.hpp"
#include "csv_reader.hpp"
#include <cmath>
#include <cstdlib>
#include <algorithm>
#include <fstream>
#include <stdexcept>

namespace tradeswift::indicators {
namespace {
using Path = std::filesystem::path;
struct Indicator {
    std::string id, suffix;
    void (*process)(const Path&, const Path&);
};

const Indicator indicators[] = {
    {"macd", "macd", [](auto& p, auto& out){ process_macd_csv(p, out); }},
    {"adx", "adx", [](auto& p, auto& out){ process_adx_csv(p, out); }},
    {"bb", "bb", [](auto& p, auto& out){ process_bollinger_csv(p, out); }},
    {"cci", "cci", [](auto& p, auto& out){ process_cci_csv(p, out); }},
    {"ichimoku", "ichimoku", [](auto& p, auto& out){ process_ichimoku_csv(p, out); }},
    {"ma_cross", "ma_slow", [](auto& p, auto& out){ process_moving_average_csv(p, out); }},
    {"psar", "psar", [](auto& p, auto& out){ process_psar_csv(p, out); }},
    {"rsi", "rsi", [](auto& p, auto& out){ process_rsi_csv(p, out); }},
    {"stoch", "stoch", [](auto& p, auto& out){ process_stochastic_csv(p, out); }}
};

StrategyJson field(const std::string& column, const std::string& value) {
    if (value.empty() || value == "NaN" || value == "NA") return nullptr;
    if (column == "date") {
        if (value.size() == 10 && value[4] == '-' && value[7] == '-') return value + "T00:00:00";
        return value;
    }
    char* end = nullptr;
    double number = std::strtod(value.c_str(), &end);
    if (end != value.c_str() + value.size()) return value;
    if (!std::isfinite(number)) return nullptr;
    return number;
}

void validate(const std::string& asset, const Path& prices) {
    if (asset.empty() || asset.find_first_not_of("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_-") != std::string::npos)
        throw std::invalid_argument("Invalid asset name");
    if (!std::filesystem::is_regular_file(prices)) throw std::invalid_argument("Missing price file");
}
}

Strategy build_strategy(const std::string& asset, const std::string& indicator,
                        const Path& prices, const Path& output) {
    validate(asset, prices);
    const auto found = std::find_if(std::begin(indicators), std::end(indicators),
        [&](const Indicator& entry) { return entry.id == indicator; });
    if (found == std::end(indicators)) throw std::invalid_argument("Unknown indicator");
    const auto file = output / (asset + "_" + found->suffix + "_signals.csv");
    if (std::filesystem::exists(file)) throw std::invalid_argument("Signal file already exists");
    std::filesystem::create_directories(output);
    found->process(prices, file);
    std::ifstream in(file);
    std::vector<std::string> columns, cells;
    if (!read_csv_record(in, columns)) throw std::runtime_error("Missing signal header");
    std::vector<StrategyJson> signals;
    while (read_csv_record(in, cells)) {
        if (cells.size() != columns.size()) throw std::runtime_error("Invalid signal row");
        auto row = StrategyJson::object();
        for (std::size_t j = 0; j < columns.size(); ++j) row[columns[j]] = field(columns[j], cells[j]);
        signals.push_back(std::move(row));
    }
    const auto name = asset + "_" + indicator;
    Portfolio portfolio(name, compute_returns_from_signal(signals), {{"asset", asset}, {"indicator", indicator}});
    return {name, asset, indicator, std::move(portfolio), StrategyJson::object(), std::move(signals)};
}

std::vector<Strategy> build_all(const std::string& asset, const Path& prices, const Path& output) {
    validate(asset, prices);
    if (!std::filesystem::create_directories(output)) throw std::invalid_argument("Choose a new output directory");
    std::vector<Strategy> strategies;
    for (const auto& item : indicators) {
        auto strategy = build_strategy(asset, item.id, prices, output);
        strategy.save((output / "objetos_portfolio" / (strategy.name + "_strategy.json")).string());
        strategies.push_back(std::move(strategy));
    }
    return strategies;
}
}
