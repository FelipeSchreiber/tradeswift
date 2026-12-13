#include "evaluation.hpp"
#include "strategy_object.hpp"
#include "../third_party/nlohmann/json.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdlib>
#include <ctime>
#include <iomanip>
#include <iostream>
#include <limits>
#include <map>
#include <numeric>
#include <sstream>
#include <string>
#include <vector>

namespace tradeswift {
namespace {
using J = nlohmann::ordered_json;
struct Point { std::string date; double value; };

void error(J& errors, const char* type, J loc, const std::string& msg,
           const J& input, J ctx = nullptr) {
  J item = {{"type", type}, {"loc", std::move(loc)}, {"msg", msg}, {"input", input}};
  if (!ctx.is_null()) item["ctx"] = std::move(ctx);
  errors.push_back(std::move(item));
}
J location(const J& base, const J& part) {
  J result = base;
  result.push_back(part);
  return result;
}
void missing(J& errors, const J& loc, const J& parent) {
  error(errors, "missing", loc, "Field required", parent);
}
void extras(J& errors, const J& obj, const J& loc, const std::vector<std::string>& allowed) {
  for (auto it = obj.begin(); it != obj.end(); ++it)
    if (std::find(allowed.begin(), allowed.end(), it.key()) == allowed.end())
      error(errors, "extra_forbidden", location(loc, it.key()),
            "Extra inputs are not permitted", it.value());
}

bool number(const J& input, double& value, J& errors, const J& loc, bool validate_return) {
  if (input.is_number()) value = input.get<double>();
  else if (input.is_boolean()) value = input.get<bool>() ? 1 : 0;
  else if (input.is_string()) {
    const auto text = input.get<std::string>();
    const char* begin = text.c_str();
    char* end = nullptr;
    value = std::strtod(begin, &end);
    while (end && (*end == ' ' || *end == '\t' || *end == '\n' || *end == '\r')) ++end;
    if (begin == end || !end || *end) {
      error(errors, "float_parsing", loc, "Input should be a valid number, unable to parse string as a number", input);
      return false;
    }
  } else {
    error(errors, "float_type", loc, "Input should be a valid number", input);
    return false;
  }
  if (validate_return && (!std::isfinite(value) || value <= -1)) {
    const std::string message = !std::isfinite(value)
        ? "retorno deve ser um número finito"
        : "retorno simples deve ser maior que -1 (-100%)";
    error(errors, "value_error", loc, "Value error, " + message, input, {{"error", J::object()}});
    return false;
  }
  return true;
}

bool date_value(const J& input, std::string& date, J& errors, const J& loc) {
  double timestamp = 0;
  bool numeric = input.is_number();
  if (numeric) timestamp = input.get<double>();
  else if (input.is_string()) {
    const auto text = input.get<std::string>();
    char* end = nullptr;
    timestamp = std::strtod(text.c_str(), &end);
    numeric = end != text.c_str() && *end == '\0';
  }
  if (numeric) {
    if (std::abs(timestamp) > 2e10) timestamp /= 1000;
    if (!std::isfinite(timestamp) || timestamp < -62135596800.0 || timestamp >= 253402300800.0) {
      error(errors, "date_from_datetime_parsing", loc,
            "Input should be a valid date or datetime, dates after 9999 are not supported as unix timestamps",
            input, {{"error","dates after 9999 are not supported as unix timestamps"}});
      return false;
    }
    if (std::fmod(timestamp, 86400.0) != 0) {
      error(errors, "date_from_datetime_inexact", loc,
            "Datetimes provided to dates should have zero time - e.g. be exact dates", input);
      return false;
    }
    auto time = static_cast<std::time_t>(timestamp);
    std::tm utc{};
    if (!gmtime_r(&time, &utc)) {
      error(errors, "date_type", loc, "Input should be a valid date", input);
      return false;
    }
    std::ostringstream formatted;
    formatted << std::setfill('0') << std::setw(4) << utc.tm_year + 1900 << '-'
              << std::setw(2) << utc.tm_mon + 1 << '-' << std::setw(2) << utc.tm_mday;
    date = formatted.str();
    return true;
  }
  if (!input.is_string()) {
    error(errors, "date_type", loc, "Input should be a valid date", input);
    return false;
  }
  const std::string s = input.get<std::string>();
  std::string why;
  if (s.size() < 10) why = "input is too short";
  else if (s[4] != '-' || s[7] != '-') why = "invalid date separator, expected `-`";
  else {
    for (int i : {0, 1, 2, 3, 5, 6, 8, 9})
      if (s[i] < '0' || s[i] > '9') {
        why = i < 4 ? "invalid character in year" :
              i < 7 ? "invalid character in month" : "invalid character in day";
        break;
      }
    if (why.empty()) {
      int y = std::stoi(s.substr(0, 4)), m = std::stoi(s.substr(5, 2)), d = std::stoi(s.substr(8, 2));
      const bool leap = y % 4 == 0 && (y % 100 != 0 || y % 400 == 0);
      const int days[] = {0,31,leap ? 29 : 28,31,30,31,30,31,31,30,31,30,31};
      if (y == 0) why = "year 0 is out of range";
      else if (m < 1 || m > 12) why = "month value is outside expected range of 1-12";
      else if (d < 1 || d > days[m]) why = "day value is outside expected range";
      else if (s.size() > 10) {
        if (std::string("Tt_ ").find(s[10]) == std::string::npos)
          why = "invalid datetime separator, expected `T`, `t`, `_` or space";
        else if (s.size() < 16) why = "input is too short";
        else {
          auto two_digits = [&](std::size_t pos) {
            return s[pos] >= '0' && s[pos] <= '9' && s[pos+1] >= '0' && s[pos+1] <= '9';
          };
          if (!two_digits(11)) why = "invalid character in hour";
          else if (s[13] != ':') why = "invalid time separator, expected `:`";
          else if (!two_digits(14)) why = "invalid character in minute";
          else {
            int hour = std::stoi(s.substr(11,2)), minute = std::stoi(s.substr(14,2)), second = 0;
            bool fractional_nonzero = false;
            std::size_t pos = 16;
            if (hour > 23) why = "hour value is outside expected range of 0-23";
            else if (minute > 59) why = "minute value is outside expected range of 0-59";
            if (why.empty() && pos < s.size() && s[pos] == ':') {
              ++pos;
              if (pos + 2 > s.size()) why = "input is too short";
              else if (!two_digits(pos)) why = "invalid character in second";
              else {
                second = std::stoi(s.substr(pos,2)); pos += 2;
                if (second > 59) why = "second value is outside expected range of 0-59";
              }
            }
            if (why.empty() && pos < s.size() && s[pos] == '.') {
              ++pos;
              const std::size_t first = pos;
              while (pos < s.size() && s[pos] >= '0' && s[pos] <= '9')
                fractional_nonzero |= s[pos++] != '0';
              if (pos == first) why = "invalid second fraction";
            }
            if (why.empty() && pos < s.size()) {
              if (s[pos] == 'Z' || s[pos] == 'z') ++pos;
              else if (s[pos] == '+' || s[pos] == '-') {
                ++pos;
                if (pos + 2 > s.size() || !two_digits(pos)) why = "invalid timezone sign";
                else {
                  int tz_hour = std::stoi(s.substr(pos,2)); pos += 2;
                  if (pos < s.size() && s[pos] == ':') ++pos;
                  if (pos + 2 > s.size() || !two_digits(pos)) why = "input is too short";
                  else {
                    int tz_min = std::stoi(s.substr(pos,2)); pos += 2;
                    if (tz_min > 59) why = "timezone minute value is outside expected range of 0-59";
                    else if (tz_hour > 23) why = "timezone hour value is outside expected range of 0-23";
                  }
                }
              }
              if (why.empty() && pos != s.size())
                why = "unexpected extra characters at the end of the input";
            }
            if (why.empty() && (hour || minute || second || fractional_nonzero)) {
              error(errors, "date_from_datetime_inexact", loc,
                    "Datetimes provided to dates should have zero time - e.g. be exact dates", input);
              return false;
            }
          }
        }
      }
    }
  }
  if (!why.empty()) {
    error(errors, "date_from_datetime_parsing", loc,
          "Input should be a valid date or datetime, " + why, input, {{"error", why}});
    return false;
  }
  date = s.substr(0, 10);
  return true;
}

bool validate(const J& obj, J& errors, std::vector<Point>& points) {
  const J root = J::array({"body"});
  if (!obj.is_object()) {
    error(errors, "model_attributes_type", root,
          "Input should be a valid dictionary or object to extract fields from", obj);
    return false;
  }
  for (const auto* key : {"id", "name", "model", "description"}) {
    if (!obj.contains(key)) {
      if (std::string(key) != "description") missing(errors, location(root, key), obj);
    } else if (!obj[key].is_string()) {
      error(errors, "string_type", location(root, key), "Input should be a valid string", obj[key]);
    }
  }
  if (obj.contains("params")) {
    const auto& params = obj["params"];
    if (!params.is_object())
      error(errors, "dict_type", location(root, "params"), "Input should be a valid dictionary", params);
    else for (auto it = params.begin(); it != params.end(); ++it) {
      double ignored;
      number(it.value(), ignored, errors, location(location(root, "params"), it.key()), false);
    }
  }
  if (!obj.contains("returns")) missing(errors, location(root, "returns"), obj);
  else if (!obj["returns"].is_array())
    error(errors, "list_type", location(root, "returns"), "Input should be a valid list", obj["returns"]);
  else {
    const auto& values = obj["returns"];
    const auto before = errors.size();
    for (std::size_t i = 0; i < values.size(); ++i) {
      const auto& item = values[i];
      auto loc = location(location(root, "returns"), i);
      if (!item.is_object()) {
        error(errors, "model_attributes_type", loc,
              "Input should be a valid dictionary or object to extract fields from", item);
        continue;
      }
      Point point;
      bool good_date = false, good_return = false;
      if (!item.contains("date")) missing(errors, location(loc, "date"), item);
      else good_date = date_value(item["date"], point.date, errors, location(loc, "date"));
      const char* key = item.contains("return") ? "return" : "ret";
      if (!item.contains(key)) missing(errors, location(loc, "return"), item);
      else good_return = number(item[key], point.value, errors, location(loc, key), true);
      extras(errors, item, loc, {"date", key});
      if (good_date && good_return) points.push_back(point);
    }
    if (values.size() < 2 && errors.size() == before) {
      const auto n = values.size();
      error(errors, "too_short", location(root, "returns"),
            "List should have at least 2 items after validation, not " + std::to_string(n),
            values, {{"field_type","List"},{"min_length",2},{"actual_length",n}});
    }
  }
  extras(errors, obj, root, {"id","name","model","description","params","returns"});
  if (errors.empty()) {
    for (std::size_t i = 1; i < points.size(); ++i) {
      if (points[i].date <= points[i-1].date) {
        error(errors, "value_error", root,
              "Value error, datas de 'returns' devem ser estritamente crescentes e sem duplicatas (" +
              points[i-1].date + " seguido de " + points[i].date + ")",
              obj, {{"error", J::object()}});
        break;
      }
    }
  }
  return errors.empty();
}

double pairwise_sum(const double* data, std::size_t n) {
  if (n < 8) {
    double sum = -0.0;
    for (std::size_t i = 0; i < n; ++i) sum += data[i];
    return sum;
  }
  if (n <= 128) {
    std::array<double, 8> sums;
    for (std::size_t i = 0; i < 8; ++i) sums[i] = data[i];
    std::size_t i = 8;
    for (; i + 7 < n; i += 8)
      for (std::size_t j = 0; j < 8; ++j) sums[j] += data[i+j];
    double result = ((sums[0]+sums[1])+(sums[2]+sums[3])) +
                    ((sums[4]+sums[5])+(sums[6]+sums[7]));
    for (; i < n; ++i) result += data[i];
    return result;
  }
  const std::size_t half = (n / 2) & ~std::size_t(7);
  return pairwise_sum(data, half) + pairwise_sum(data + half, n - half);
}
double sum(const std::vector<double>& r) { return pairwise_sum(r.data(), r.size()); }

double sample_std(const std::vector<double>& r) {
  if (r.size() < 2) return 0;
  const double mean = sum(r) / r.size();
  std::vector<double> squares;
  squares.reserve(r.size());
  for (double x : r) squares.push_back((x - mean) * (x - mean));
  return std::sqrt(sum(squares) / (r.size() - 1));
}

J metrics(const std::vector<double>& r) {
  const auto n = r.size();
  double eq = 1, peak = 0, mdd = 0, gains = 0, losses = 0;
  std::vector<double> neg;
  for (double x : r) {
    eq *= 1 + x;
    peak = std::max(peak, eq);
    mdd = std::min(mdd, eq / peak - 1);
    if (x > 0) gains += x;
    if (x < 0) { losses -= x; neg.push_back(x); }
  }
  const double mean = sum(r) / n;
  const double daily = sample_std(r), vol = daily * std::sqrt(252.0);
  const double down = sample_std(neg) * std::sqrt(252.0);
  const double ann = std::pow(eq, 252.0 / n) - 1;
  auto sorted = r;
  std::sort(sorted.begin(), sorted.end());
  const double index = 0.05 * (n - 1);
  const auto left = static_cast<std::size_t>(index);
  const double var = sorted[left] + (sorted[std::min(left + 1, n - 1)] - sorted[left]) * (index - left);
  double tail_sum = 0;
  std::size_t tail_n = 0, hits = 0;
  double m2 = 0, m3 = 0, m4 = 0;
  for (double x : r) {
    if (x <= var) { tail_sum += x; ++tail_n; }
    if (x > 0) ++hits;
    const double d = x - mean, d2 = d * d;
    m2 += d2; m3 += d2 * d; m4 += d2 * d2;
  }
  m2 /= n; m3 /= n; m4 /= n;
  const bool flat = m2 <= std::pow(std::numeric_limits<double>::epsilon() * mean, 2);
  const double nan = std::numeric_limits<double>::quiet_NaN();
  return {{"n",n},{"total_return",eq-1},{"ann_return",ann},{"ann_vol",vol},
          {"sharpe",vol > 0 ? ann/vol : 0},{"sortino",down > 0 ? ann/down : 0},
          {"calmar",mdd < 0 ? ann/std::abs(mdd) : 0},{"max_drawdown",mdd},
          {"mdd_vol",vol > 0 ? std::abs(mdd)/vol : 0},{"var",var},{"cvar",tail_sum/tail_n},
          {"hit_ratio",static_cast<double>(hits)/n},{"omega",losses > 0 ? gains/losses : std::numeric_limits<double>::infinity()},
          {"skew",n > 2 ? (flat ? nan : m3/std::pow(m2, 1.5)) : 0},
          {"kurtosis",n > 3 ? (flat ? nan : m4/(m2*m2)-3) : 0},
          {"best",sorted.back()},{"worst",sorted.front()},{"mean_daily",mean},{"vol_daily",daily}};
}

bool finite_json(const J& j) {
  if (j.is_number_float()) return std::isfinite(j.get<double>());
  if (j.is_structured()) for (const auto& v : j) if (!finite_json(v)) return false;
  return true;
}

J calculate(const J& obj, const std::vector<Point>& points) {
  std::vector<double> returns, equity, drawdown;
  J dates = J::array();
  double current = 1, peak = 0;
  for (const auto& p : points) {
    returns.push_back(p.value);
    dates.push_back(p.date);
    current *= 1 + p.value;
    peak = std::max(current, peak);
    equity.push_back(current);
    drawdown.push_back(current / peak - 1);
  }
  std::vector<J> episodes;
  peak = equity.front();
  std::size_t start = 0;
  bool active = false;
  auto add_episode = [&](std::size_t end, bool recovered) {
    double low = *std::min_element(equity.begin()+start, equity.begin()+end);
    double depth = std::nearbyint((low / peak - 1) * 1000000) / 10000;
    episodes.push_back({{"start",points[start].date},{"depth_pct",depth},
                        {"duration_days",end-start},{"recovered",recovered}});
  };
  for (std::size_t i = 0; i < equity.size(); ++i) {
    if (equity[i] >= peak) {
      if (active) { add_episode(i, true); active = false; }
      peak = equity[i];
    } else if (!active) { start = i; active = true; }
  }
  if (active) add_episode(equity.size(), false);
  auto by_depth = episodes, by_duration = episodes;
  std::stable_sort(by_depth.begin(), by_depth.end(), [](const J& a, const J& b) { return a["depth_pct"].get<double>() < b["depth_pct"].get<double>(); });
  std::stable_sort(by_duration.begin(), by_duration.end(), [](const J& a, const J& b) { return a["duration_days"].get<std::size_t>() > b["duration_days"].get<std::size_t>(); });
  if (by_depth.size() > 10) by_depth.resize(10);
  if (by_duration.size() > 10) by_duration.resize(10);
  auto minmax = std::minmax_element(returns.begin(), returns.end());
  double lo = *minmax.first, hi = *minmax.second;
  if (lo == hi) { lo -= 0.5; hi += 0.5; }
  const double step = (hi - lo) / 50;
  std::array<double, 51> edges;
  for (std::size_t i = 0; i <= 50; ++i) edges[i] = i == 50 ? hi : lo + i * step;
  std::array<std::size_t, 50> counts{};
  for (double x : returns) {
    auto it = std::upper_bound(edges.begin(), edges.end(), x);
    auto bin = it == edges.begin() ? 0 : static_cast<std::size_t>(it - edges.begin() - 1);
    ++counts[std::min<std::size_t>(bin, 49)];
  }
  J centers = J::array(), density = J::array();
  for (std::size_t i = 0; i < 50; ++i) {
    centers.push_back((edges[i] + edges[i+1]) * 0.5);
    density.push_back(static_cast<double>(counts[i]) / (edges[i+1]-edges[i]) / returns.size());
  }
  J periods = J::array();
  for (std::size_t i = 0; i < points.size();) {
    const std::string year = points[i].date.substr(0,4);
    std::vector<double> group;
    while (i < points.size() && points[i].date.substr(0,4) == year) group.push_back(points[i++].value);
    periods.push_back({{"period",std::to_string(std::stoi(year))},{"metrics",metrics(group)}});
  }
  J total = metrics(returns);
  periods.push_back({{"period","Total"},{"metrics",total}});
  return {{"dates",dates},{"equity",equity},{"drawdown",drawdown},{"returns",returns},
          {"worst_drawdowns",by_depth},{"worst_underwater",by_duration},
          {"hist",{{"x",centers},{"density",density}}},{"metrics",total},{"by_period",periods},
          {"id",obj["id"]},{"name",obj["name"]},{"model",obj["model"]}};
}
}

EvaluationResponse evaluate(const std::string& body, bool json_input) {
  try {
    if (body.empty())
      return {422, R"({"detail":[{"type":"missing","loc":["body"],"msg":"Field required","input":null}]})"};
    J obj = json_input ? J::parse(body) : J(body);
    J errors = J::array();
    std::vector<Point> points;
    if (!validate(obj, errors, points)) return {422, J({{"detail",errors}}).dump()};
    std::map<std::string, double> params;
    if (obj.contains("params") && obj["params"].is_object()) {
      for (auto it = obj["params"].begin(); it != obj["params"].end(); ++it) {
        double value = 0;
        J ignored = J::array();
        if (number(it.value(), value, ignored, J::array(), false)) params.emplace(it.key(), value);
      }
    }
    std::vector<std::string> dates;
    std::vector<double> returns;
    dates.reserve(points.size());
    returns.reserve(points.size());
    for (const auto& point : points) {
      dates.push_back(point.date);
      returns.push_back(point.value);
    }
    const std::string description = obj.contains("description") ? obj["description"].get<std::string>() : "";
    const auto strategy = make_strategy(obj["id"].get<std::string>(), obj["name"].get<std::string>(),
                                        obj["model"].get<std::string>(), description,
                                        std::move(params), dates, returns);
    points.clear();
    points.reserve(strategy.returns.size());
    for (const auto& point : strategy.returns) points.push_back({point.date, point.value});
    for (const auto& point : points)
      if (point.date < "1677-09-22" || point.date > "2262-04-11") {
        std::cerr << "Strategy evaluation date is outside the supported range\n";
        return {500, "Internal Server Error"};
      }
    J result = calculate(obj, points);
    if (!finite_json(result)) {
      std::cerr << "Strategy evaluation produced non-finite output\n";
      return {500, "Internal Server Error"};
    }
    return {200, result.dump()};
  } catch (const J::parse_error& exception) {
    std::string what = exception.what();
    std::string message = "Expecting value";
    std::size_t offset = std::min(body.size(), exception.byte ? exception.byte - 1 : 0);
    if (what.find("object key") != std::string::npos)
      message = "Expecting property name enclosed in double quotes";
    else if (what.find("object separator") != std::string::npos)
      message = "Expecting ':' delimiter";
    else if (what.find("parsing object -") != std::string::npos ||
             what.find("parsing array -") != std::string::npos)
      message = "Expecting ',' delimiter";
    else if (what.find("missing closing quote") != std::string::npos) {
      message = "Unterminated string starting at";
      const auto quote = body.rfind('"', offset);
      if (quote != std::string::npos) offset = quote;
    } else if (what.find("; expected end of input") != std::string::npos) {
      message = "Extra data";
      while (offset && body[offset-1] != ' ' && body[offset-1] != '\t' &&
             body[offset-1] != '\n' && body[offset-1] != '\r') --offset;
    }
    std::size_t position = 0;
    for (std::size_t i = 0; i < offset; ++i)
      if ((static_cast<unsigned char>(body[i]) & 0xc0) != 0x80) ++position;
    J errors = J::array();
    error(errors, "json_invalid", J::array({"body",position}), "JSON decode error",
          J::object(), {{"error",message}});
    return {422, J({{"detail",errors}}).dump()};
  } catch (const std::exception& exception) {
    std::cerr << "Strategy evaluation failed: " << exception.what() << '\n';
    return {500, "Internal Server Error"};
  }
}
}
