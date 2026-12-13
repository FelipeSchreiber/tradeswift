#include "strategy_object.hpp"

#include <algorithm>
#include <cmath>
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
