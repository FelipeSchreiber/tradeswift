#include "cvm_funds.hpp"
#include "csv.hpp"
#include "cvm_query.hpp"

#include "../third_party/nlohmann/json.hpp"

#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <map>
#include <memory>
#include <mutex>
#include <optional>
#include <regex>
#include <sstream>
#include <string>
#include <utility>
#include <vector>

namespace tradeswift {
namespace {
using J = nlohmann::ordered_json;

struct Row {
  std::string cnpj;
  std::string date;
  double quota;
  std::string name;
};

struct Fund {
  std::string cnpj;
  std::string name;
  std::size_t points{0};
  std::string start;
  std::string end;
  std::vector<Row> rows;
};

std::string latin1_to_utf8(std::string_view input) {
  std::string result;
  result.reserve(input.size() * 2);
  for (const unsigned char ch : input) {
    if (ch < 0x80) {
      result.push_back(static_cast<char>(ch));
    } else {
      result.push_back(static_cast<char>(0xc0 | (ch >> 6)));
      result.push_back(static_cast<char>(0x80 | (ch & 0x3f)));
    }
  }
  return result;
}

std::string clean_name(std::string_view name) {
  std::string result;
  result.reserve(name.size());
  bool pending_space = false;
  for (std::size_t i = 0; i < name.size();) {
    const unsigned char first = static_cast<unsigned char>(name[i]);
    std::uint32_t codepoint = first;
    std::size_t length = 1;
    if ((first & 0xe0) == 0xc0 && i + 1 < name.size()) {
      codepoint = ((first & 0x1f) << 6) |
                  (static_cast<unsigned char>(name[i + 1]) & 0x3f);
      length = 2;
    } else if ((first & 0xf0) == 0xe0 && i + 2 < name.size()) {
      codepoint = ((first & 0x0f) << 12) |
                  ((static_cast<unsigned char>(name[i + 1]) & 0x3f) << 6) |
                  (static_cast<unsigned char>(name[i + 2]) & 0x3f);
      length = 3;
    } else if ((first & 0xf8) == 0xf0 && i + 3 < name.size()) {
      codepoint = ((first & 0x07) << 18) |
                  ((static_cast<unsigned char>(name[i + 1]) & 0x3f) << 12) |
                  ((static_cast<unsigned char>(name[i + 2]) & 0x3f) << 6) |
                  (static_cast<unsigned char>(name[i + 3]) & 0x3f);
      length = 4;
    }
    const bool control = codepoint == 0xfffd || codepoint <= 0x1f ||
                         (codepoint >= 0x7f && codepoint <= 0x9f);
    const bool whitespace = codepoint == 0x20 || codepoint == 0xa0 ||
        codepoint == 0x1680 || (codepoint >= 0x2000 && codepoint <= 0x200a) ||
        codepoint == 0x2028 || codepoint == 0x2029 || codepoint == 0x202f ||
        codepoint == 0x205f || codepoint == 0x3000;
    if (!control && whitespace) {
      pending_space = !result.empty();
    } else if (!control) {
      if (pending_space) result.push_back(' ');
      result.append(name.substr(i, length));
      pending_space = false;
    }
    i += length;
  }
  return result;
}

std::optional<std::filesystem::path> feeder_path() {
  if (const char* override_path = std::getenv("TRADESWIFT_CVM_FUNDS_CSV")) {
    if (*override_path == '\0') return std::nullopt;
    const std::filesystem::path path(override_path);
    if (std::filesystem::is_regular_file(path)) return path;
    return std::nullopt;
  }
  const std::filesystem::path candidates[] = {
      "data/processors/funds/cdi_quant_feeder_funds.csv",
      "etl/get_or_generate_data/hedge_fund_industry/cdi_quant_feeder_funds.csv",
      "hedge_fund_industry/cdi_quant_feeder_funds.csv"};
  for (const auto& candidate : candidates) {
    if (std::filesystem::is_regular_file(candidate)) return candidate;
  }
  return std::nullopt;
}

bool is_missing(const std::string& value) {
  if (value.empty()) return true;
  std::string lowered;
  lowered.reserve(value.size());
  for (const unsigned char ch : value)
    lowered.push_back(static_cast<char>(std::tolower(ch)));
  return lowered == "na" || lowered == "n/a" || lowered == "nan" ||
         lowered == "null" || lowered == "#n/a";
}

std::vector<Fund> load_funds(const std::filesystem::path& path) {
  std::ifstream file(path, std::ios::binary);
  if (!file) throw std::runtime_error("could not open bundled CVM feeder CSV: " + path.string());
  const std::string content((std::istreambuf_iterator<char>(file)),
                            std::istreambuf_iterator<char>());
  if (file.bad()) throw std::runtime_error("could not read bundled CVM feeder CSV: " + path.string());

  const auto records = parse_csv(content);
  if (records.empty()) return {};
  const auto& header = records.front();
  auto column = [&](const char* name) -> std::size_t {
    const auto found = std::find(header.begin(), header.end(), name);
    if (found == header.end())
      throw std::runtime_error(std::string("missing CSV column: ") + name);
    return static_cast<std::size_t>(found - header.begin());
  };
  const std::size_t cnpj_column = column("CNPJ_FUNDO");
  const std::size_t date_column = column("DT_COMPTC");
  const std::size_t quota_column = column("VL_QUOTA");
  const std::size_t name_column = column("nome_fundo_42000");

  std::map<std::string, Fund> grouped;
  for (std::size_t index = 1; index < records.size(); ++index) {
    const auto& record = records[index];
    const auto required = std::max({cnpj_column, date_column, quota_column, name_column});
    if (record.size() <= required) continue;
    const auto& cnpj = record[cnpj_column];
    const auto& date = record[date_column];
    const auto& quota_text = record[quota_column];
    if (is_missing(cnpj) || is_missing(date) || is_missing(quota_text)) continue;
    char* end = nullptr;
    const double quota = std::strtod(quota_text.c_str(), &end);
    if (end == quota_text.c_str() || *end != '\0' || !(quota > 0)) continue;

    auto [it, inserted] = grouped.try_emplace(cnpj);
    Fund& fund = it->second;
    if (inserted) {
      fund.cnpj = cnpj;
      fund.name = is_missing(record[name_column])
          ? std::string{} : clean_name(latin1_to_utf8(record[name_column]));
      fund.start = date;
      fund.end = date;
    } else if (fund.name.empty() && !is_missing(record[name_column])) {
      fund.name = clean_name(latin1_to_utf8(record[name_column]));
    }
    fund.points++;
    if (date < fund.start) fund.start = date;
    if (date > fund.end) fund.end = date;
    fund.rows.push_back({cnpj, date, quota, record[name_column]});
  }

  std::vector<Fund> result;
  result.reserve(grouped.size());
  for (auto& [cnpj, fund] : grouped) {
    (void)cnpj;
    result.push_back(std::move(fund));
  }
  std::stable_sort(result.begin(), result.end(), [](const Fund& left, const Fund& right) {
    return left.points > right.points;
  });
  return result;
}

std::shared_ptr<const std::vector<Fund>> funds() {
  static const auto empty = std::make_shared<const std::vector<Fund>>();
  static std::mutex mutex;
  static std::map<std::string, std::shared_ptr<const std::vector<Fund>>> cache;
  const auto path = feeder_path();
  if (!path) {
    std::cerr << "CVM funds CSV not found; returning no funds\n";
    return empty;
  }

  const std::string key = path->lexically_normal().string();
  std::lock_guard<std::mutex> lock(mutex);
  const auto existing = cache.find(key);
  if (existing != cache.end()) return existing->second;
  auto loaded = std::make_shared<const std::vector<Fund>>(load_funds(*path));
  cache.emplace(key, loaded);
  return loaded;
}

EvaluationResponse internal_error(const char* endpoint, const std::exception& exception) {
  std::cerr << "CVM endpoint " << endpoint << " failed: " << exception.what() << '\n';
  return {500, R"({"detail":"Internal Server Error"})"};
}
}

EvaluationResponse cvm_funds_response(std::string_view query) {
  try {
    const auto args = cvm_query::query_args(query);
    std::string search;
    int limit = 200;
    J errors = J::array();
    if (const auto found = args.find("q"); found != args.end()) search = found->second;
    if (const auto found = args.find("limit"); found != args.end())
      cvm_query::parse_limit(found->second, limit, errors);
    if (!errors.empty()) return {422, J({{"detail", errors}}).dump()};

    search = cvm_query::lowercase_utf8(search);
    const auto first = search.find_first_not_of(" \t\n\r\f\v");
    if (first == std::string::npos) search.clear();
    else {
      const auto last = search.find_last_not_of(" \t\n\r\f\v");
      search = search.substr(first, last - first + 1);
    }
    J result = J::array();
    const auto data = funds();
    for (const auto& fund : *data) {
      if (!search.empty() &&
          cvm_query::lowercase_utf8(fund.name).find(search) == std::string::npos &&
          cvm_query::lowercase_utf8(fund.cnpj).find(search) == std::string::npos) continue;
      result.push_back({{"cnpj", fund.cnpj}, {"name", fund.name},
                        {"pontos", fund.points}, {"start", fund.start},
                        {"end", fund.end}});
      if (result.size() >= static_cast<std::size_t>(limit)) break;
    }
    return {200, J({{"funds", std::move(result)}}).dump()};
  } catch (const std::exception& exception) {
    return internal_error("/api/evaluation/cvm-funds", exception);
  }
}

EvaluationResponse cvm_fund_response(std::string_view query) {
  try {
    const auto args = cvm_query::query_args(query);
    const auto found = args.find("cnpj");
    if (found == args.end()) {
      J errors = J::array({{{"type", "missing"}, {"loc", {"query", "cnpj"}},
                            {"msg", "Field required"}, {"input", nullptr}}});
      return {422, J({{"detail", errors}}).dump()};
    }
    const auto data = funds();
    const auto fund = std::find_if(data->begin(), data->end(),
        [&](const Fund& item) { return item.cnpj == found->second; });
    if (fund == data->end())
      return {404, R"({"detail":"fundo CVM não encontrado"})"};

    auto rows = fund->rows;
    std::stable_sort(rows.begin(), rows.end(), [](const Row& left, const Row& right) {
      return left.date < right.date;
    });
    std::vector<Row> distinct;
    for (const auto& row : rows) {
      if (!distinct.empty() && distinct.back().date == row.date)
        distinct.back() = row;
      else
        distinct.push_back(row);
    }
    std::vector<std::pair<std::string, double>> calculated_returns;
    for (std::size_t i = 1; i < distinct.size(); ++i) {
      const double value = distinct[i].quota / distinct[i - 1].quota - 1.0;
      if (!std::isfinite(value)) continue;
      calculated_returns.emplace_back(distinct[i].date, value);
    }
    if (calculated_returns.size() < 2)
      return {404, R"({"detail":"fundo CVM não encontrado"})"};
    J returns = J::array();
    for (const auto& [date, value] : calculated_returns) {
      if (value <= -1.0) {
        return {422, J({{"detail",
            "fundo CVM fora do contrato: Value error, retorno simples deve ser maior que -1 (-100%)"}}).dump()};
      }
      returns.push_back({{"date", date}, {"return", value}});
    }

    const std::string name = clean_name(latin1_to_utf8(distinct.front().name));
    return {200, J({{"id", "cvm:" + fund->cnpj},
                    {"name", name.empty() ? fund->cnpj : name},
                    {"model", "Fundo CVM"},
                    {"description", "Retornos diários da cota reportada à CVM (CNPJ " +
                                        fund->cnpj + ")."},
                    {"params", J::object()}, {"returns", std::move(returns)}}).dump()};
  } catch (const std::exception& exception) {
    return internal_error("/api/evaluation/cvm-fund", exception);
  }
}
}
