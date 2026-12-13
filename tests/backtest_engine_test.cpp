#include "../cpp/backtest_engine.hpp"

#include <cmath>
#include <fstream>
#include <stdexcept>

int main() {
  const auto result = tradeswift::backtest::run(
      {{"2025-01-01", 100}, {"2025-01-02", 110}, {"2025-01-03", 99}},
      {{"2025-01-01", 1}, {"2025-01-02", -1}, {"2025-01-03", 0}});
  if (result.size() != 2 || result[0].date != "2025-01-02" ||
      result[0].position != 1 || std::abs(result[0].strategy_return - .1) > 1e-14 ||
      std::abs(result[0].cumulative_return - 1.1) > 1e-14 || result[1].position != -1 ||
      std::abs(result[1].strategy_return - .1) > 1e-14 ||
      std::abs(result[1].cumulative_return - 1.21) > 1e-14)
    throw std::runtime_error("backtest signal lag or compounding differs");

  const auto missing_close = tradeswift::backtest::run(
      {{"2025-01-01", 100}, {"2025-01-02", 110},
       {"2025-01-03", NAN}, {"2025-01-04", 121}},
      {{"2025-01-01", 1}, {"2025-01-02", 0}, {"2025-01-03", 1}});
  if (missing_close.size() != 3 || missing_close[1].market_return != 0 ||
      !std::isnan(missing_close[1].close) ||
      std::abs(missing_close[2].cumulative_return - 1.21) > 1e-14)
    throw std::runtime_error("backtest missing-close behavior differs");

  const auto chart_rows = tradeswift::backtest::run(
      {{"2025-01-01", 100}, {"2025-01-02", 105}, {"2025-01-03", 110},
       {"2025-01-04", 105}, {"2025-01-05", 100}, {"2025-01-06", 105}},
      {{"2025-01-01", 1}, {"2025-01-02", 1}, {"2025-01-03", 0},
       {"2025-01-04", -1}, {"2025-01-05", -1}, {"2025-01-06", -1}});
  const auto figure = tradeswift::backtest::plot_results(chart_rows, "fixture", true);
  std::ifstream fixture("tests/fixtures/backtest-chart-reference.json");
  if (!fixture) throw std::runtime_error("missing Python Plotly backtest fixture");
  const nlohmann::json expected = nlohmann::json::parse(fixture);
  if (figure != expected) throw std::runtime_error("Plotly-compatible backtest figure differs from Python fixture");
  if (figure["data"].size() != 2 || figure["data"][0]["name"] != "C" ||
      figure["data"][0]["y"].size() != 5 || figure["data"][0]["y"][0] != 105 ||
      std::abs(figure["data"][1]["y"][3].get<double>() - 1.1523809523809525) > 1e-14 ||
      figure["data"][0]["x"][0] != "2025-01-02T00:00:00.000000000")
    throw std::runtime_error("backtest plot traces differ from the Python figure");
  if (figure["layout"]["shapes"].size() != 2 ||
      figure["layout"]["shapes"][0]["x0"] != "2025-01-02 00:00:00" ||
      figure["layout"]["shapes"][0]["x1"] != "2025-01-03 00:00:00" ||
      figure["layout"]["shapes"][0]["fillcolor"] != "green" ||
      figure["layout"]["shapes"][1]["fillcolor"] != "red" ||
      figure["layout"]["shapes"][1]["opacity"] != 0.5)
    throw std::runtime_error("backtest plot position shading differs from the Python figure");
}
