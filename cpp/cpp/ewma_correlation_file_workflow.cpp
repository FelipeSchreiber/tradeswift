#include "ewma_correlation_file_workflow.hpp"
#include "csv.hpp"
#include "technical_indicators.hpp"
#include <algorithm>
#include <charconv>
#include <cmath>
#include <fstream>
#include <iterator>
#include <stdexcept>
#include <unordered_map>
namespace tradeswift::indicators {
namespace {
double close_value(const std::string &text) {
  return text.empty() ? NAN : std::stod(text);
}
auto read(const std::filesystem::path &p) {
  std::ifstream in(p, std::ios::binary);
  if (!in)
    throw std::runtime_error("Cannot open correlation input: " + p.string());
  return tradeswift::parse_csv(
      std::string((std::istreambuf_iterator<char>(in)), {}));
}
std::string esc(const std::string &s) {
  if (s.find_first_of(",\"\r\n") == std::string::npos)
    return s;
  std::string o = "\"";
  for (char c : s) {
    o.push_back(c);
    if (c == '"')
      o.push_back('"');
  }
  o.push_back('"');
  return o;
}
std::string num(double v) {
  char b[64];
  auto r = std::to_chars(b, b + sizeof(b), v, std::chars_format::general);
  if (r.ec != std::errc{})
    throw std::runtime_error("Cannot format correlation value");
  std::string s(b, r.ptr);
  if (s.find_first_of(".eE") == std::string::npos)
    s += ".0";
  return s;
}
} // namespace
std::size_t process_ewma_correlation_csv(const std::filesystem::path &lp,
                                         const std::filesystem::path &rp,
                                         const std::filesystem::path &op,
                                         int span) {
  const auto left = read(lp), right = read(rp);
  if (left.empty() || right.empty())
    throw std::invalid_argument("Correlation CSV input is empty");
  auto col = [](const std::vector<std::string> &h, const std::string &n) {
    const auto i = std::find(h.begin(), h.end(), n);
    if (i == h.end())
      throw std::invalid_argument("Missing correlation CSV column: " + n);
    return static_cast<std::size_t>(i - h.begin());
  };
  const auto ld = col(left[0], "date"), lc = col(left[0], "C"),
             rd = col(right[0], "date"), rc = col(right[0], "C");
  std::unordered_map<std::string, std::vector<const std::vector<std::string> *>>
      by_date;
  for (std::size_t i = 1; i < right.size(); ++i)
    if (right[i].size() > std::max(rd, rc))
      by_date[right[i][rd]].push_back(&right[i]);
  std::vector<std::string> dates;
  std::vector<double> close1, close2;
  for (std::size_t i = 1; i < left.size(); ++i) {
    if (left[i].size() <= std::max(ld, lc))
      throw std::invalid_argument("Malformed correlation CSV row");
    for (const auto *r : by_date[left[i][ld]]) {
      dates.push_back(left[i][ld]);
      close1.push_back(close_value(left[i][lc]));
      close2.push_back(close_value((*r)[rc]));
    }
  }
  const auto values =
      tradeswift::technical_indicators::ewma_correlation(close1, close2, span);
  if (op.has_parent_path())
    std::filesystem::create_directories(op.parent_path());
  std::ofstream out(op, std::ios::binary);
  if (!out)
    throw std::runtime_error("Cannot open correlation output: " + op.string());
  out << "date,Correlation\n";
  for (std::size_t i = 0; i < dates.size(); ++i)
    out << esc(dates[i]) << ',' << num(values[i]) << '\n';
  if (!out)
    throw std::runtime_error("Failed writing correlation output");
  return dates.size();
}
} // namespace tradeswift::indicators
