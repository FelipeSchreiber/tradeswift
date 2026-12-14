#include "valuation_credit.hpp"

#include <algorithm>
#include <cctype>
#include <charconv>
#include <cmath>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <functional>
#include <map>
#include <set>
#include <sstream>
#include <string>
#include <vector>

#include "../third_party/nlohmann/json.hpp"
#include "csv.hpp"
#include "cvm_query.hpp"
namespace tradeswift {
namespace {
using J = nlohmann::ordered_json;
using Row = std::map<std::string, std::string>;
std::filesystem::path root() {
  const char* p = std::getenv("TRADESWIFT_VALUATION_CREDIT_DIR");
  return p && *p ? p : "data_lake/cvm/balancos_cia_aberta/processed";
}
std::vector<Row> read_rows(const std::filesystem::path& p) {
  std::ifstream f(p, std::ios::binary);
  if (!f) return {};
  std::string s((std::istreambuf_iterator<char>(f)), {});
  auto records = parse_csv(s);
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
std::string val(const Row& r, const std::string& k) {
  auto i = r.find(k);
  return i == r.end() ? "" : i->second;
}
J rounded(double x) {
  if (!std::isfinite(x)) return nullptr;
  // Fixed to_chars rounds the exact binary value to the nearest cent (ties to
  // even).
  char buffer[330];
  const auto end = std::to_chars(buffer, buffer + sizeof(buffer), x,
                                 std::chars_format::fixed, 2);
  if (end.ec != std::errc{}) return nullptr;
  return std::stod(std::string(buffer, end.ptr));
}
J num(const std::string& s) {
  try {
    return rounded(std::stod(s));
  } catch (const std::exception&) {
    return nullptr;
  }
}
}  // namespace
EvaluationResponse valuation_credit_companies(std::string_view query) {
  try {
    const auto args = cvm_query::query_args(query);
    int limit = 300;
    J errors = J::array();
    if (args.count("limit") &&
        !cvm_query::parse_limit(args.at("limit"), limit, errors, 2000))
      return {422, J{{"detail", errors}}.dump()};
    std::string q =
        args.count("q") ? cvm_query::lowercase_utf8(args.at("q")) : "";
    q.erase(0, q.find_first_not_of(" \t\n\r\f\v"));
    q.erase(q.find_last_not_of(" \t\n\r\f\v") + 1);
    std::vector<Row> found;
    for (const auto& r : read_rows(root() / "bp_companies.csv")) {
      if (cvm_query::lowercase_utf8(val(r, "denom_cia")).find(q) !=
              std::string::npos ||
          val(r, "cnpj").find(q) != std::string::npos ||
          val(r, "cd_cvm").find(q) != std::string::npos)
        found.push_back(r);
    }
    const auto total = found.size();
    std::stable_sort(found.begin(), found.end(), [](auto& a, auto& b) {
      return std::stoi(val(a, "n_periodos")) > std::stoi(val(b, "n_periodos"));
    });
    if (found.size() > static_cast<std::size_t>(limit)) found.resize(limit);
    std::sort(found.begin(), found.end(), [](auto& a, auto& b) {
      return val(a, "denom_cia") < val(b, "denom_cia");
    });
    J output = J::array();
    for (auto& r : found) {
      J scopes = J::array();
      std::stringstream ss(val(r, "scopes"));
      std::string part;
      while (std::getline(ss, part, ',')) scopes.push_back(part);
      output.push_back({{"cd_cvm", val(r, "cd_cvm")},
                        {"cnpj", val(r, "cnpj")},
                        {"name", val(r, "denom_cia")},
                        {"scopes", scopes},
                        {"n_periodos", std::stoi(val(r, "n_periodos"))},
                        {"primeiro", val(r, "primeiro")},
                        {"ultimo", val(r, "ultimo")}});
    }
    return {200, J{{"companies", output}, {"total", total}}.dump()};
  } catch (...) {
    return {500, "{\"detail\":\"internal server error\"}"};
  }
}
EvaluationResponse valuation_credit_balance_sheet(std::string_view query) {
  try {
    const auto args = cvm_query::query_args(query);
    if (!args.count("cd_cvm"))
      return {
          422,
          R"({"detail":[{"type":"missing","loc":["query","cd_cvm"],"msg":"Field required","input":null}]})"};
    const std::string cvm = args.at("cd_cvm");
    std::string wanted = args.count("scope") ? args.at("scope") : "con";
    auto all = read_rows(root() / "bp_timeseries.csv");
    if (all.empty())
      return {503, R"({"detail":"base de balanços não processada"})"};
    std::vector<Row> comp;
    std::map<std::string, std::string> scopes;
    for (auto& r : all)
      if (val(r, "cd_cvm") == cvm) {
        comp.push_back(r);
        scopes[val(r, "scope")] = val(r, "scope");
      }
    if (comp.empty()) return {404, "{\"detail\":\"empresa não encontrada\"}"};
    if (!scopes.count(wanted)) wanted = scopes.begin()->first;
    std::vector<Row> ativo, passivo, selected;
    std::map<std::string, std::string> dateq;
    for (auto& r : comp)
      if (val(r, "scope") == wanted) {
        selected.push_back(r);
        dateq[val(r, "dt_fim_exerc")] = val(r, "quarter");
        if (val(r, "side") == "ativo")
          ativo.push_back(r);
        else if (val(r, "side") == "passivo")
          passivo.push_back(r);
      }
    std::vector<std::string> ds;
    for (const auto& r : ativo)
      if (val(r, "cd_conta") == "1") ds.push_back(val(r, "dt_fim_exerc"));
    if (ds.empty()) {
      std::set<std::pair<std::string, std::string>> periods;
      for (const auto& r : selected)
        periods.emplace(val(r, "dt_fim_exerc"), val(r, "quarter"));
      for (const auto& period : periods) ds.push_back(period.first);
    }
    std::sort(ds.begin(), ds.end());
    J dates = ds, quarters = J::array();
    for (const auto& d : ds) quarters.push_back(dateq.at(d));
    auto series = [&](const std::vector<Row>& rows,
                      const std::function<bool(const Row&)>& pred) {
      std::map<std::string, std::string> vals;
      for (auto& r : rows)
        if (pred(r)) vals[val(r, "dt_fim_exerc")] = val(r, "vl_reais");
      J out = J::array();
      for (auto& d : ds) out.push_back(num(vals[d]));
      return out;
    };
    auto acct = [&](const std::vector<Row>& rows) {
      std::map<std::string, std::vector<Row>> groups;
      for (auto& r : rows)
        if (val(r, "level") == "2") groups[val(r, "cd_conta")].push_back(r);
      J out = J::array();
      for (auto& [code, rs] : groups) {
        std::stable_sort(rs.begin(), rs.end(), [](auto& a, auto& b) {
          return val(a, "dt_fim_exerc") < val(b, "dt_fim_exerc");
        });
        out.push_back({{"cd_conta", code},
                       {"ds_conta", val(rs.back(), "ds_conta")},
                       {"values", series(rs, [&](auto& r) {
                          return val(r, "cd_conta") == code;
                        })}});
      }
      return out;
    };
    J assets = series(ativo, [](auto& r) { return val(r, "cd_conta") == "1"; });
    J pt = series(passivo, [](auto& r) { return val(r, "cd_conta") == "2"; });
    J equity = series(passivo, [](auto& r) {
      return val(r, "is_pl") == "True" || val(r, "is_pl") == "true";
    });
    J third = J::array();
    for (std::size_t i = 0; i < ds.size(); ++i) {
      if (pt[i].is_null()) pt[i] = assets[i];
      if (pt[i].is_null() || equity[i].is_null())
        third.push_back(nullptr);
      else
        third.push_back(rounded(pt[i].get<double>() - equity[i].get<double>()));
    }
    auto sample = selected.front();
    J scope_list = J::array();
    for (auto& x : scopes) scope_list.push_back(x.first);
    J body = {{"cd_cvm", cvm},
              {"cnpj", val(sample, "cnpj")},
              {"denom_cia", val(sample, "denom_cia")},
              {"scope", wanted},
              {"scopes", scope_list},
              {"unidade", "R$"},
              {"dates", dates},
              {"quarters", quarters},
              {"ativo_total", assets},
              {"passivo_total", pt},
              {"patrimonio_liquido", equity},
              {"passivo_terceiros", third},
              {"ativo_composicao", acct(ativo)},
              {"passivo_composicao", acct(passivo)}};
    return {200, body.dump()};
  } catch (...) {
    return {500, "{\"detail\":\"internal server error\"}"};
  }
}
}  // namespace tradeswift
