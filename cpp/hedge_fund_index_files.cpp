#include "hedge_fund_index_files.hpp"
#include "csv.hpp"
#include <algorithm>
#include <cmath>
#include <fstream>
#include <iterator>
#include <stdexcept>
#include <string>
#include <utility>

namespace tradeswift::funds {
namespace {
std::string csv_quote(const std::string& value) {
  if (value.find_first_of(",\"\r\n") == std::string::npos) return value;
  std::string result = "\"";
  for (char c : value) { if (c == '"') result += '"'; result += c; }
  return result + '"';
}
}

std::vector<EquityPoint> run_hedge_fund_index_csv(const std::filesystem::path& nav_csv,
                                                   const std::filesystem::path& output_csv) {
  std::ifstream input(nav_csv, std::ios::binary);
  if (!input) throw std::runtime_error("cannot read NAV CSV: " + nav_csv.string());
  const std::string content((std::istreambuf_iterator<char>(input)), {});
  const auto rows = tradeswift::parse_csv(content);
  if (rows.empty()) throw std::invalid_argument("NAV CSV must contain CNPJ_FUNDO, DT_COMPTC, and VL_QUOTA columns");
  auto locate = [&](const std::string& name) {
    const auto it = std::find(rows.front().begin(), rows.front().end(), name);
    if (it == rows.front().end()) throw std::invalid_argument("NAV CSV must contain CNPJ_FUNDO, DT_COMPTC, and VL_QUOTA columns");
    return static_cast<std::size_t>(it - rows.front().begin());
  };
  const auto fund = locate("CNPJ_FUNDO"), date = locate("DT_COMPTC"), quota = locate("VL_QUOTA");
  std::vector<NavObservation> observations;
  observations.reserve(rows.size() - 1);
  for (std::size_t i = 1; i < rows.size(); ++i) {
    if (rows[i].size() <= std::max({fund, date, quota})) throw std::invalid_argument("malformed NAV CSV row");
    const auto& raw = rows[i][quota];
    std::optional<double> value;
    if (!raw.empty() && raw != "NaN" && raw != "nan" && raw != "NA" && raw != "") {
      try { value = std::stod(raw); }
      catch (const std::exception&) { throw std::invalid_argument("Invalid VL_QUOTA value: " + raw); }
      if (!std::isfinite(*value)) value.reset();
    }
    observations.push_back({rows[i][fund], rows[i][date], value});
  }
  const auto calculated = calculate_ewma_volatility(std::move(observations), .94);
  const auto equity = generate_equity_curve(create_risk_parity_index(calculated), 100.0);
  if (!output_csv.parent_path().empty()) std::filesystem::create_directories(output_csv.parent_path());
  std::ofstream output(output_csv, std::ios::binary);
  if (!output) throw std::runtime_error("cannot write hedge-fund index CSV: " + output_csv.string());
  output << "date,Returns,EquityCurve\n";
  for (const auto& row : equity)
    output << csv_quote(row.date) << ',' << row.returns << ',' << row.equity_curve << '\n';
  return equity;
}
}
