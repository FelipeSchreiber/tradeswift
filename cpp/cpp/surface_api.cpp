#include "surface_api.hpp"
#include "black_scholes.hpp"
#include "market_surface.hpp"
#include "numpy_random.hpp"
#include "volatility_models.hpp"
#include "../third_party/nlohmann/json.hpp"

#include <algorithm>
#include <array>
#include <cerrno>
#include <cmath>
#include <cstdlib>
#include <iostream>
#include <limits>
#include <stdexcept>

namespace tradeswift {
namespace {
using Json = nlohmann::ordered_json;

void error(Json& errors, const char* type, Json loc, const char* message, const Json& input) {
  errors.push_back({{"type", type}, {"loc", std::move(loc)}, {"msg", message}, {"input", input}});
}

bool read_number(const Json& value, double& out, Json& errors, const char* name) {
  if (value.is_number()) out = value.get<double>();
  else if (value.is_boolean()) out = value.get<bool>() ? 1 : 0;
  else if (value.is_string()) {
    const std::string text = value.get<std::string>();
    char* end = nullptr;
    out = std::strtod(text.c_str(), &end);
    while (end && (*end == ' ' || *end == '\t' || *end == '\n' || *end == '\r')) ++end;
    if (end == text.c_str() || !end || *end) {
      error(errors, "float_parsing", {"body", name},
            "Input should be a valid number, unable to parse string as a number", value);
      return false;
    }
  } else {
    error(errors, "float_type", {"body", name}, "Input should be a valid number", value);
    return false;
  }
  return true;
}

bool read_seed(const Json& value, std::uint64_t& seed, bool& negative, bool& minus_one, Json& errors) {
  long double number = 0;
  if (value.is_boolean()) number = value.get<bool>() ? 1 : 0;
  else if (value.is_number_unsigned()) {
    seed = value.get<std::uint64_t>();
    return true;
  } else if (value.is_number_integer()) number = value.get<std::int64_t>();
  else if (value.is_number_float()) number = value.get<double>();
  else if (value.is_string()) {
    const auto text = value.get<std::string>();
    char* end = nullptr;
    errno = 0;
    number = std::strtold(text.c_str(), &end);
    while (end && (*end == ' ' || *end == '\t' || *end == '\n' || *end == '\r')) ++end;
    if (end == text.c_str() || !end || *end || errno == ERANGE || !std::isfinite(number)) {
      error(errors, "int_parsing", {"body", "seed"},
            "Input should be a valid integer, unable to parse string as an integer", value);
      return false;
    }
  } else {
    error(errors, "int_type", {"body", "seed"}, "Input should be a valid integer", value);
    return false;
  }
  if (!std::isfinite(number) || std::trunc(number) != number) {
    error(errors, "int_from_float", {"body", "seed"},
          "Input should be a valid integer, got a number with a fractional part", value);
    return false;
  }
  if (number < 0) {
    negative = true;
    minus_one = number == -1;
    return true;
  }
  if (number > static_cast<long double>(std::numeric_limits<std::uint64_t>::max()))
    throw std::out_of_range("seed exceeds supported 64-bit range");
  seed = static_cast<std::uint64_t>(number);
  return true;
}

double rounded(double value, double factor) {
  const double result = std::nearbyint(value * factor) / factor;
  if (!std::isfinite(result)) throw std::overflow_error("rounded surface value is non-finite");
  return result;
}

Json build_response(const MarketParameters& p, bool extended) {
  const auto points = extended ? simulate_market_surface(p) : simulate_options_surface(p);
  Json result;
  result["params"] = {{"spot", p.spot}, {"rd", p.domestic_rate}, {"rf", p.foreign_rate},
                      {"seed", p.seed}, {"noise_bps", p.noise_bps}};
  result["ks"] = Json::array(); result["Ts"] = Json::array(); result["z"] = Json::array();
  result["points"] = Json::array(); result["atm"] = Json::array(); result["tenors"] = Json::array();
  for (std::size_t i = 0; i < points.size(); ++i) {
    const auto& point = points[i];
    if (i < 9) result["ks"].push_back(rounded(point.log_moneyness, 10000));
    if (i % 9 == 0) {
      result["Ts"].push_back(point.time);
      result["tenors"].push_back(point.tenor);
      result["z"].push_back(Json::array());
    }
    result["z"][i / 9].push_back(point.implied_volatility);
    result["points"].push_back({{"tenor", point.tenor}, {"T", point.time},
      {"F", rounded(point.forward, 10000)}, {"k", rounded(point.log_moneyness, 10000)},
      {"K", rounded(point.strike, 10000)}, {"iv", rounded(point.implied_volatility, 1000000)}});
    if (i % 9 == 4)
      result["atm"].push_back({{"tenor", point.tenor}, {"T", point.time}, {"iv", point.implied_volatility}});
  }
  return result;
}

Json build_observed_response(const MarketParameters& p, bool minus_one) {
  if (p.spot == 0) throw std::invalid_argument("spot must be nonzero");
  if (!minus_one && p.seed == std::numeric_limits<std::uint64_t>::max())
    throw std::out_of_range("incremented seed exceeds supported range");
  MarketParameters grid_parameters = p;
  grid_parameters.noise_bps = 0;
  const auto grid = simulate_market_surface(grid_parameters);
  if (p.noise_bps < 0 || !std::isfinite(p.noise_bps))
    throw std::invalid_argument("noise scale must be finite and non-negative");
  NumpyRandom random(minus_one ? 0 : p.seed + 1);
  Json result;
  for (const char* key : {"ks", "Ts", "z", "tenors", "points", "smile"})
    result[key] = Json::array();
  constexpr std::array<std::pair<const char*, double>, 7> targets{{
      {"c5", .05}, {"c10", .10}, {"c25", .25}, {"atm", .50},
      {"p25", .75}, {"p10", .90}, {"p5", .95}}};
  for (std::size_t base = 0; base < grid.size(); base += 9) {
    const auto& first = grid[base];
    std::array<double, 9> ivs{};
    Json zrow = Json::array();
    result["Ts"].push_back(first.time);
    result["tenors"].push_back(first.tenor);
    for (std::size_t i = 0; i < 9; ++i) {
      const auto& point = grid[base + i];
      const char* option = point.log_moneyness < 0 ? "put" : "call";
      const double true_iv = volatility_models::market_volatility(point.log_moneyness, point.time);
      double price = black_scholes::gk_price(p.spot, point.strike, point.time,
          p.domestic_rate, p.foreign_rate, true_iv, option);
      price *= 1 + random.normal() * (p.noise_bps / 10000);
      double iv = black_scholes::implied_vol(price, p.spot, point.strike, point.time,
          p.domestic_rate, p.foreign_rate, option);
      if (!std::isfinite(iv)) iv = true_iv;
      if (!std::isfinite(price) || !std::isfinite(iv))
        throw std::overflow_error("observed volatility is non-finite");
      ivs[i] = iv;
      zrow.push_back(iv);
      if (base == 0) result["ks"].push_back(rounded(point.log_moneyness, 10000));
      result["points"].push_back({{"tenor", point.tenor}, {"T", point.time},
          {"k", rounded(point.log_moneyness, 10000)}, {"K", rounded(point.strike, 10000)},
          {"option", option}, {"price", rounded(price, 100000)},
          {"iv", rounded(iv, 1000000)}});
    }
    result["z"].push_back(std::move(zrow));
    std::array<std::pair<double, double>, 201> deltas;
    for (std::size_t i = 0; i < deltas.size(); ++i) {
      const double k = i == 200 ? .22 : -.22 + static_cast<double>(i) * (.44 / 200);
      const double index = static_cast<double>(i) * 8 / 200;
      const auto left = std::min(static_cast<std::size_t>(index), std::size_t{7});
      const double iv = ivs[left] + (index - left) * (ivs[left + 1] - ivs[left]);
      const double delta = black_scholes::gk_delta(p.spot, first.forward * std::exp(k),
          first.time, p.domestic_rate, p.foreign_rate, iv, "call");
      if (!std::isfinite(delta)) throw std::overflow_error("smile delta is non-finite");
      deltas[i] = {delta, iv};
    }
    std::sort(deltas.begin(), deltas.end(),
              [](const auto& a, const auto& b) { return a.first < b.first; });
    Json smile = {{"tenor", first.tenor}, {"T", first.time},
                  {"du", static_cast<int>(std::nearbyint(first.time * 252))}};
    for (const auto& [name, target] : targets) {
      if (target < deltas.front().first || target > deltas.back().first) {
        smile[name] = nullptr;
        continue;
      }
      const auto upper = std::upper_bound(deltas.begin(), deltas.end(), target,
          [](double value, const auto& item) { return value < item.first; });
      if (upper == deltas.begin()) smile[name] = rounded(upper->second, 1000000);
      else if (upper == deltas.end()) smile[name] = rounded(deltas.back().second, 1000000);
      else {
        const auto& low = *(upper - 1);
        const double weight = (target - low.first) / (upper->first - low.first);
        smile[name] = rounded(low.second + weight * (upper->second - low.second), 1000000);
      }
    }
    result["smile"].push_back(std::move(smile));
  }
  return result;
}
}  // namespace

EvaluationResponse market_response(const std::string& body, bool json_input, bool observed, bool extended) {
  try {
    Json errors = Json::array();
    if (body.empty()) {
      error(errors, "missing", {"body"}, "Field required", nullptr);
      return {422, Json({{"detail", errors}}).dump()};
    }
    const Json input = json_input ? Json::parse(body) : Json(body);
    if (!input.is_object()) {
      error(errors, "model_attributes_type", {"body"},
            "Input should be a valid dictionary or object to extract fields from", input);
      return {422, Json({{"detail", errors}}).dump()};
    }
    MarketParameters p;
    bool negative = false;
    bool minus_one = false;
    if (input.contains("spot")) read_number(input["spot"], p.spot, errors, "spot");
    if (input.contains("rd")) read_number(input["rd"], p.domestic_rate, errors, "rd");
    if (input.contains("rf")) read_number(input["rf"], p.foreign_rate, errors, "rf");
    if (input.contains("seed")) read_seed(input["seed"], p.seed, negative, minus_one, errors);
    if (input.contains("noise_bps")) read_number(input["noise_bps"], p.noise_bps, errors, "noise_bps");
    if (!errors.empty()) return {422, Json({{"detail", errors}}).dump()};
    if (negative && !(observed && minus_one))
      throw std::invalid_argument("seed must be non-negative");
    return {200, (observed ? build_observed_response(p, minus_one) : build_response(p, extended)).dump()};
  } catch (const Json::parse_error& exception) {
    std::size_t pos = exception.byte ? exception.byte - 1 : 0;
    if (pos > body.size()) pos = body.size();
    const char* reason = body == "{" ? "Expecting property name enclosed in double quotes" : "Expecting value";
    if (body == "{") pos = 1;
    Json issue = {{"type","json_invalid"}, {"loc",Json::array({"body",pos})},
                  {"msg","JSON decode error"}, {"input",Json::object()}, {"ctx",{{"error",reason}}}};
    return {422, Json({{"detail",Json::array({issue})}}).dump()};
  } catch (const std::exception& exception) {
    std::cerr << "Market generation failed: " << exception.what() << '\n';
    return {500, "Internal Server Error"};
  }
}
std::string market_defaults(bool extended) {
  const MarketParameters p;
  Json names = Json::array();
  for (const auto& entry : extended ? market_tenors() : options_tenors())
    names.push_back(entry.first);
  return Json({{"market", {{"spot", p.spot}, {"rd", p.domestic_rate}, {"rf", p.foreign_rate},
                           {"seed", p.seed}, {"noise_bps", p.noise_bps}}}, {"tenors", names}}).dump();
}

EvaluationResponse surface_response(const std::string& body, bool json_input, bool extended) {
  return market_response(body, json_input, false, extended);
}
EvaluationResponse observed_vol_response(const std::string& body, bool json_input) {
  return market_response(body, json_input, true, false);
}
}  // namespace tradeswift
