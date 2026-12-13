#include "strategy_portfolio.hpp"

#include <algorithm>
#include <cmath>
#include <filesystem>
#include <fstream>
#include <set>
#include <stdexcept>

namespace tradeswift {
namespace {
std::optional<double> number_or_null(const StrategyJson& row,
                                     const std::string& column) {
  if (!row.contains(column) || row[column].is_null()) return std::nullopt;
  if (!row[column].is_number())
    throw std::invalid_argument("Column '" + column + "' must contain numeric values");
  return row[column].get<double>();
}

StrategyJson portfolio_json(const Portfolio& portfolio) {
  return {{"name", portfolio.name}, {"data", portfolio.data}, {"metadata", portfolio.metadata}};
}
}

std::vector<StrategyJson> compute_returns_from_signal(
    const std::vector<StrategyJson>& rows, const std::string& price_column,
    const std::string& signal_column) {
  const std::set<std::string> required = {"date", price_column, signal_column};
  std::vector<StrategyJson> output;
  output.reserve(rows.size());
  double position = 0.0;
  std::optional<double> previous_price;
  for (const auto& row : rows) {
    if (!row.is_object()) throw std::invalid_argument("signal data rows must be objects");
    std::set<std::string> missing;
    for (const auto& column : required) if (!row.contains(column)) missing.insert(column);
    if (!missing.empty()) {
      std::string detail;
      for (const auto& column : missing) { if (!detail.empty()) detail += ", "; detail += column; }
      throw std::invalid_argument("Missing columns: [" + detail + "]");
    }
    const auto signal = number_or_null(row, signal_column);
    if (signal && !std::isnan(*signal) && *signal != 0.0) position = *signal;
    auto price = number_or_null(row, price_column);
    if (price && std::isnan(*price)) price.reset();
    const auto effective_price = price ? price : previous_price;
    double daily_return = !previous_price || !effective_price
        ? 0.0 : *effective_price / *previous_price - 1.0;
    if (std::isnan(daily_return)) daily_return = 0.0;
    StrategyJson point = StrategyJson::object();
    point["date"] = row.at("date");
    point["returns"] = position * daily_return;
    output.push_back(std::move(point));
    if (effective_price && !std::isnan(*effective_price)) previous_price = effective_price;
  }
  return output;
}

Portfolio::Portfolio(std::string portfolio_name, std::vector<StrategyJson> portfolio_data,
                     StrategyJson portfolio_metadata)
    : name(std::move(portfolio_name)), data(std::move(portfolio_data)),
      metadata(std::move(portfolio_metadata)) {
  if (metadata.is_null()) metadata = StrategyJson::object();
  for (const auto& row : data) {
    if (!row.is_object() || !row.contains("date") || !row.contains("returns"))
      throw std::invalid_argument("Portfolio.data must contain date and returns columns");
  }
}

std::vector<StrategyJson> Portfolio::cumulative_returns() const {
  std::vector<StrategyJson> result;
  result.reserve(data.size());
  double product = 1.0;
  for (const auto& row : data) {
    if (row["returns"].is_null()) {
      result.emplace_back(nullptr);
      continue;
    }
    if (!row["returns"].is_number()) throw std::invalid_argument("Portfolio returns must be numeric");
    product *= 1.0 + row["returns"].get<double>();
    const double value = product - 1.0;
    result.push_back(std::isfinite(value) ? StrategyJson(value) : StrategyJson(nullptr));
  }
  return result;
}

std::string Strategy::save(const std::string& path) const {
  const std::filesystem::path target = std::filesystem::absolute(path).lexically_normal();
  if (!target.parent_path().empty()) std::filesystem::create_directories(target.parent_path());
  StrategyJson payload = {{"name",name},{"asset",asset},{"indicator",indicator},
      {"portfolio",portfolio_json(portfolio)}, {"params",params},
      {"signals",signals ? StrategyJson(*signals) : StrategyJson(nullptr)}};
  std::ofstream output(target, std::ios::binary);
  if (!output) throw std::runtime_error("cannot write strategy JSON: " + target.string());
  output << payload.dump(2);
  if (!output) throw std::runtime_error("failed writing strategy JSON: " + target.string());
  return path;
}

Strategy Strategy::load(const std::string& path) {
  std::ifstream input(path, std::ios::binary);
  if (!input) throw std::runtime_error("cannot read strategy JSON: " + path);
  StrategyJson payload;
  input >> payload;
  StrategyJson p = payload.at("portfolio");
  Strategy result;
  result.name = payload.at("name").get<std::string>();
  result.asset = payload.at("asset").get<std::string>();
  result.indicator = payload.at("indicator").get<std::string>();
  result.portfolio = Portfolio(p.at("name").get<std::string>(), p.at("data").get<std::vector<StrategyJson>>(),
                               p.value("metadata", StrategyJson::object()));
  result.params = payload.value("params", StrategyJson::object());
  if (payload.contains("signals") && !payload["signals"].is_null())
    result.signals = payload["signals"].get<std::vector<StrategyJson>>();
  return result;
}
}
