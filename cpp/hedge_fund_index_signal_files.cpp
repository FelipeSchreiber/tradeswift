#include "hedge_fund_index_signal_files.hpp"
#include "csv.hpp"
#include "technical_indicators.hpp"
#include <algorithm>
#include <cctype>
#include <cmath>
#include <fstream>
#include <iomanip>
#include <iterator>
#include <map>
#include <optional>
#include <stdexcept>
#include <string>
#include <vector>

namespace tradeswift::funds {
namespace {
std::string quote(const std::string& value) {
  if (value.find_first_of(",\"\r\n") == std::string::npos) return value;
  std::string result = "\"";
  for (char c : value) { if (c == '"') result += '"'; result += c; }
  return result + '"';
}
std::optional<double> number(const std::string& raw) {
  if (raw.empty() || raw == "NaN" || raw == "nan" || raw == "NA") return std::nullopt;
  std::size_t used = 0;
  try {
    const double value = std::stod(raw, &used);
    while (used < raw.size() && std::isspace(static_cast<unsigned char>(raw[used]))) ++used;
    if (used != raw.size()) throw std::invalid_argument("invalid numeric value: " + raw);
    return value;
  } catch (const std::exception&) { throw std::invalid_argument("invalid numeric value: " + raw); }
}
void ensure_parent(const std::filesystem::path& path) {
  if (!path.parent_path().empty()) std::filesystem::create_directories(path.parent_path());
}
}

std::size_t run_hedge_fund_index_signal_csv(const std::filesystem::path& cdi_csv,
    const std::filesystem::path& index_csv, const std::filesystem::path& raw_output,
    const std::filesystem::path& smoothed_output, std::size_t window) {
  if (!window) throw std::invalid_argument("window must be positive");
  auto read = [](const std::filesystem::path& path) {
    std::ifstream file(path, std::ios::binary);
    if (!file) throw std::runtime_error("cannot read CSV: " + path.string());
    return tradeswift::parse_csv(std::string((std::istreambuf_iterator<char>(file)), {}));
  };
  const auto cdi = read(cdi_csv), index = read(index_csv);
  if (cdi.empty() || index.empty()) throw std::invalid_argument("input CSV is missing its header");
  auto locate = [](const std::vector<std::string>& headers, const std::string& key) {
    const auto it = std::find(headers.begin(), headers.end(), key);
    if (it == headers.end()) throw std::invalid_argument("required CSV column is missing: " + key);
    return static_cast<std::size_t>(it - headers.begin());
  };
  const auto cd = locate(cdi[0], "date"), cs = locate(cdi[0], "signal");
  const auto id = locate(index[0], "date"), ir = locate(index[0], "Returns"), ie = locate(index[0], "EquityCurve");
  std::map<std::string, std::vector<std::optional<double>>> cdi_by_date;
  for (std::size_t i = 1; i < cdi.size(); ++i) {
    if (cdi[i].size() <= std::max(cd, cs)) throw std::invalid_argument("malformed CDI CSV row");
    cdi_by_date[cdi[i][cd]].push_back(number(cdi[i][cs]));
  }
  struct Row { std::string date; std::optional<double> returns, equity, cdi; double signal; };
  std::vector<Row> merged;
  for (std::size_t i = 1; i < index.size(); ++i) {
    if (index[i].size() <= std::max({id, ir, ie})) throw std::invalid_argument("malformed index CSV row");
    const auto found = cdi_by_date.find(index[i][id]);
    if (found == cdi_by_date.end()) continue;
    auto returns = number(index[i][ir]);
    if (returns) *returns *= 100;
    auto equity = number(index[i][ie]);
    for (const auto& cdi_value : found->second) {
      const double signal = cdi_value && returns && *cdi_value > *returns ? -1.0 : 1.0;
      merged.push_back({index[i][id], returns, equity, cdi_value, signal});
    }
  }
  std::vector<double> signals; signals.reserve(merged.size());
  for (const auto& row : merged) signals.push_back(row.signal);
  const auto modes = technical_indicators::moving_mode(signals, window);
  ensure_parent(raw_output); ensure_parent(smoothed_output);
  std::ofstream raw(raw_output, std::ios::binary), smooth(smoothed_output, std::ios::binary);
  if (!raw || !smooth) throw std::runtime_error("cannot write hedge-fund signal output");
  raw << "date,Returns,EquityCurve,cdi_diario,signal\n";
  smooth << "date,Returns,EquityCurve,signal\n";
  raw << std::setprecision(17); smooth << std::setprecision(17);
  for (std::size_t i = 0; i < merged.size(); ++i) {
    const auto& row = merged[i];
    raw << quote(row.date) << ',';
    if (row.returns) raw << *row.returns;
    raw << ','; if (row.equity) raw << *row.equity;
    raw << ','; if (row.cdi) raw << *row.cdi;
    raw << ',' << row.signal << '\n';
    smooth << quote(row.date) << ',';
    if (row.returns) smooth << *row.returns;
    smooth << ','; if (row.equity) smooth << *row.equity;
    smooth << ','; if (std::isfinite(modes[i])) smooth << modes[i];
    smooth << '\n';
  }
  return merged.size();
}
}
