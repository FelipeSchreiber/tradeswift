#include "strategy_simulation.hpp"
#include "numpy_random.hpp"

#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <ctime>
#include <iostream>
#include <map>
#include <random>
#include <regex>
#include <stdexcept>
#include <string>
#include <vector>

namespace tradeswift {
namespace {
using J = nlohmann::json;

std::vector<std::string> dates(int n) {
  std::vector<std::string> result;
  // 2025-12-31 UTC; weekdays only, matching pandas bdate_range.
  std::time_t date = 1767139200;
  while (static_cast<int>(result.size()) < n) {
    std::tm tm{};
    if (!gmtime_r(&date, &tm)) throw std::runtime_error("date out of range");
    if (tm.tm_wday != 0 && tm.tm_wday != 6) {
      char text[11];
      if (!std::strftime(text, sizeof(text), "%Y-%m-%d", &tm))
        throw std::runtime_error("date formatting failed");
      result.emplace_back(text);
    }
    date -= 86400;
  }
  std::reverse(result.begin(), result.end());
  return result;
}

J strategy(const char* id, const char* name, const char* model, const char* description,
           J params, const std::vector<std::string>& days, const std::vector<double>& values) {
  J returns = J::array();
  for (std::size_t i = 0; i < values.size(); ++i) {
    if (!std::isfinite(values[i]) || values[i] <= -1)
      throw std::runtime_error("invalid simulated simple return");
    returns.push_back({{"date", days[i]}, {"return", values[i]}});
  }
  return {{"id", id}, {"name", name}, {"model", model}, {"description", description},
          {"params", std::move(params)}, {"returns", std::move(returns)}};
}

std::string decode(std::string_view text) {
  std::string out;
  auto hex = [](char c) -> int {
    if (c >= '0' && c <= '9') return c - '0';
    if (c >= 'a' && c <= 'f') return c - 'a' + 10;
    if (c >= 'A' && c <= 'F') return c - 'A' + 10;
    return -1;
  };
  for (std::size_t i = 0; i < text.size(); ++i) {
    if (text[i] == '+') out += ' ';
    else if (text[i] == '%' && i + 2 < text.size() &&
             hex(text[i + 1]) >= 0 && hex(text[i + 2]) >= 0) {
      out += static_cast<char>(hex(text[i + 1]) * 16 + hex(text[i + 2]));
      i += 2;
    } else out += text[i];
  }
  return out;
}

void error(J& errors, const std::string& name, const std::string& input,
           const std::string& type, const std::string& message, J ctx = nullptr) {
  J e = {{"type", type}, {"loc", {"query", name}}, {"msg", message}, {"input", input}};
  if (!ctx.is_null()) e["ctx"] = std::move(ctx);
  errors.push_back(std::move(e));
}

void bound(J& errors, const std::string& name, const std::string& input,
           const std::string& type, const std::string& comparison,
           const std::string& op, int limit) {
  error(errors, name, input, type, "Input should be " + comparison + " " +
        std::to_string(limit), {{op, limit}});
}
}

nlohmann::json simulate_strategies(int n, double mu, double sigma, std::uint64_t seed) {
  if (n < 2) throw std::invalid_argument("at least two points required");
  NumpyRandom random(seed);
  const auto days = dates(n);
  constexpr double dt = 1.0 / 252;
  const double drift = (mu - .5 * sigma * sigma) * dt;
  const double diffusion = sigma * std::sqrt(dt);
  const double mean = mu / 252;
  std::vector<double> gbm(n), ou(n), jump(n);
  for (double& value : gbm) value = drift + diffusion * random.normal();
  ou[0] = mean;
  for (int i = 1; i < n; ++i)
    ou[i] = ou[i - 1] + 15 * (mean - ou[i - 1]) * dt + diffusion * random.normal();
  for (double& value : jump) value = drift + diffusion * random.normal();
  std::vector<int> counts(n);
  const double limit = std::exp(-25 * dt);
  for (int& count : counts) {
    double product = 1;
    do { ++count; product *= random.uniform(); } while (product > limit);
    --count;
  }
  for (int i = 0; i < n; ++i)
    jump[i] += counts[i] * -.010 + std::sqrt(counts[i]) * .030 * random.normal();
  return J::array({
    strategy("gbm", "Tendência (GBM)", "Movimento Browniano Geométrico",
             "Retornos i.i.d. gaussianos com tendência e volatilidade constantes.",
             {{"mu", mu}, {"sigma", sigma}}, days, gbm),
    strategy("ou", "Reversão à média (OU)", "Ornstein-Uhlenbeck",
             "Retornos com reversão à média (processo mean-reverting).",
             {{"theta", 15.0}, {"mu", mean}, {"sigma", sigma}}, days, ou),
    strategy("jump", "Difusão com saltos (Merton)", "Merton Jump-Diffusion",
             "Difusão gaussiana com saltos de Poisson — caudas pesadas e assimetria.",
             {{"mu", mu}, {"sigma", sigma}, {"lambda", 25.0}, {"jump_mu", -.010},
              {"jump_sigma", .030}}, days, jump)});
}

EvaluationResponse strategies_response(std::string_view query) {
  try {
    std::map<std::string, std::string> args;
    if (!query.empty() && query.front() == '?') query.remove_prefix(1);
    while (!query.empty()) {
      auto end = query.find('&');
      auto part = query.substr(0, end);
      auto eq = part.find('=');
      args[decode(part.substr(0, eq))] = eq == part.npos ? "" : decode(part.substr(eq + 1));
      if (end == query.npos) break;
      query.remove_prefix(end + 1);
    }
    int n = 3780;
    double mu = .12, sigma = .18;
    J errors = J::array();
    auto it = args.find("pontos");
    if (it != args.end()) {
      const auto& text = it->second;
      static const std::regex integer(R"(^\s*[+-]?[0-9](?:_?[0-9])*(?:\.0(?:_?0)*)?\s*$)");
      if (!std::regex_match(text, integer))
        error(errors, "pontos", text, "int_parsing",
              "Input should be a valid integer, unable to parse string as an integer");
      else {
        std::string clean;
        std::copy_if(text.begin(), text.end(), std::back_inserter(clean), [](char c){ return c != '_'; });
        const double value = std::strtod(clean.c_str(), nullptr);
        if (value > 5040) bound(errors, "pontos", text, "less_than_equal", "less than or equal to", "le", 5040);
        else if (value < 60) bound(errors, "pontos", text, "greater_than_equal", "greater than or equal to", "ge", 60);
        else n = static_cast<int>(value);
      }
    }
    auto number = [&](const char* name, double& value, double min, int max, bool exclusive) {
      auto found = args.find(name);
      if (found == args.end()) return;
      const std::string& text = found->second;
      static const std::regex numeric(R"(^\s*[+-]?(?:(?:[0-9](?:_?[0-9])*(?:\.(?:[0-9](?:_?[0-9])*)?)?|\.[0-9](?:_?[0-9])*)(?:[eE][+-]?[0-9](?:_?[0-9])*)?|inf(?:inity)?|nan)\s*$)", std::regex::icase);
      if (!std::regex_match(text, numeric)) {
        error(errors, name, text, "float_parsing", "Input should be a valid number, unable to parse string as a number");
        return;
      }
      std::string clean;
      std::copy_if(text.begin(), text.end(), std::back_inserter(clean), [](char c){ return c != '_'; });
      value = std::strtod(clean.c_str(), nullptr);
      if (!(value <= max)) bound(errors, name, text, "less_than_equal", "less than or equal to", "le", max);
      else if (exclusive ? !(value > min) : !(value >= min))
        bound(errors, name, text, exclusive ? "greater_than" : "greater_than_equal",
              exclusive ? "greater than" : "greater than or equal to", exclusive ? "gt" : "ge", static_cast<int>(min));
    };
    number("mu", mu, -2, 2, false);
    number("sigma", sigma, 0, 5, true);
    if (!errors.empty()) return {422, J({{"detail", errors}}).dump()};
    std::random_device entropy;
    const std::uint64_t seed = (static_cast<std::uint64_t>(entropy()) << 32) ^ entropy();
    J params = {{"pontos", n}, {"mu", mu}, {"sigma", sigma}};
    J defaults = {{"pontos", 3780}, {"mu", .12}, {"sigma", .18}};
    return {200, J({{"strategies", simulate_strategies(n, mu, sigma, seed)},
                    {"params", params}, {"defaults", defaults}}).dump()};
  } catch (const std::exception& exception) {
    std::cerr << "Strategy simulation failed: " << exception.what() << '\n';
    return {500, "Internal Server Error"};
  }
}
}
