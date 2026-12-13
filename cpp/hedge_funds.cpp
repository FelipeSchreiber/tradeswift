#include "hedge_funds.hpp"
#include "csv.hpp"
#include "../third_party/nlohmann/json.hpp"

#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

namespace tradeswift {
namespace {
using J = nlohmann::json;

bool valid_date(const std::string& date) {
  if (date.size() != 10 || date[4] != '-' || date[7] != '-') return false;
  for (std::size_t i = 0; i < date.size(); ++i)
    if (i != 4 && i != 7 && (date[i] < '0' || date[i] > '9')) return false;
  int year = std::stoi(date.substr(0, 4));
  int month = std::stoi(date.substr(5, 2));
  int day = std::stoi(date.substr(8, 2));
  if (year < 1 || month < 1 || month > 12) return false;
  const int days[] = {31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};
  int limit = days[month - 1];
  if (month == 2 && year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) ++limit;
  return day >= 1 && day <= limit;
}
}

EvaluationResponse hedge_fund_aum_response() {
  try {
    const char* configured = std::getenv("TRADESWIFT_HEDGE_FUNDS_DIRECTORY");
    const std::filesystem::path directory =
        configured ? configured : "data/processors/funds";
    const auto path = directory / "index_master_aum_weighted_pct.csv";
    const J empty = {{"title", "Quant Sector AUM"}, {"series", J::object()}};
    if (!std::filesystem::exists(path)) {
      std::cerr << "hedge fund AUM data not found: " << path << '\n';
      return {200, empty.dump()};
    }
    std::ifstream file(path, std::ios::binary);
    if (!file) throw std::runtime_error("cannot open AUM CSV: " + path.string());
    const std::string content((std::istreambuf_iterator<char>(file)), {});
    if (file.bad()) throw std::runtime_error("cannot read AUM CSV: " + path.string());
    auto rows = parse_csv(content);
    rows.erase(std::remove_if(rows.begin(), rows.end(), [](const auto& row) {
      return row.size() == 1 && row.front().empty();
    }), rows.end());
    if (rows.empty()) throw std::invalid_argument("empty AUM CSV");
    const auto& header = rows.front();
    const auto date = std::find(header.begin(), header.end(), "DT_COMPTC");
    const auto value = std::find(header.begin(), header.end(), "VL_PATRIM_LIQ");
    if (rows.size() == 1 || date == header.end() || value == header.end())
      return {200, empty.dump()};
    const auto date_column = static_cast<std::size_t>(date - header.begin());
    const auto value_column = static_cast<std::size_t>(value - header.begin());
    std::vector<std::pair<std::string, double>> points;
    for (std::size_t i = 1; i < rows.size(); ++i) {
      if (rows[i].size() <= std::max(date_column, value_column) ||
          !valid_date(rows[i][date_column]))
        throw std::invalid_argument("invalid AUM date or row");
      const auto& text = rows[i][value_column];
      std::size_t consumed = 0;
      double amount = std::stod(text, &consumed);
      while (consumed < text.size() &&
             std::isspace(static_cast<unsigned char>(text[consumed]))) ++consumed;
      if (consumed != text.size() || !std::isfinite(amount))
        throw std::invalid_argument("invalid AUM value");
      points.emplace_back(rows[i][date_column], amount / 1e9);
    }
    std::stable_sort(points.begin(), points.end(),
                     [](const auto& a, const auto& b) { return a.first < b.first; });
    J dates = J::array(), values = J::array();
    for (const auto& point : points) {
      dates.push_back(point.first);
      values.push_back(point.second);
    }
    return {200, J({{"title", "Quant Sector AUM Over Time"},
                    {"series", {{"AUM", {{"dates", dates}, {"values", values}}}}}}).dump()};
  } catch (const std::exception& error) {
    std::cerr << "hedge fund AUM endpoint failed: " << error.what() << '\n';
    return {500, "Internal Server Error"};
  }
}
}
