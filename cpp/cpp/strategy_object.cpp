#include "strategy_object.hpp"

#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <ctime>
#include <limits>
#include <stdexcept>
#include <utility>

namespace tradeswift {
namespace {
bool valid_date(const std::string& date) {
  if (date.size() != 10 || date[4] != '-' || date[7] != '-') return false;
  for (std::size_t i = 0; i < date.size(); ++i)
    if (i != 4 && i != 7 && (date[i] < '0' || date[i] > '9')) return false;
  const int year = std::stoi(date.substr(0, 4));
  const int month = std::stoi(date.substr(5, 2));
  const int day = std::stoi(date.substr(8, 2));
  if (year < 1 || month < 1 || month > 12) return false;
  static constexpr int days[] = {31,28,31,30,31,30,31,31,30,31,30,31};
  const bool leap = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0);
  const int max_day = days[month - 1] + (month == 2 && leap ? 1 : 0);
  return day >= 1 && day <= max_day;
}

double numeric(const nlohmann::json& value) {
  if (value.is_number()) return value.get<double>();
  if (value.is_boolean()) return value.get<bool>() ? 1.0 : 0.0;
  if (value.is_string()) {
    const auto text = value.get<std::string>();
    char* end = nullptr;
    const auto result = std::strtod(text.c_str(), &end);
    while (end && (*end == ' ' || *end == '\t' || *end == '\n' || *end == '\r')) ++end;
    if (end == text.c_str() || !end || *end) throw std::invalid_argument("value must be numeric");
    return result;
  }
  throw std::invalid_argument("value must be numeric");
}

std::string required_text(const nlohmann::json& object, const char* key) {
  if (!object.contains(key) || !object.at(key).is_string())
    throw std::invalid_argument(std::string(key) + " must be a string");
  return object.at(key).get<std::string>();
}

std::string contract_date(const nlohmann::json& value) {
  std::string text;
  if (value.is_string()) text = value.get<std::string>();
  else if (value.is_number()) text = value.dump();
  else throw std::invalid_argument("date must be a valid date or datetime");
  char* end = nullptr;
  const double raw = std::strtod(text.c_str(), &end);
  if (end != text.c_str() && end && *end == '\0') {
    if (!std::isfinite(raw)) throw std::invalid_argument("date must be a valid date or datetime");
    const double seconds = std::abs(raw) > 20000000000.0 ? raw / 1000.0 : raw;
    if (seconds < static_cast<double>(std::numeric_limits<std::int64_t>::min()) ||
        seconds > static_cast<double>(std::numeric_limits<std::int64_t>::max()))
      throw std::invalid_argument("date timestamp is out of range");
    const auto whole = static_cast<std::int64_t>(seconds);
    if (seconds != static_cast<double>(whole) || whole % 86400 != 0)
      throw std::invalid_argument("datetime must be an exact UTC date");
    const std::time_t stamp = static_cast<std::time_t>(whole);
    std::tm utc{};
    if (!gmtime_r(&stamp, &utc)) throw std::invalid_argument("date timestamp is out of range");
    char output[11];
    if (!std::strftime(output, sizeof(output), "%Y-%m-%d", &utc))
      throw std::invalid_argument("date timestamp is out of range");
    return output;
  }
  if (text.size() == 10 && valid_date(text)) return text;
  if (text.size() < 16 || (text[10] != 'T' && text[10] != 't' && text[10] != ' '))
    throw std::invalid_argument("date must be an ISO date or datetime");
  const std::string date = text.substr(0, 10);
  if (!valid_date(date) || text[13] != ':' || !std::isdigit(text[11]) || !std::isdigit(text[12]) ||
      !std::isdigit(text[14]) || !std::isdigit(text[15]))
    throw std::invalid_argument("date must be an ISO date or datetime");
  const int hour = std::stoi(text.substr(11, 2)), minute = std::stoi(text.substr(14, 2));
  if (hour > 23 || minute > 59) throw std::invalid_argument("invalid datetime time");
  std::size_t pos = 16;
  int second = 0;
  if (pos < text.size() && text[pos] == ':') {
    if (pos + 3 > text.size() || !std::isdigit(text[pos + 1]) || !std::isdigit(text[pos + 2]))
      throw std::invalid_argument("invalid datetime seconds");
    second = std::stoi(text.substr(pos + 1, 2));
    pos += 3;
  }
  if (second > 59) throw std::invalid_argument("invalid datetime seconds");
  if (pos < text.size() && text[pos] == '.') {
    ++pos;
    if (pos == text.size()) throw std::invalid_argument("invalid datetime fraction");
    for (; pos < text.size() && std::isdigit(text[pos]); ++pos)
      if (text[pos] != '0') throw std::invalid_argument("datetime must be at midnight to convert to a date");
  }
  if (pos < text.size()) {
    const char zone = text[pos];
    if (zone == 'Z' || zone == 'z') ++pos;
    else if (zone == '+' || zone == '-') {
      ++pos;
      if (pos + 2 > text.size() || !std::isdigit(text[pos]) || !std::isdigit(text[pos + 1]))
        throw std::invalid_argument("invalid datetime timezone");
      const int offset_hour = std::stoi(text.substr(pos, 2));
      pos += 2;
      if (pos < text.size() && text[pos] == ':') ++pos;
      int offset_minute = 0;
      if (pos < text.size()) {
        if (pos + 2 > text.size() || !std::isdigit(text[pos]) || !std::isdigit(text[pos + 1]))
          throw std::invalid_argument("invalid datetime timezone");
        offset_minute = std::stoi(text.substr(pos, 2));
        pos += 2;
      }
      if (offset_hour >= 24 || offset_minute >= 60) throw std::invalid_argument("invalid datetime timezone");
    }
  }
  if (pos != text.size()) throw std::invalid_argument("invalid datetime suffix");
  if (hour != 0 || minute != 0 || second != 0)
    throw std::invalid_argument("datetime must be at midnight to convert to a date");
  return date;
}

void reject_extras(const nlohmann::json& object, const std::vector<std::string>& allowed) {
  for (auto it = object.begin(); it != object.end(); ++it)
    if (std::find(allowed.begin(), allowed.end(), it.key()) == allowed.end())
      throw std::invalid_argument("extra field: " + it.key());
}
}

