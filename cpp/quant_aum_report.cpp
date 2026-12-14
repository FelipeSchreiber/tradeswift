#include "csv_reader.hpp"
#include "quant_hedge_fund_index_files.hpp"
#include <algorithm>
#include <cmath>
#include <ctime>
#include <fstream>
#include <iomanip>
#include <iostream>
#include <map>
#include <set>
#include <sstream>
#include <stdexcept>

namespace {
namespace fs = std::filesystem;
using namespace tradeswift;
struct Stats {
  long count = 0;
  double mean = 0, m2 = 0, low = INFINITY, high = -INFINITY;
  std::set<std::string> days;
  void add(double value) {
    double delta = value - mean;
    mean += delta / ++count;
    m2 += delta * (value - mean);
    low = std::min(low, value);
    high = std::max(high, value);
  }
};

long epoch_day(const std::string &date) {
  std::tm value{};
  std::istringstream input(date);
  input >> std::get_time(&value, "%Y-%m-%d");
  if (input.fail())
    throw std::invalid_argument("invalid AUM date " + date);
  auto seconds = timegm(&value);
  std::ostringstream canonical;
  canonical << std::put_time(&value, "%Y-%m-%d");
  if (canonical.str() != date)
    throw std::invalid_argument("invalid AUM date " + date);
  return seconds / 86400;
}
std::string amount(double value) {
  if (!std::isfinite(value))
    return "R$ nan";
  std::ostringstream stream;
  stream << std::fixed << std::setprecision(0)
         << std::nearbyint(std::abs(value));
  auto s = stream.str();
  for (int i = static_cast<int>(s.size()) - 3; i > 0; i -= 3)
    s.insert(i, ",");
  return csv_cell(std::string("R$ ") + (value < 0 ? "-" : "") + s);
}
std::ofstream open_output(const fs::path &file) {
  std::ofstream stream(file);
  stream.exceptions(std::ios::badbit | std::ios::failbit);
  stream << std::setprecision(17);
  return stream;
}

void report(const fs::path &file, const fs::path &out,
            const fs::path &registry) {
  std::unordered_map<std::string, funds::RegistryFund> eligible;
  if (!registry.empty())
    eligible = funds::eligible_quant_funds(registry, false);
  std::ifstream stream(file);
  std::vector<std::string> row;
  if (!read_csv_record(stream, row))
    throw std::invalid_argument("missing or empty AUM data");
  auto column = [&](const std::string &name) -> size_t {
    auto it = std::find(row.begin(), row.end(), name);
    if (it == row.end())
      throw std::invalid_argument("missing " + name);
    return it - row.begin();
  };
  auto id = column("CNPJ_FUNDO"), date = column("DT_COMPTC"),
       aum = column("VL_PATRIM_LIQ");
  std::map<std::string, Stats> stats;
  std::map<std::string, double> totals;
  fs::create_directories(out);
  std::ofstream filtered;
  auto cache = out / "all_quant_funds_aum.csv";
  if (!registry.empty()) {
    if (fs::exists(cache) &&
        (fs::equivalent(file, cache) || fs::equivalent(registry, cache)))
      throw std::invalid_argument("input and filtered output must differ");
    filtered = open_output(cache);
    filtered << "CNPJ_FUNDO,DT_COMPTC,VL_PATRIM_LIQ\n";
  }
  while (read_csv_record(stream, row)) {
    if (row.size() == 1 && row.front().empty())
      continue;
    const auto &fund = row.at(id);
    if (fund.empty() || (!registry.empty() && !eligible.count(fund)))
      continue;
    auto day = row.at(date).substr(0, 10);
    if (!totals.count(day))
      epoch_day(day);
    if (!registry.empty() && eligible.at(fund).has_liquidation &&
        day > eligible.at(fund).liquidation)
      continue;
    auto &state = stats[fund];
    auto &total = totals[day];
    state.days.insert(day);
    auto &text = row.at(aum);
    if (!text.empty() && text != "NaN" && text != "NA") {
      size_t end;
      double value = std::stod(text, &end);
      if (end != text.size() || !std::isfinite(value))
        throw std::invalid_argument("invalid AUM");
      state.add(value);
      total += value;
    }
    if (filtered.is_open())
      filtered << csv_cell(fund) << ',' << day << ',' << csv_cell(text) << '\n';
  }
  if (filtered.is_open())
    filtered.close();
  if (stats.empty())
    throw std::invalid_argument("no eligible AUM observations");
  auto series = open_output(out / "quant_hedge_funds_aum.csv");
  series << "DT_COMPTC,Total_AUM\n";
  for (auto &[day, total] : totals)
    series << day << ',' << total << '\n';
  series.close();
  auto span =
      epoch_day(totals.rbegin()->first) - epoch_day(totals.begin()->first);
  std::vector<std::string> funds;
  for (auto &[fund, state] : stats)
    funds.push_back(fund);
  std::stable_sort(funds.begin(), funds.end(), [&](auto &left, auto &right) {
    const auto &a = stats.at(left), &b = stats.at(right);
    return a.count && (!b.count || a.mean > b.mean);
  });
  auto summary = open_output(out / "quant_hedge_funds_aum_by_fund.csv");
  summary << "CNPJ_FUNDO,Avg_AUM,Max_AUM,Min_AUM,Std_AUM,Days_Count,Start_Date,"
             "End_Date,Unique_Days,Coverage_Pct,Avg_AUM_Formatted,Max_AUM_"
             "Formatted,Min_AUM_Formatted\n";
  for (auto &fund : funds) {
    const auto &s = stats.at(fund);
    summary << csv_cell(fund) << ',';
    if (s.count)
      summary << s.mean << ',' << s.high << ',' << s.low;
    else
      summary << ",,";
    summary << ',';
    if (s.count > 1)
      summary << std::sqrt(s.m2 / (s.count - 1));
    summary << ',' << s.count << ',' << *s.days.begin() << ','
            << *s.days.rbegin() << ',' << s.days.size() << ',';
    if (span)
      summary << std::nearbyint(double(s.count) / span * 10000) / 100;
    else if (s.count)
      summary << "inf";
    summary << ',' << amount(s.count ? s.mean : NAN) << ',' << amount(s.high)
            << ',' << amount(s.low) << '\n';
  }
  summary.close();
}
} // namespace
int main(int argc, char **argv) {
  try {
    if (argc != 3 && argc != 4)
      throw std::invalid_argument("Usage: quant-aum-report <observations.csv> "
                                  "<output_dir> [registry.csv]");
    report(argv[1], argv[2], argc == 4 ? argv[3] : "");
  } catch (const std::exception &error) {
    std::cerr << error.what() << '\n';
    return 2;
  }
}
