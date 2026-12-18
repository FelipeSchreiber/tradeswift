#include "ibov_composition.hpp"

#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <map>
#include <regex>
#include <string>
#include <vector>

#include "../third_party/nlohmann/json.hpp"
#include "csv.hpp"
namespace tradeswift {
namespace {
using J = nlohmann::ordered_json;
using Row = std::map<std::string, std::string>;
std::filesystem::path root() {
  const char* p = std::getenv("TRADESWIFT_IBOV_DIR");
  return p && *p ? p : "data_lake/b3/ibov";
}
std::vector<Row> read(const std::filesystem::path& p) {
  std::ifstream f(p, std::ios::binary);
  if (!f) return {};
  std::string content((std::istreambuf_iterator<char>(f)), {});
  auto records = parse_csv(content);
  std::vector<Row> out;
  if (records.empty()) return out;
  for (std::size_t i = 1; i < records.size(); ++i) {
    Row row;
    for (std::size_t j = 0; j < records[0].size(); ++j)
      row[records[0][j]] = j < records[i].size() ? records[i][j] : "";
    out.push_back(std::move(row));
  }
  return out;
}
std::string get(const Row& r, const std::string& k) {
  auto i = r.find(k);
  return i == r.end() ? "" : i->second;
}
std::optional<double> numeric(const std::string& s) {
  try {
    double x = std::stod(s);
    if (std::isfinite(x)) return x;
  } catch (const std::exception&) {
  }
  return std::nullopt;
}
}  // namespace

IbovComposition load_ibov_composition() {
  IbovComposition result;
  const auto dir = root() / "composition";
  if (!std::filesystem::is_directory(dir)) return result;
  std::filesystem::path file;
  for (const auto& entry : std::filesystem::directory_iterator(dir)) {
    const auto& p = entry.path();
    if (entry.is_regular_file() &&
        p.filename().string().rfind("ibov_decomposition_", 0) == 0 &&
        p.extension() == ".csv" && p > file)
      file = p;
  }
  if (file.empty()) return result;
  result.date = file.stem().string();
  std::smatch match;
  if (std::regex_search(result.date, match,
                        std::regex(R"((\d{4})_(\d{2})_(\d{2}))")))
    result.date = match[1].str() + "-" + match[2].str() + "-" + match[3].str();

  const auto rows = read(file);
  double total = 0;
  for (const auto& row : rows) total += numeric(get(row, "weight")).value_or(0);
  // Python normalizes before the left join. One ticker can have multiple
  // matches.
  std::multimap<std::string, Row> mappings;
  for (const auto& row : read(root() / "processed" / "ibov_ticker_map.csv"))
    mappings.emplace(get(row, "ticker"), row);

  for (const auto& row : rows) {
    auto ticker = get(row, "ticker");
    ticker.erase(0, ticker.find_first_not_of(" \t\r\n"));
    ticker.erase(ticker.find_last_not_of(" \t\r\n") + 1);
    for (auto& ch : ticker)
      ch = static_cast<char>(std::toupper(static_cast<unsigned char>(ch)));
    auto weight = numeric(get(row, "weight"));
    if (weight && total != 0)
      *weight /= total;
    else
      weight.reset();
    auto append = [&](const Row& m) {
      const auto fin = get(m, "financeira");
      result.holdings.push_back({ticker, get(m, "cd_cvm"), get(m, "denom_cia"),
                                 get(m, "setor"), get(m, "match_method"),
                                 fin == "True" || fin == "true" || fin == "1",
                                 weight, numeric(get(row, "position"))});
    };
    auto [it, end] = mappings.equal_range(ticker);
    if (it == end) append({});
    for (; it != end; ++it) append(it->second);
  }
  return result;
}

EvaluationResponse ibov_composition_response() {
  try {
    auto composition = load_ibov_composition();
    if (composition.holdings.empty())
      return {503, R"({"detail":"composição do IBOV não encontrada"})"};
    std::stable_sort(
        composition.holdings.begin(), composition.holdings.end(),
        [](const auto& a, const auto& b) { return a.weight > b.weight; });
    auto text = [](const std::string& s) {
      return s.empty() ? J(nullptr) : J(s);
    };
    J rows = J::array();
    for (const auto& h : composition.holdings)
      rows.push_back({{"ticker", h.ticker},
                      {"weight", h.weight ? J(*h.weight) : J(nullptr)},
                      {"position", h.position ? J(*h.position) : J(nullptr)},
                      {"cd_cvm", text(h.code)},
                      {"denom_cia", text(h.company)},
                      {"setor", text(h.sector)},
                      {"financeira", h.financial},
                      {"match_method", h.match}});
    return {200, J{{"date", composition.date}, {"rows", rows}}.dump()};
  } catch (const std::exception&) {
    return {500, R"({"detail":"internal server error"})"};
  }
}
}  // namespace tradeswift