StrategyObject StrategyObject::from_json(const nlohmann::json& value) {
  if (!value.is_object()) throw std::invalid_argument("strategy must be an object");
  reject_extras(value, {"id", "name", "model", "description", "params", "returns"});
  StrategyObject result;
  result.id = required_text(value, "id");
  result.name = required_text(value, "name");
  result.model = required_text(value, "model");
  result.description = value.contains("description") ? required_text(value, "description") : "";
  if (value.contains("params")) {
    if (!value["params"].is_object()) throw std::invalid_argument("params must be an object");
    for (auto it = value["params"].begin(); it != value["params"].end(); ++it)
      result.params.emplace(it.key(), numeric(it.value()));
  }
  if (!value.contains("returns") || !value["returns"].is_array())
    throw std::invalid_argument("returns must be an array");
  for (const auto& point : value["returns"]) {
    if (!point.is_object()) throw std::invalid_argument("return point must be an object");
    reject_extras(point, {"date", "return", "ret"});
    if (point.contains("return") && point.contains("ret"))
      throw std::invalid_argument("return alias provided twice");
    if (!point.contains("date")) throw std::invalid_argument("date is required");
    std::string date = contract_date(point["date"]);
    if (!point.contains("return") && !point.contains("ret"))
      throw std::invalid_argument("return is required");
    result.returns.push_back({std::move(date), numeric(point.contains("return") ? point["return"] : point["ret"])});
  }
  if (result.returns.size() < 2) throw std::invalid_argument("returns must contain at least two points");
  for (std::size_t i = 0; i < result.returns.size(); ++i) {
    const auto& point = result.returns[i];
    if (!valid_date(point.date)) throw std::invalid_argument("date must be an ISO calendar date");
    if (!std::isfinite(point.value)) throw std::invalid_argument("retorno deve ser um número finito");
    if (point.value <= -1.0) throw std::invalid_argument("retorno simples deve ser maior que -1 (-100%)");
    if (i && point.date <= result.returns[i - 1].date)
      throw std::invalid_argument("dates in returns must be strictly increasing and unique");
  }
  return result;
}

StrategyObject make_strategy(std::string id, std::string name, std::string model,
                             std::string description, std::map<std::string, double> params,
                             const std::vector<std::string>& dates,
                             const std::vector<double>& values) {
  StrategyObject result{std::move(id), std::move(name), std::move(model),
                        std::move(description), std::move(params), {}};
  const auto count = std::min(dates.size(), values.size());
  result.returns.reserve(count);
  for (std::size_t i = 0; i < count; ++i) {
    if (!valid_date(dates[i])) throw std::invalid_argument("date must be an ISO calendar date");
    if (!std::isfinite(values[i])) throw std::invalid_argument("retorno deve ser um número finito");
    if (values[i] <= -1.0) throw std::invalid_argument("retorno simples deve ser maior que -1 (-100%)");
    if (!result.returns.empty() && dates[i] <= result.returns.back().date)
      throw std::invalid_argument("dates in returns must be strictly increasing and unique");
    result.returns.push_back({dates[i], values[i]});
  }
  if (result.returns.size() < 2) throw std::invalid_argument("returns must contain at least two points");
  return result;
}

nlohmann::json StrategyObject::to_json() const {
  nlohmann::json values = nlohmann::json::array();
  for (const auto& point : returns)
    values.push_back({{"date", point.date}, {"return", point.value}});
  return {{"id", id}, {"name", name}, {"model", model}, {"description", description},
          {"params", params}, {"returns", std::move(values)}};
}

std::vector<nlohmann::json> StrategyObject::to_table() const {
  std::vector<nlohmann::json> rows;
  rows.reserve(returns.size());
  for (const auto& point : returns) rows.push_back({{"date", point.date}, {"return", point.value}});
  return rows;
}

nlohmann::json strategy_json_schema() {
  return nlohmann::json::parse(R"json({"$defs":{"ReturnPoint":{"additionalProperties":false,"description":"Um ponto da série: data e retorno simples do dia.","properties":{"date":{"description":"Data do retorno (ISO YYYY-MM-DD).","format":"date","title":"Date","type":"string"},"return":{"description":"Retorno simples do dia (0.01 = +1%).","title":"Return","type":"number"}},"required":["date","return"],"title":"ReturnPoint","type":"object"}},"additionalProperties":false,"description":"Objeto-estratégia padronizado — única porta de entrada da avaliação.","properties":{"id":{"description":"Identificador único (ex.: 'gbm', 'cvm:<cnpj>').","title":"Id","type":"string"},"name":{"description":"Nome exibido nos relatórios.","title":"Name","type":"string"},"model":{"description":"Origem ou modelo gerador dos retornos.","title":"Model","type":"string"},"description":{"default":"","description":"Descrição livre da estratégia.","title":"Description","type":"string"},"params":{"additionalProperties":{"type":"number"},"description":"Parâmetros numéricos do modelo (pode ser vazio).","title":"Params","type":"object"},"returns":{"description":"Série de retornos diários em ordem cronológica.","items":{"$ref":"#/$defs/ReturnPoint"},"minItems":2,"title":"Returns","type":"array"}},"required":["id","name","model","returns"],"title":"StrategyObject","type":"object"})json");
}
}
