#include "ibov_analytics.hpp"

#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <ctime>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <limits>
#include <map>
#include <numeric>
#include <optional>
#include <string>
#include <vector>

#include "../third_party/nlohmann/json.hpp"
#include "csv.hpp"
#include "ibov_composition.hpp"
namespace tradeswift {
namespace {
using J = nlohmann::ordered_json;
using Row = std::map<std::string, std::string>;
using Opt = std::optional<double>;
std::filesystem::path cvm_root() {
  const char* p = std::getenv("TRADESWIFT_VALUATION_CREDIT_DIR");
  return p && *p ? p : "data_lake/cvm/balancos_cia_aberta/processed";
}
std::vector<Row> read(const std::filesystem::path& p) {
  std::ifstream f(p, std::ios::binary);
  if (!f) return {};
  std::string c((std::istreambuf_iterator<char>(f)), {});
  auto records = parse_csv(c);
  std::vector<Row> out;
  if (records.empty()) return out;
  for (std::size_t i = 1; i < records.size(); ++i) {
    Row r;
    for (std::size_t j = 0; j < records[0].size(); ++j)
      r[records[0][j]] = j < records[i].size() ? records[i][j] : "";
    out.push_back(std::move(r));
  }
  return out;
}
std::string get(const Row& r, const std::string& k) {
  auto i = r.find(k);
  return i == r.end() ? "" : i->second;
}
Opt number(const std::string& s) {
  try {
    double x = std::stod(s);
    return std::isfinite(x) ? Opt(x) : std::nullopt;
  } catch (...) {
    return std::nullopt;
  }
}
J json(Opt x) { return x ? J(*x) : J(nullptr); }
std::string latest_scope(const std::vector<Row>& rows,
                         const std::string& prefer) {
  std::map<std::string, std::string> latest;
  for (const auto& r : rows) {
    auto scope = get(r, "scope"), date = get(r, "dt_fim_exerc");
    if (!latest.count(scope) || date > latest[scope]) latest[scope] = date;
  }
  std::string best;
  for (const auto& [scope, date] : latest)
    if (best.empty() || date > latest[best] ||
        (date == latest[best] && scope == prefer))
      best = scope;
  return best;
}
J concentration(std::vector<double> w) {
  std::sort(w.begin(), w.end(), std::greater<double>());
  double sum = std::accumulate(w.begin(), w.end(), 0.0), hhi = 0, top5 = 0,
         top10 = 0;
  for (std::size_t i = 0; i < w.size(); ++i) {
    double x = sum ? w[i] / sum : 0;
    hhi += x * x;
    if (i < 5) top5 += x;
    if (i < 10) top10 += x;
  }
  return J{{"n", w.size()},
           {"top5", top5},
           {"top10", top10},
           {"hhi", hhi},
           {"n_efetivo", hhi ? J(1 / hhi) : J(nullptr)}};
}
struct Company {
  J value;
  double weight;
  bool financial;
};
J weighted_stats(const std::vector<const Company*>& members, double total,
                 const std::string& metric) {
  std::vector<std::pair<double, double>> pairs;
  double wsum = 0, mean = 0;
  for (auto* c : members) {
    auto v = c->value.find(metric);
    if (v != c->value.end() && v->is_number()) {
      double x = v->get<double>();
      pairs.push_back({x, c->weight});
      wsum += c->weight;
      mean += x * c->weight;
    }
  }
  if (pairs.empty())
    return J{{"media", nullptr}, {"mediana", nullptr}, {"cobertura", 0.0}};
  std::sort(pairs.begin(), pairs.end(),
            [](auto& a, auto& b) { return a.first < b.first; });
  double acc = 0, median = pairs.back().first;
  for (auto& x : pairs) {
    acc += x.second;
    if (acc >= wsum / 2) {
      median = x.first;
      break;
    }
  }
  return J{{"media", mean / wsum},
           {"mediana", median},
           {"cobertura", total ? wsum / total : 0.0}};
}
}  // namespace
EvaluationResponse ibov_analytics_response() {
  try {
    const auto composition = load_ibov_composition();
    if (composition.holdings.empty())
      return {503, R"({"detail":"composição do IBOV não encontrada"})"};
    std::map<std::string, std::vector<IbovHolding>> groups;
    std::vector<double> tickweights;
    std::map<std::string, double> sectors;
    double matched = 0;
    for (const auto& h : composition.holdings) {
      double weight = h.weight.value_or(0);
      tickweights.push_back(weight);
      sectors[h.sector.empty() ? "Sem associação" : h.sector] += weight;
      if (!h.code.empty()) {
        matched += weight;
        groups[h.code].push_back(h);
      }
    }
    auto bpRows = read(cvm_root() / "bp_timeseries.csv"),
         dreRows = read(cvm_root() / "dre_timeseries.csv");
    std::map<std::string, std::vector<Row>> bpBy, dreBy;
    for (auto& r : bpRows) bpBy[get(r, "cd_cvm")].push_back(r);
    for (auto& r : dreRows) dreBy[get(r, "cd_cvm")].push_back(r);
    struct Balance {
      std::string scope, date;
      Opt assets, equity, cash, debt;
    };
    struct Income {
      std::string date;
      std::map<std::string, double> amounts;
      Opt find(const std::string& key) const {
        auto it = amounts.find(key);
        return it == amounts.end() ? std::nullopt : Opt(it->second);
      }
    };
    std::map<std::string, Balance> bp;
    std::map<std::string, Income> dre;
    for (auto& [code, members] : groups) {
      auto rows = bpBy[code];
      std::vector<Row> totals;
      for (auto& r : rows) {
        auto v = number(get(r, "vl_reais"));
        if (get(r, "cd_conta") == "1" && v && *v > 0) totals.push_back(r);
      }
      if (!totals.empty()) {
        auto scope = latest_scope(totals, "con");
        std::string date;
        for (auto& r : totals)
          if (get(r, "scope") == scope && get(r, "dt_fim_exerc") > date)
            date = get(r, "dt_fim_exerc");
        std::map<std::string, double> values;
        Opt pl;
        for (auto& r : rows)
          if (get(r, "scope") == scope && get(r, "dt_fim_exerc") == date) {
            auto v = number(get(r, "vl_reais"));
            if (v) {
              values[get(r, "cd_conta")] = *v;
              if ((get(r, "is_pl") == "True" || get(r, "is_pl") == "true") &&
                  !pl)
                pl = v;
            }
          }
        double cash = values["1.01.01"] + values["1.01.02"],
               debt = values["2.01.04"] + values["2.02.01"];
        bp[code] = {scope,
                    date,
                    values.at("1"),
                    pl,
                    cash ? Opt(cash) : std::nullopt,
                    debt ? Opt(debt) : std::nullopt};
      }
      auto income = dreBy[code];
      std::string cutoff = bp.count(code) ? bp[code].date : "9999-99-99";
      income.erase(std::remove_if(income.begin(), income.end(),
                                  [&](auto& r) {
                                    return !number(get(r, "ltm")) ||
                                           get(r, "dt_fim_exerc") > cutoff;
                                  }),
                   income.end());
      if (!income.empty()) {
        auto prefer = bp.count(code) ? bp[code].scope : "con";
        auto scope = latest_scope(income, prefer);
        std::string date;
        for (auto& r : income)
          if (get(r, "scope") == scope && get(r, "dt_fim_exerc") > date)
            date = get(r, "dt_fim_exerc");
        dre[code].date = date;
        for (auto& r : income)
          if (get(r, "scope") == scope && get(r, "dt_fim_exerc") == date) {
            auto v = number(get(r, "ltm"));
            if (v) dre[code].amounts[get(r, "item")] = *v;
          }
      }
    }
    std::vector<Company> companies;
    std::string latest;
    for (auto& [code, members] : groups) {
      const auto& b = bp[code];
      const auto& d = dre[code];
      const bool fin = members.front().financial;
      double weight = 0;
      std::vector<std::string> tickers;
      for (const auto& m : members) {
        weight += m.weight.value_or(0);
        tickers.push_back(m.ticker);
      }
      std::sort(tickers.begin(), tickers.end());
      auto asset = b.assets, pl = b.equity, revenue = d.find("receita"),
           ebit = d.find("ebit"), da = d.find("da"),
           profit = d.find("lucro_liquido"), cash = b.cash, debt = b.debt;
      auto ebitda = ebit ? Opt(*ebit + da.value_or(0)) : std::nullopt,
           netdebt = debt ? Opt(*debt - cash.value_or(0)) : std::nullopt,
           liabs = asset && pl ? Opt(*asset - *pl) : std::nullopt;
      auto ratio = [](Opt a, Opt z, bool positive = false) -> Opt {
        if (!a || !z || *z == 0 || (positive && *z < 0)) return std::nullopt;
        return *a / *z;
      };
      double pass_pl = ratio(liabs, pl, true)
                           .value_or(std::numeric_limits<double>::quiet_NaN());
      auto first = members.front();
      std::string date = b.date;
      if (date > latest) latest = date;
      J c = {
          {"cd_cvm", code},
          {"denom_cia", first.company},
          {"tickers", tickers},
          {"setor", first.sector},
          {"financeira", fin},
          {"weight", weight},
          {"scope", b.scope.empty() ? J(nullptr) : J(b.scope)},
          {"dt_balanco", date.empty() ? J(nullptr) : J(date)},
          {"dt_dre", d.date.empty() ? J(nullptr) : J(d.date)},
          {"ativo", json(asset)},
          {"pl", json(pl)},
          {"receita_ltm", json(revenue)},
          {"lucro_ltm", json(profit)},
          {"roe", json(ratio(profit, pl, true))},
          {"passivo_pl", std::isfinite(pass_pl) ? J(pass_pl) : J(nullptr)},
          {"ebitda_ltm", fin ? J(nullptr) : json(ebitda)},
          {"divida_bruta", fin ? J(nullptr) : json(debt)},
          {"divida_liquida", fin ? J(nullptr) : json(netdebt)},
          {"margem_ebitda",
           fin ? J(nullptr) : json(ratio(ebitda, revenue, true))},
          {"margem_liquida",
           fin ? J(nullptr) : json(ratio(profit, revenue, true))},
          {"dl_ebitda", fin ? J(nullptr) : json(ratio(netdebt, ebitda, true))},
          {"defasado", false}};
      companies.push_back({std::move(c), weight, fin});
    }
    auto epoch_days = [](const std::string& date) -> long long {
      int y = 0, m = 0, d = 0;
      if (std::sscanf(date.c_str(), "%d-%d-%d", &y, &m, &d) != 3) return 0;
      std::tm tm{};
      tm.tm_year = y - 1900;
      tm.tm_mon = m - 1;
      tm.tm_mday = d;
      return static_cast<long long>(timegm(&tm)) / 86400;
    };
    for (auto& c : companies) {
      auto d = c.value.value("dt_balanco", J(nullptr));
      bool stale = false;
      if (d.is_string() && !latest.empty())
        stale = epoch_days(latest) - epoch_days(d.get<std::string>()) > 100;
      c.value["defasado"] = stale;
    }
    std::stable_sort(
        companies.begin(), companies.end(),
        [](const auto& a, const auto& b) { return a.weight > b.weight; });
    std::vector<double> companyWeights;
    for (auto& c : companies) companyWeights.push_back(c.weight);
    J companyCon =
        companies.empty() ? J(nullptr) : concentration(companyWeights);
    J sectorOut = J::array();
    std::vector<std::pair<std::string, double>> sv(sectors.begin(),
                                                   sectors.end());
    std::stable_sort(sv.begin(), sv.end(),
                     [](auto& a, auto& b) { return a.second > b.second; });
    for (auto& [name, w] : sv)
      sectorOut.push_back({{"setor", name}, {"weight", w}});
    J look = J::object();
    for (auto name : {"todas", "nao_financeiras", "financeiras"}) {
      std::vector<const Company*> members;
      double weight = 0;
      for (auto& c : companies)
        if (std::string(name) == "todas" ||
            (std::string(name) == "financeiras") == c.financial) {
          members.push_back(&c);
          weight += c.weight;
        }
      std::vector<std::string> metrics =
          std::string(name) == "nao_financeiras"
              ? std::vector<std::string>{"roe", "passivo_pl", "margem_ebitda",
                                         "margem_liquida", "dl_ebitda"}
              : std::vector<std::string>{"roe", "passivo_pl"};
      J stats = J::object();
      for (auto& m : metrics) stats[m] = weighted_stats(members, weight, m);
      look[name] = {
          {"peso", weight}, {"n", members.size()}, {"metrics", stats}};
    }
    J outCompanies = J::array();
    for (auto& c : companies) outCompanies.push_back(c.value);
    J out = {
        {"date", composition.date},
        {"matched_weight", matched},
        {"concentracao",
         {{"tickers", concentration(tickweights)}, {"empresas", companyCon}}},
        {"setores", sectorOut},
        {"look_through", look},
        {"companies", outCompanies}};
    return {200, out.dump()};
  } catch (...) {
    return {500, "{\"detail\":\"internal server error\"}"};
  }
}
}  // namespace tradeswift
