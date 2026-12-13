#include "backtest_engine.hpp"

#include <cmath>
#include <optional>
#include <unordered_map>

namespace tradeswift::backtest {

std::vector<BacktestPoint> run(const std::vector<PricePoint>& prices,
                               const std::vector<SignalPoint>& signals) {
  std::unordered_map<std::string, double> signal_by_date;
  for (const auto& point : signals) signal_by_date[point.date] = point.signal;

  std::vector<BacktestPoint> result;
  std::optional<double> previous_close, previous_signal;
  double equity = 1.0;
  for (const auto& price : prices) {
    const auto effective_close = std::isfinite(price.close)
                                     ? std::optional<double>(price.close) : previous_close;
    std::optional<double> market_return;
    if (previous_close && effective_close)
      market_return = *effective_close / *previous_close - 1.0;
    const auto signal = signal_by_date.find(price.date);
    if (market_return && !std::isnan(*market_return) && previous_signal && !std::isnan(*previous_signal)) {
      const double strategy_return = *market_return * *previous_signal;
      if (!std::isnan(strategy_return)) {
        equity *= 1.0 + strategy_return;
        result.push_back({price.date, price.close, *previous_signal, *market_return, strategy_return,
                          equity, signal != signal_by_date.end(),
                          signal == signal_by_date.end() ? 0.0 : signal->second});
      }
    }
    previous_close = effective_close;
    previous_signal = signal == signal_by_date.end() ? std::nullopt
                                                      : std::optional<double>(signal->second);
  }
  return result;
}

std::vector<BacktestPoint> run_joined(const std::vector<JoinedPoint>& rows) {
  std::vector<BacktestPoint> result;
  std::optional<double> previous_close, previous_signal;
  double equity = 1.0;
  for (const auto& row : rows) {
    const auto close = std::isfinite(row.close) ? std::optional<double>(row.close) : previous_close;
    std::optional<double> market_return;
    if (previous_close && close) market_return = *close / *previous_close - 1.0;
    if (market_return && !std::isnan(*market_return) && previous_signal && !std::isnan(*previous_signal)) {
      const double strategy_return = *market_return * *previous_signal;
      if (!std::isnan(strategy_return)) {
        equity *= 1.0 + strategy_return;
        result.push_back({row.date, row.close, *previous_signal, *market_return, strategy_return,
                          equity, row.has_signal, row.signal});
      }
    }
    previous_close = close;
    previous_signal = row.has_signal ? std::optional<double>(row.signal) : std::nullopt;
  }
  return result;
}

nlohmann::json plot_results(const std::vector<BacktestPoint>& rows,
                            const std::string& graph_title, bool shaded_area) {
  nlohmann::json dates = nlohmann::json::array(), closes = nlohmann::json::array();
  nlohmann::json equity = nlohmann::json::array(), shapes = nlohmann::json::array();
  for (const auto& row : rows) {
    dates.push_back(row.date + "T00:00:00.000000000");
    closes.push_back(row.close);
    equity.push_back(row.cumulative_return);
  }
  auto shape = [](const std::string& start, const std::string& end,
                  const std::string& color, double opacity) {
    return nlohmann::json{{"type", "rect"}, {"xref", "x"}, {"yref", "y domain"},
        {"x0", start + " 00:00:00"}, {"x1", end + " 00:00:00"}, {"y0", 0}, {"y1", 1}, {"fillcolor", color},
        {"opacity", opacity}, {"layer", "below"}, {"line", {{"width", 0}}}};
  };
  if (shaded_area) {
    std::optional<std::string> start;
    for (std::size_t i = 0; i < rows.size(); ++i) {
      const auto& row = rows[i];
      if (row.has_signal && (row.signal == 1.0 || row.signal == -1.0)) {
        if (!start) start = row.date;
        const bool last = i + 1 == rows.size();
        const auto& next = last ? row : rows[i + 1];
        if (last || !next.has_signal || next.signal == 0.0 || next.signal != row.signal) {
          shapes.push_back(shape(*start, last ? row.date : next.date,
                                 row.signal == 1.0 ? "green" : "red", last ? 0.5 : 0.8));
          start.reset();
        }
      } else if (start) {
        const auto& previous = rows[i - 1];
        shapes.push_back(shape(*start, row.date,
                               previous.has_signal && previous.signal == 1.0 ? "green" : "red", 0.8));
        start.reset();
      }
    }
  }
  const nlohmann::json annotations = nlohmann::json::array({
      {{"font", {{"size", 16}}}, {"showarrow", false}, {"text", "C"}, {"x", 0.5},
       {"xanchor", "center"}, {"xref", "paper"}, {"y", 1.0}, {"yanchor", "bottom"}, {"yref", "paper"}},
      {{"font", {{"size", 16}}}, {"showarrow", false}, {"text", "strategy equity curve"}, {"x", 0.5},
       {"xanchor", "center"}, {"xref", "paper"}, {"y", 0.45}, {"yanchor", "bottom"}, {"yref", "paper"}}});
  return {{"data", nlohmann::json::array({
      {{"type", "scatter"}, {"mode", "lines"}, {"name", "C"}, {"x", dates}, {"y", closes}, {"xaxis", "x"}, {"yaxis", "y"}},
      {{"type", "scatter"}, {"mode", "lines"}, {"name", "strategy equity curve"}, {"x", dates}, {"y", equity}, {"xaxis", "x2"}, {"yaxis", "y2"}}})},
      {"layout", {{"title", {{"text", graph_title}}}, {"height", 600},
          {"xaxis", {{"anchor", "y"}, {"domain", {0.0, 1.0}}, {"matches", "x2"},
                     {"showticklabels", false}, {"title", {{"text", "date"}}}}},
          {"yaxis", {{"anchor", "x"}, {"domain", {0.55, 1.0}}, {"title", {{"text", "C"}}}, {"showgrid", false}}},
          {"xaxis2", {{"anchor", "y2"}, {"domain", {0.0, 1.0}}, {"title", {{"text", "date"}}}, {"showgrid", false}}},
          {"yaxis2", {{"anchor", "x2"}, {"domain", {0.0, 0.45}}, {"title", {{"text", "cumulative Return"}}}, {"showgrid", false}}},
          {"annotations", annotations}, {"shapes", shapes}}}};
}

}  // namespace tradeswift::backtest
