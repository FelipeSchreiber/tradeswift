#include "portfolio_api.hpp"
#include "numpy_random.hpp"
#include "portfolio_optimizer.hpp"
#include "../third_party/nlohmann/json.hpp"

#include <cmath>
#include <cctype>
#include <cstdint>
#include <ctime>
#include <iomanip>
#include <iostream>
#include <limits>
#include <map>
#include <sstream>
#include <stdexcept>
#include <string>
#include <vector>

namespace tradeswift {
namespace {
using J = nlohmann::json;
constexpr std::uint64_t max_days = 10000, max_assets = 500, max_draws = 1000000;

std::string decode(std::string_view text) {
  std::string out;
  auto hex = [](char c) {
    if (c >= '0' && c <= '9') return c - '0';
    if (c >= 'a' && c <= 'f') return c - 'a' + 10;
    if (c >= 'A' && c <= 'F') return c - 'A' + 10;
    return -1;
  };
  for (std::size_t i = 0; i < text.size(); ++i) {
    if (text[i] == '+') out += ' ';
    else if (text[i] == '%' && i + 2 < text.size() &&
             hex(text[i + 1]) >= 0 && hex(text[i + 2]) >= 0) {
      out += static_cast<char>(16 * hex(text[i + 1]) + hex(text[i + 2]));
      i += 2;
    } else out += text[i];
  }
  return out;
}

struct Integer { std::uint64_t value = 0; bool negative = false, overflow = false; };

bool parse_integer(const std::string& text, Integer& result) {
  std::size_t begin = 0, end = text.size();
  while (begin < end && std::isspace(static_cast<unsigned char>(text[begin]))) ++begin;
  while (end > begin && std::isspace(static_cast<unsigned char>(text[end - 1]))) --end;
  if (begin < end && (text[begin] == '+' || text[begin] == '-'))
    result.negative = text[begin++] == '-';
  bool digit = false, previous_digit = false, fraction = false;
  for (std::size_t i = begin; i < end; ++i) {
    const char c = text[i];
    if (c >= '0' && c <= '9') {
      if (fraction && c != '0') return false;
      if (!fraction) {
        const unsigned d = c - '0';
        if (result.value > (std::numeric_limits<std::uint64_t>::max() - d) / 10)
          result.overflow = true;
        else if (!result.overflow) result.value = result.value * 10 + d;
      }
      digit = previous_digit = true;
    } else if (c == '_' && previous_digit && i + 1 < end &&
               text[i + 1] >= '0' && text[i + 1] <= '9') {
      previous_digit = false;
    } else if (c == '.' && !fraction && previous_digit) {
      fraction = true;
      previous_digit = false;
    } else return false;
  }
  return digit && previous_digit;
}

J simulate(std::uint64_t seed, std::size_t count, std::size_t n) {
  if (n == 0 && count != 0) throw std::invalid_argument("empty return series");
  NumpyRandom random(seed);
  constexpr double dt = 1.0 / 252;
  const double root_dt = std::sqrt(dt);
  std::vector<double> market(n), beta(count), mu(count), sigma(count), returns(n);
  for (double& value : market) value = (.08 - .5 * .16 * .16) * dt + .16 * root_dt * random.normal();
  for (double& value : beta) value = .2 + 1.2 * random.uniform();
  for (double& value : mu) value = -.05 + .33 * random.uniform();
  for (double& value : sigma) value = .10 + .35 * random.uniform();
  J assets = J::array();
  for (std::size_t j = 0; j < count; ++j) {
    const double drift = (mu[j] - .5 * sigma[j] * sigma[j]) * dt;
    const double diffusion = sigma[j] * root_dt;
    double capital = 1, sum = 0, m2 = 0;
    for (std::size_t i = 0; i < n; ++i) {
      returns[i] = beta[j] * market[i] + (drift + diffusion * random.normal());
      capital *= 1 + returns[i];
      sum += returns[i];
    }
    const double mean = sum / n;
    for (double value : returns) m2 += (value - mean) * (value - mean);
    const double annual = std::pow(capital, 252.0 / n) - 1;
    const double vol = n > 1 ? std::sqrt(m2 / (n - 1)) * std::sqrt(252.0) : 0;
    const double sharpe = vol > 0 ? annual / vol : 0;
    if (!std::isfinite(annual) || !std::isfinite(vol) || !std::isfinite(sharpe))
      throw std::runtime_error("non-finite asset metrics");
    std::ostringstream name;
    name << 'A' << std::setfill('0') << std::setw(2) << j + 1;
    assets.push_back({{"id", j}, {"name", name.str()}, {"ann_return", annual},
                      {"ann_vol", vol}, {"sharpe", sharpe}, {"beta", beta[j]}});
  }
  J dates = J::array();
  std::time_t date = 1609459200;
  while (dates.size() < n) {
    std::tm tm{};
    if (!gmtime_r(&date, &tm)) throw std::runtime_error("date out of range");
    if (tm.tm_wday != 0 && tm.tm_wday != 6) {
      char text[11];
      if (!std::strftime(text, sizeof(text), "%Y-%m-%d", &tm))
        throw std::runtime_error("date formatting failed");
      dates.push_back(text);
    }
    date += 86400;
  }
  return {{"dates", std::move(dates)}, {"assets", std::move(assets)}};
}
}

EvaluationResponse portfolio_catalog_response() {
  return {200, R"json({"metrics":[{"id":"sharpe","label":"Sharpe","default_direction":"higher"},{"id":"sortino","label":"Sortino","default_direction":"higher"},{"id":"calmar","label":"Calmar","default_direction":"higher"},{"id":"ann_return","label":"Retorno a.a.","default_direction":"higher"},{"id":"total_return","label":"Retorno total","default_direction":"higher"},{"id":"hit_ratio","label":"Hit ratio","default_direction":"higher"},{"id":"ann_vol","label":"Vol a.a.","default_direction":"lower"},{"id":"max_drawdown","label":"Max Drawdown","default_direction":"higher"},{"id":"mdd_vol","label":"MoV (DD/vol)","default_direction":"lower"},{"id":"var","label":"VaR 95%","default_direction":"higher"},{"id":"cvar","label":"CVaR 95%","default_direction":"higher"},{"id":"worst","label":"Pior retorno","default_direction":"higher"}],"algorithms":[{"id":"equal_weight","label":"Pesos iguais (1/N, baseline)"},{"id":"min_variance","label":"Mín. Variância (analítico)"},{"id":"max_sharpe","label":"Máx. Sharpe / tangência (analítico)"},{"id":"slsqp","label":"SLSQP (SQP, gradiente + restrição)"},{"id":"differential_evolution","label":"Evolução Diferencial (global)"},{"id":"random_search","label":"Busca aleatória (Monte Carlo)"}]})json"};
}

EvaluationResponse portfolio_assets_response(std::string_view query) {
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
    Integer seed{7}, count{30}, n{756};
    J errors = J::array();
    auto parse = [&](const char* key, Integer& value) {
      const auto it = args.find(key);
      if (it == args.end()) return;
      value = {};
      if (!parse_integer(it->second, value))
        errors.push_back({{"type", "int_parsing"}, {"loc", {"query", key}},
                          {"msg", "Input should be a valid integer, unable to parse string as an integer"},
                          {"input", it->second}});
    };
    parse("seed", seed);
    parse("n_assets", count);
    parse("n", n);
    if (!errors.empty()) return {422, J({{"detail", errors}}).dump()};
    if (seed.overflow || count.overflow || n.overflow ||
        (seed.negative && seed.value != 0) || (count.negative && count.value != 0) ||
        (n.negative && n.value != 0) || count.value > max_assets || n.value > max_days ||
        (count.value && n.value > max_draws / count.value))
      throw std::invalid_argument("portfolio simulation exceeds limits or has invalid arguments");
    return {200, simulate(seed.value, count.value, n.value).dump()};
  } catch (const std::exception& error) {
    std::cerr << "portfolio asset simulation failed: " << error.what() << '\n';
    return {500, "Internal Server Error"};
  }
}

