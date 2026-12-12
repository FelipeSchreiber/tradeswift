#include "surface_api.hpp"
#include "market_surface.hpp"
#include "../third_party/nlohmann/json.hpp"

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

bool read_seed(const Json& value, std::uint64_t& seed, bool& negative, Json& errors) {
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

Json build_response(const MarketParameters& p) {
  const auto points = simulate_market_surface(p);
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
}  // namespace

EvaluationResponse surface_response(const std::string& body, bool json_input) {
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
    if (input.contains("spot")) read_number(input["spot"], p.spot, errors, "spot");
    if (input.contains("rd")) read_number(input["rd"], p.domestic_rate, errors, "rd");
    if (input.contains("rf")) read_number(input["rf"], p.foreign_rate, errors, "rf");
    if (input.contains("seed")) read_seed(input["seed"], p.seed, negative, errors);
    if (input.contains("noise_bps")) read_number(input["noise_bps"], p.noise_bps, errors, "noise_bps");
    if (!errors.empty()) return {422, Json({{"detail", errors}}).dump()};
    if (negative) throw std::invalid_argument("seed must be non-negative");
    return {200, build_response(p).dump()};
  } catch (const Json::parse_error& exception) {
    std::size_t pos = exception.byte ? exception.byte - 1 : 0;
    if (pos > body.size()) pos = body.size();
    const char* reason = body == "{" ? "Expecting property name enclosed in double quotes" : "Expecting value";
    if (body == "{") pos = 1;
    Json issue = {{"type","json_invalid"}, {"loc",Json::array({"body",pos})},
                  {"msg","JSON decode error"}, {"input",Json::object()}, {"ctx",{{"error",reason}}}};
    return {422, Json({{"detail",Json::array({issue})}}).dump()};
  } catch (const std::exception& exception) {
    std::cerr << "Market surface generation failed: " << exception.what() << '\n';
    return {500, "Internal Server Error"};
  }
}
}  // namespace tradeswift
