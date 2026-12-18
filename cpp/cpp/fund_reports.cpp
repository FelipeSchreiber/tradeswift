#include "csv_reader.hpp"
#include "fund_aum_by_category.hpp"
#include "fund_roles.hpp"
#include "fund_type_time_series.hpp"

#include <algorithm>
#include <charconv>
#include <cmath>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <stdexcept>

namespace tradeswift::funds {
namespace {
namespace fs = std::filesystem;
using Fields = std::vector<std::string>;
using FundKey = std::pair<std::string, std::string>;
struct Closing {
  std::string date, category;
  bool inferred = false, seen = false;
  std::optional<double> nav;
};
using Closings = std::map<FundKey, Closing>;

class Input {
  std::ifstream stream;
  char delimiter;
  Fields header;

public:
  Fields row;
  explicit Input(const fs::path &path, char sep = ',')
      : stream(path, std::ios::binary), delimiter(sep) {
    if (!read_csv_record(stream, header, delimiter))
      throw std::runtime_error("cannot read " + path.string());
    if (header.front().rfind("\xef\xbb\xbf", 0) == 0)
      header.front().erase(0, 3);
  }
  size_t column(const std::string &name) const {
    auto found = std::find(header.begin(), header.end(), name);
    if (found == header.end())
      throw std::invalid_argument("missing column " + name);
    return found - header.begin();
  }
  bool next() {
    while (read_csv_record(stream, row, delimiter)) {
      if (row.size() == 1 && row.front().empty())
        continue;
      row.resize(header.size());
      return true;
    }
    if (stream.bad())
      throw std::runtime_error("CSV read failure");
    return false;
  }
};

std::string utf8(const std::string &latin1) {
  std::string result;
  for (unsigned char c : latin1) {
    if (c < 128)
      result += c;
    else {
      result += static_cast<char>(0xc0 | (c >> 6));
      result += static_cast<char>(0x80 | (c & 63));
    }
  }
  return result;
}
bool iso_date(const std::string &s) {
  if (s.size() != 10 || s[4] != '-' || s[7] != '-')
    return false;
  for (size_t i = 0; i < 10; ++i)
    if (i != 4 && i != 7 && (s[i] < '0' || s[i] > '9'))
      return false;
  int year = std::stoi(s.substr(0, 4)), month = std::stoi(s.substr(5, 2)),
      day = std::stoi(s.substr(8, 2));
  const int days[] = {0, 31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};
  const bool leap = (year % 4 == 0 && year % 100 != 0) || year % 400 == 0;
  return month > 0 && month <= 12 && day > 0 &&
         day <= days[month] + (leap && month == 2);
}
std::string number(double value) {
  if (std::isnan(value))
    return "";
  if (std::isinf(value))
    return value > 0 ? "inf" : "-inf";
  char bytes[340];
  auto end = std::to_chars(bytes, bytes + sizeof(bytes), value,
                           std::chars_format::fixed);
  if (end.ec != std::errc{})
    throw std::overflow_error("cannot format total");
  std::string s(bytes, end.ptr);
  if (s.find('.') == s.npos)
    s += ".0";
  return s;
}

Closings closing_dates(const fs::path &path, bool types) {
  Input csv(path);
  auto fund = csv.column("CNPJ_FUNDO"), date = csv.column("DT_COMPTC"),
       type = csv.column("TP_FUNDO_CORRIGIDO");
  auto source = types ? csv.column("TP_FUNDO_FONTE") : 0;
  Closings last;
  while (csv.next()) {
    const auto &row = csv.row;
    if (row[fund].empty())
      continue;
    if (!iso_date(row[date]))
      throw std::invalid_argument("invalid DT_COMPTC " + row[date]);
    auto &closing = last[{row[date].substr(0, 7), row[fund]}];
    if (closing.date <= row[date]) {
      closing.date = row[date];
      closing.category = row[type];
      closing.inferred = types && row[source] == "preenchido_proximo";
    }
  }
  return last;
}

void attach_nav(Closings &last, const fs::path &path) {
  Input csv(path);
  auto fund = csv.column("CNPJ_FUNDO"), date = csv.column("DT_COMPTC"),
       value = csv.column("VL_PATRIM_LIQ");
  while (csv.next()) {
    const auto &row = csv.row;
    auto it = last.find({row[date].substr(0, 7), row[fund]});
    if (it == last.end() || it->second.date != row[date] || it->second.seen)
      continue;
    it->second.seen = true;
    const auto &text = row[value];
    if (text.empty() || text == "NaN" || text == "NA")
      continue;
    size_t used;
    double amount = std::stod(text, &used);
    if (used != text.size())
      throw std::invalid_argument("invalid VL_PATRIM_LIQ");
    if (std::isfinite(amount))
      it->second.nav = amount;
  }
}

std::vector<FundClassHistory> load_classe_history(const fs::path &path) {
  Input csv(path, ';');
  auto fund = csv.column("CNPJ_FUNDO"), type = csv.column("CLASSE"),
       start = csv.column("DT_INI_CLASSE"), end = csv.column("DT_FIM_CLASSE");
  std::vector<FundClassHistory> rows;
  while (csv.next()) {
    const auto &row = csv.row;
    if (iso_date(row[start]))
      rows.push_back({row[fund], utf8(row[type]), row[start],
                      iso_date(row[end]) ? row[end] : ""});
  }
  return rows;
}

struct Role {
  std::string name;
  bool feeder;
};
std::map<std::string, Role> read_roles(const fs::path &path) {
  Input csv(path);
  auto fund = csv.column("CNPJ_FUNDO"), role = csv.column("ROLE"),
       feeder = csv.column("IS_FEEDER");
  std::map<std::string, Role> result;
  while (csv.next())
    result[csv.row[fund]] = {csv.row[role], csv.row[feeder] == "True" ||
                                                csv.row[feeder] == "true"};
  return result;
}

std::ofstream report(const fs::path &file, const char *header) {
  std::ofstream out(file);
  out.exceptions(std::ios::failbit | std::ios::badbit);
  out << header << '\n';
  return out;
}

void generate(const fs::path &lake, bool types, bool aum) {
  const auto cvm = lake / "cvm", nav = cvm / "asset_nav_aum",
             out = lake / "funds";
  auto last = closing_dates(nav / "tp_fundo_corrigido.csv", types);
  const auto history = load_classe_history(
      cvm / "assets_industry_consolidated/cad_fi_hist_classe.csv");
  std::map<std::string, Role> roles;
  std::map<FundKey, double> holdings;
  if (aum) {
    attach_nav(last, nav / "extracted_files/combined_data.csv");
    roles = read_roles(out / "role_corrigido.csv");
    holdings = load_monthly_cotas_totals(cvm / "cda_cotas_fundos");
  }
  fs::create_directories(out);
  std::ofstream counts, missing, totals, unclassified;
  if (types) {
    counts = report(out / "fund_type_time_series.csv",
                    "year_month,CATEGORIA,is_inferido,num_fundos");
    missing = report(out / "fund_type_unknown_pct.csv",
                     "year_month,pct_desconhecido,num_desconhecido,num_total");
  }
  if (aum) {
    totals =
        report(out / "aum_by_category.csv", "year_month,CATEGORIA,aum_total");
    unclassified =
        report(out / "aum_unknown_pct.csv",
               "year_month,pct_desconhecido,aum_desconhecido,aum_total");
  }
  // One row per fund/month is retained. Never materialize the daily NAV
  // history.
  for (auto it = last.begin(); it != last.end();) {
    const auto month = it->first.first;
    std::vector<FundMonth> rows;
    while (it != last.end() && it->first.first == month) {
      rows.push_back({it->first.second,
                      month,
                      it->second.category,
                      it->second.inferred,
                      {}});
      ++it;
    }
    auto resolved = resolve_fund_categories(rows, history);
    if (types) {
      auto summary = build_fund_type_series(resolved);
      for (auto &r : summary.counts)
        counts << month << ',' << csv_cell(r.category) << ','
               << (r.inferred ? "True" : "False") << ',' << r.fund_count
               << '\n';
      for (auto &r : summary.unknown_percentage)
        missing << month << ',' << number(r.percentage) << ','
                << r.unknown_count << ',' << r.total_count << '\n';
    }
    if (!aum)
      continue;
    std::vector<AumCategoryRow> values;
    for (auto &r : resolved) {
      auto &role = roles[r.cnpj];
      values.push_back({r.cnpj, month, r.category, role.name, role.feeder,
                        last.at({month, r.cnpj}).nav});
    }
    auto split =
        split_fof_by_month(split_feeders_by_month(values, holdings), holdings);
    std::map<std::string, double> by_category;
    double total = 0, unknown = 0;
    bool valued = false;
    for (const auto &r : split) {
      if (!r.aum)
        continue;
      valued = true;
      total += *r.aum;
      if (r.category == kFundAumUnknown)
        unknown += *r.aum;
      else
        by_category[r.category] += *r.aum;
    }
    for (auto &[category, value] : by_category)
      totals << month << ',' << csv_cell(category) << ',' << number(value)
             << '\n';
    if (valued)
      unclassified << month << ','
                   << number(std::nearbyint(unknown / total * 100 * 100) / 100)
                   << ',' << number(unknown) << ',' << number(total) << '\n';
  }
  if (types) {
    counts.close();
    missing.close();
  }
  if (aum) {
    totals.close();
    unclassified.close();
  }
}
} // namespace
} // namespace tradeswift::funds

int main(int argc, char **argv) {
  try {
    std::string mode = argc > 1 ? argv[1] : "all";
    if (argc > 3 || (mode != "all" && mode != "types" && mode != "aum"))
      throw std::invalid_argument("Usage: fund-reports [all|types|aum] [lake]");
    const char *env = std::getenv("TRADESWIFT_DATA_LAKE");
    const std::filesystem::path lake = argc > 2      ? argv[2]
                                       : env && *env ? env
                                                     : "data_lake";
    tradeswift::funds::generate(lake, mode != "aum", mode != "types");
    return 0;
  } catch (const std::exception &ex) {
    std::cerr << ex.what() << '\n';
    return 2;
  }
}