EvaluationResponse portfolio_optimize_response(std::string_view body) {
  try {
    const auto input = J::parse(body);
    if (!input.is_object() || !input.contains("returns") || !input["returns"].is_array())
      return {422, R"({"detail":"returns must be a two-dimensional array"})"};
    std::vector<std::vector<double>> returns;
    for (const auto& row : input["returns"]) {
      if (!row.is_array()) return {422, R"({"detail":"returns must be a two-dimensional array"})"};
      std::vector<double> values;
      for (const auto& value : row) {
        if (!value.is_number()) return {422, R"({"detail":"returns must contain only numbers"})"};
        values.push_back(value.get<double>());
      }
      returns.push_back(std::move(values));
    }
    const auto metric = input.value("metric", std::string("sharpe"));
    const auto direction = input.value("direction", std::string("higher"));
    const auto algorithm = input.value("algorithm", std::string("random_search"));
    const auto seed = input.value("seed", std::uint64_t{7});
    const auto iterations = input.value("iterations", std::size_t{4000});
    const auto result = optimize_portfolio(returns, metric, direction, algorithm, seed, iterations);
    J history = J::array();
    for (const auto& item : result.history) history.push_back({{"n", item.first}, {"value", item.second}});
    return {200, J({{"weights", result.weights}, {"metrics", result.metrics},
                    {"objective", result.metrics.at(metric)},
                    {"n_eval", result.evaluations}, {"history", history}}).dump()};
  } catch (const nlohmann::json::exception&) {
    return {422, R"({"detail":"invalid JSON or field type"})"};
  } catch (const std::invalid_argument& error) {
    return {422, J({{"detail", error.what()}}).dump()};
  } catch (const std::exception& error) {
    std::cerr << "portfolio optimization failed: " << error.what() << '\n';
    return {500, "Internal Server Error"};
  }
}

}
