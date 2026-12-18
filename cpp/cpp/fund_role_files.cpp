#include "csv_reader.hpp"
#include "fund_roles.hpp"
#include <algorithm>
#include <charconv>
#include <cmath>
#include <fstream>
#include <map>
#include <stdexcept>
#include <string_view>

namespace tradeswift::funds {
namespace {
namespace fs = std::filesystem;
bool missing(std::string_view cell) {
  return cell.empty() || cell == "NA" || cell == "NaN" || cell == "nan" ||
         cell == "NULL" || cell == "null" || cell == "N/A" || cell == "None" ||
         cell == "<NA>";
}

// The CVM files are Latin-1 with quoting disabled. The fields used here
// (CNPJs, column names, match text and amounts) are in the ASCII subset.
void split(const std::string &line, std::vector<std::string_view> &row) {
  row.clear();
  std::string_view text = line;
  if (!text.empty() && text.back() == '\r')
    text.remove_suffix(1);
  while (true) {
    const auto separator = text.find(';');
    row.push_back(text.substr(0, separator));
    if (separator == text.npos)
      return;
    text.remove_prefix(separator + 1);
  }
}

std::string bool_text(bool value) { return value ? "True" : "False"; }
} // namespace

std::set<std::string> load_fund_universe(const fs::path &path) {
  std::ifstream input(path, std::ios::binary);
  std::vector<std::string> row;
  if (!read_csv_record(input, row))
    throw std::runtime_error("cannot read fund universe: " + path.string());
  if (row.front().rfind("\xef\xbb\xbf", 0) == 0)
    row.front().erase(0, 3);
  auto col = std::find(row.begin(), row.end(), "CNPJ_FUNDO");
  if (col == row.end())
    throw std::invalid_argument("missing CNPJ_FUNDO");
  const auto index = static_cast<size_t>(col - row.begin());
  std::set<std::string> universe;
  while (read_csv_record(input, row)) {
    if (index < row.size() && !missing(row[index]))
      universe.insert(row[index]);
  }
  if (input.bad())
    throw std::runtime_error("cannot read fund universe");
  return universe;
}

namespace {
template <class Consumer>
void read_cotas(const fs::path &directory, bool monthly, Consumer consume) {
  std::vector<fs::path> files;
  if (fs::exists(directory)) {
    for (const auto &entry : fs::directory_iterator(directory))
      if (entry.is_regular_file() && entry.path().extension() == ".csv" &&
          entry.path().filename().string().rfind("cda_fi_BLC_2_", 0) == 0)
        files.push_back(entry.path());
  }
  std::sort(files.begin(), files.end());
  for (const auto &file : files) {
    std::ifstream input(file, std::ios::binary);
    std::string line;
    if (!std::getline(input, line))
      throw std::runtime_error("cannot read CDA: " + file.string());
    std::vector<std::string_view> row;
    split(line, row);
    const auto width = row.size();
    auto column = [&](std::string_view name, std::string_view fallback = "") {
      auto it = std::find(row.begin(), row.end(), name);
      if (it == row.end() && !fallback.empty())
        it = std::find(row.begin(), row.end(), fallback);
      if (it == row.end())
        throw std::invalid_argument("missing CDA column " + std::string(name) +
                                    " in " + file.string());
      return static_cast<size_t>(it - row.begin());
    };
    const auto investor = column("CNPJ_FUNDO_CLASSE", "CNPJ_FUNDO"),
               dimension = monthly ? column("DT_COMPTC")
                                   : column("CNPJ_FUNDO_CLASSE_COTA",
                                            "CNPJ_FUNDO_COTA");
    const auto type = column("TP_APLIC"), amount = column("VL_MERC_POS_FINAL");
    while (std::getline(input, line)) {
      split(line, row);
      if (row.size() > width ||
          row.size() <= std::max({investor, dimension, type, amount}) ||
          missing(row[dimension]) || missing(row[investor]))
        continue;
      auto label = std::string(row[type]);
      for (auto &c : label)
        if (c >= 'A' && c <= 'Z')
          c += 'a' - 'A';
      if (label.find("cotas de fundo") == label.npos)
        continue;
      auto number = row[amount];
      while (!number.empty() &&
             (number.front() == ' ' || number.front() == '\t'))
        number.remove_prefix(1);
      while (!number.empty() && (number.back() == ' ' || number.back() == '\t'))
        number.remove_suffix(1);
      if (!number.empty() && number.front() == '+')
        number.remove_prefix(1);
      double value;
      auto parsed =
          std::from_chars(number.data(), number.data() + number.size(), value);
      if (parsed.ec != std::errc{} ||
          parsed.ptr != number.data() + number.size() || !std::isfinite(value))
        continue;
      consume(std::string(row[investor]), std::string(row[dimension]), value);
    }
    if (input.bad())
      throw std::runtime_error("cannot read CDA: " + file.string());
  }
}
} // namespace
std::map<std::pair<std::string, std::string>, double>
load_monthly_cotas_totals(const fs::path &directory) {
  std::map<std::pair<std::string, std::string>, double> totals;
  read_cotas(
      directory, true,
      [&](const std::string &investor, const std::string &date, double value) {
        if (date.size() < 7 || date[4] != '-')
          throw std::invalid_argument("invalid CDA date: " + date);
        totals[{investor, date.substr(0, 7)}] += value;
      });
  return totals;
}

FundPositions aggregate_cotas_positions(const fs::path &directory,
                                        const std::set<std::string> &universe) {
  // Keep first-seen destination order for ties across files.
  std::map<std::string, std::map<std::string, size_t>> indices;
  std::map<std::string, std::vector<FundPositionTotal>> totals;
  read_cotas(directory, false,
             [&](const std::string &investor, const std::string &destination,
                 double value) {
               if (!universe.count(investor))
                 return;
               auto &dests = totals[investor];
               auto [it, first] =
                   indices[investor].try_emplace(destination, dests.size());
               if (first)
                 dests.push_back({it->first, 0});
               dests[it->second].value += value;
             });
  FundPositions result;
  for (auto &[fund, positions] : totals)
    result.emplace_back(fund, std::move(positions));
  return result;
}

size_t classify_fund_roles(const fs::path &funds, const fs::path &directory,
                           const fs::path &output) {
  auto universe = load_fund_universe(funds);
  auto positions = aggregate_cotas_positions(directory, universe);
  const auto roles =
      build_role_table({universe.begin(), universe.end()}, positions);
  if (output.has_parent_path())
    fs::create_directories(output.parent_path());
  std::ofstream out(output);
  out.exceptions(std::ios::failbit | std::ios::badbit);
  out << "CNPJ_FUNDO,HAS_CDA_COTAS_POSITION,TOP_PCT_COTAS,TOP_DESTINO_CNPJ,IS_"
         "FEEDER,IS_MASTER,ROLE\n";
  for (const auto &role : roles) {
    out << csv_cell(role.cnpj) << ',' << bool_text(role.has_cda_position)
        << ',';
    if (role.has_top_percentage) {
      char buffer[320];
      auto end = std::to_chars(buffer, buffer + sizeof(buffer),
                               role.top_percentage, std::chars_format::fixed);
      if (end.ec != std::errc{})
        throw std::overflow_error("invalid percentage");
      std::string_view number(buffer, end.ptr - buffer);
      out << number;
      if (number.find('.') == number.npos)
        out << ".0";
    }
    out << ',' << csv_cell(role.top_destination) << ','
        << bool_text(role.feeder) << ',' << bool_text(role.master) << ','
        << role.label << '\n';
  }
  out.close();
  return roles.size();
}
} // namespace tradeswift::funds
