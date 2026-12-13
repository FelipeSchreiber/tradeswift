#include "data_catalog.hpp"

#include "csv.hpp"
#include "../third_party/nlohmann/json.hpp"

#include <algorithm>
#include <charconv>
#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <stdexcept>
#include <string>
#include <vector>

namespace tradeswift {
namespace {
using J = nlohmann::ordered_json;

std::filesystem::path ckan_root() {
  const char* configured = std::getenv("TRADESWIFT_CKAN_DIR");
  return configured && *configured ? configured : "data_lake/ckan";
}

std::filesystem::path dataset_dir(const std::string& org,
                                  const std::string& name) {
  return ckan_root() / org / name;
}

J read_json(const std::filesystem::path& path) {
  std::ifstream input(path, std::ios::binary);
  if (!input) throw std::runtime_error("datapackage.json não encontrado: " + path.string());
  J result;
  input >> result;
  return result;
}

std::string url_decode(std::string_view value) {
  std::string out;
  out.reserve(value.size());
  for (std::size_t i = 0; i < value.size(); ++i) {
    if (value[i] == '%' && i + 2 < value.size()) {
      unsigned int byte = 0;
      const auto first = value.data() + i + 1;
      const auto parsed = std::from_chars(first, first + 2, byte, 16);
      if (parsed.ec == std::errc{} && parsed.ptr == first + 2) {
        out.push_back(static_cast<char>(byte));
        i += 2;
        continue;
      }
    }
    out.push_back(value[i] == '+' ? ' ' : value[i]);
  }
  return out;
}

std::vector<std::string> split_path(std::string_view path) {
  std::vector<std::string> result;
  std::size_t begin = 0;
  while (begin < path.size()) {
    while (begin < path.size() && path[begin] == '/') ++begin;
    if (begin == path.size()) break;
    auto end = path.find('/', begin);
    if (end == std::string_view::npos) end = path.size();
    result.push_back(url_decode(path.substr(begin, end - begin)));
    begin = end;
  }
  return result;
}

J resource_summary(const J& resource) {
  J result = J::object();
  for (const char* key : {"name", "path", "format", "bytes", "rowcount", "hash", "last_modified"})
    if (resource.contains(key)) result[key] = resource[key];
  const auto fields = resource.value("schema", J::object()).value("fields", J::array());
  result["n_fields"] = fields.is_array() ? fields.size() : 0;
  result["primary_key"] = resource.value("schema", J::object()).value("primaryKey", J::array());
  return result;
}

J enrich_dataset(const J& dataset) {
  const std::string org = dataset.value("owner_org", "—");
  const std::string name = dataset.value("name", "");
  J resources = J::array();
  const auto datapackage_path = dataset_dir(org, name) / "datapackage.json";
  try {
    const J datapackage = read_json(datapackage_path);
    for (const auto& resource : datapackage.value("resources", J::array()))
      resources.push_back(resource_summary(resource));
  } catch (const std::runtime_error&) {
    if (std::filesystem::exists(datapackage_path)) throw;
    for (const auto& resource : dataset.value("resources", J::array()))
      resources.push_back(J{{"name", resource}});
  }
  std::int64_t bytes = 0, rows = 0;
  for (const auto& resource : resources) {
    if (resource.contains("bytes") && resource["bytes"].is_number()) bytes += resource["bytes"].get<std::int64_t>();
    if (resource.contains("rowcount") && resource["rowcount"].is_number()) rows += resource["rowcount"].get<std::int64_t>();
  }
  J result = J::object();
  for (const char* key : {"id", "name", "title", "version", "keywords", "last_modified"})
    if (dataset.contains(key)) result[key] = dataset[key];
  result["owner_org"] = org;
  result["bytes"] = bytes;
  result["rowcount"] = rows;
  result["resources"] = std::move(resources);
  return result;
}

J csv_value(const std::string& value) {
  if (value.empty() || value == "NA" || value == "NaN" || value == "nan" || value == "null") return nullptr;
  if (value == "True" || value == "true") return true;
  if (value == "False" || value == "false") return false;
  if (value.find_first_of(".eE") == std::string::npos) {
    std::int64_t integer = 0;
    const auto result = std::from_chars(value.data(), value.data() + value.size(), integer);
    if (result.ec == std::errc{} && result.ptr == value.data() + value.size()) return integer;
  }
  char* end = nullptr;
  const double number = std::strtod(value.c_str(), &end);
  if (end == value.c_str() + value.size() && std::isfinite(number)) return number;
  return value;
}

J json_table(const std::filesystem::path& path, const std::string& format,
             std::size_t limit) {
  std::ifstream input(path, std::ios::binary);
  if (!input) throw std::runtime_error("cannot open resource file");
  J columns = J::array(), rows = J::array();
  if (format == "csv") {
    const std::string content((std::istreambuf_iterator<char>(input)), {});
    const auto records = parse_csv(content);
    if (records.empty()) return {{"columns", columns}, {"rows", rows}};
    for (const auto& column : records.front()) columns.push_back(column);
    for (std::size_t i = 1; i < records.size() && rows.size() < limit; ++i) {
      const auto& record = records[i];
      if (record.size() == 1 && record[0].empty()) continue;
      J row = J::array();
      for (std::size_t c = 0; c < columns.size(); ++c)
        row.push_back(c < record.size() ? csv_value(record[c]) : J(nullptr));
      rows.push_back(std::move(row));
    }
  } else if (format == "json") {
    J data;
    input >> data;
    if (data.is_array() && !data.empty() && data.front().is_object()) {
      for (auto it = data.front().begin(); it != data.front().end(); ++it) columns.push_back(it.key());
      for (const auto& item : data) {
        if (rows.size() == limit) break;
        J row = J::array();
        for (const auto& col : columns) row.push_back(item.value(col.get<std::string>(), J(nullptr)));
        rows.push_back(std::move(row));
      }
    } else if (data.is_object()) {
      std::size_t size = 0;
      for (auto it = data.begin(); it != data.end(); ++it) {
        columns.push_back(it.key());
        if (it->is_array()) size = std::max(size, it->size());
      }
      for (std::size_t i = 0; i < std::min(limit, size); ++i) {
        J row = J::array();
        for (const auto& col : columns) {
          const auto& values = data.at(col.get<std::string>());
          row.push_back(values.is_array() && i < values.size() ? values[i] : J(nullptr));
        }
        rows.push_back(std::move(row));
      }
    }
  } else if (format == "ndjson") {
    std::string line;
    std::vector<J> items;
    while (items.size() < limit && std::getline(input, line)) {
      if (!line.empty()) items.push_back(J::parse(line));
    }
    if (!items.empty() && items.front().is_object())
      for (auto it = items.front().begin(); it != items.front().end(); ++it) columns.push_back(it.key());
    for (const auto& item : items) {
      J row = J::array();
      for (const auto& col : columns) row.push_back(item.value(col.get<std::string>(), J(nullptr)));
      rows.push_back(std::move(row));
    }
  } else {
    throw std::invalid_argument("Formato não suportado: " + format);
  }
  return {{"columns", std::move(columns)}, {"rows", std::move(rows)}};
}

std::string query_value(std::string_view query, std::string_view key) {
  if (!query.empty() && query.front() == '?') query.remove_prefix(1);
  while (!query.empty()) {
    const auto amp = query.find('&');
    const auto part = query.substr(0, amp);
    const auto eq = part.find('=');
    if (url_decode(part.substr(0, eq)) == key)
      return eq == std::string_view::npos ? "" : url_decode(part.substr(eq + 1));
    if (amp == std::string_view::npos) break;
    query.remove_prefix(amp + 1);
  }
  return {};
}

EvaluationResponse error(int status, const std::string& detail) {
  return {status, J{{"detail", detail}}.dump()};
}

EvaluationResponse catalog_response() {
  J catalog = {{"updated", nullptr}, {"datasets", J::array()}};
  const auto path = ckan_root() / "catalog.json";
  if (std::filesystem::exists(path)) {
    try { catalog = read_json(path); }
    catch (const std::exception& ex) { return error(500, std::string("Falha ao ler catálogo: ") + ex.what()); }
  }
  J datasets = J::array();
  J by_org = J::object();
  std::int64_t resource_count = 0, bytes = 0, rows = 0;
  const J source = catalog.value("datasets", J::array());
  if (!source.is_array()) return error(500, "Falha ao ler catálogo: datasets must be an array");
  try {
    for (const auto& dataset : source) {
      J enriched = enrich_dataset(dataset);
      const auto org = enriched.value("owner_org", "—");
      by_org[org] = by_org.value(org, 0) + 1;
      for (const auto& resource : enriched["resources"]) {
        ++resource_count;
        if (resource.contains("bytes") && resource["bytes"].is_number()) bytes += resource["bytes"].get<std::int64_t>();
        if (resource.contains("rowcount") && resource["rowcount"].is_number()) rows += resource["rowcount"].get<std::int64_t>();
      }
      datasets.push_back(std::move(enriched));
    }
  } catch (const std::exception& ex) {
    return error(500, std::string("Falha ao ler catálogo: ") + ex.what());
  }
  J result = {{"updated", catalog.value("updated", J(nullptr))},
              {"stats", {{"n_datasets", source.size()}, {"n_resources", resource_count},
                         {"n_orgs", by_org.size()}, {"total_bytes", bytes},
                         {"total_rows", rows}, {"by_org", by_org}}},
              {"datasets", datasets}};
  return {200, result.dump()};
}

EvaluationResponse dataset_response(const std::string& org, const std::string& name) {
  const auto path = dataset_dir(org, name) / "datapackage.json";
  try { return {200, read_json(path).dump()}; }
  catch (const std::exception& ex) {
    if (!std::filesystem::exists(path)) return error(404, std::string(ex.what()));
    return error(500, std::string("Falha ao ler datapackage.json: ") + ex.what());
  }
}

EvaluationResponse preview_response(const std::string& org, const std::string& name,
                                    const std::string& resource_name,
                                    std::string_view query) {
  const auto package_path = dataset_dir(org, name) / "datapackage.json";
  J datapackage;
  try { datapackage = read_json(package_path); }
  catch (const std::exception& ex) {
    return error(std::filesystem::exists(package_path) ? 500 : 404, ex.what());
  }
  J resource;
  bool found = false;
  for (const auto& candidate : datapackage.value("resources", J::array())) {
    if (candidate.value("name", "") == resource_name) { resource = candidate; found = true; break; }
  }
  if (!found) return error(404, "Recurso '" + resource_name + "' não existe.");
  int limit = 20;
  const auto limit_text = query_value(query, "limit");
  if (!limit_text.empty()) {
    const auto parsed = std::from_chars(limit_text.data(), limit_text.data() + limit_text.size(), limit);
    if (parsed.ec != std::errc{} || parsed.ptr != limit_text.data() + limit_text.size() || limit < 1 || limit > 500)
      return error(422, "limit must be between 1 and 500");
  }
  const std::string format = resource.value("format", "csv");
  const auto file = dataset_dir(org, name) / resource.value("path", "");
  if (!std::filesystem::exists(file)) return error(404, "Arquivo não encontrado: " + file.string());
  try {
    J table = json_table(file, format, static_cast<std::size_t>(limit));
    table["rowcount"] = resource.value("rowcount", J(nullptr));
    table["preview_rows"] = table["rows"].size();
    return {200, table.dump()};
  } catch (const std::invalid_argument& ex) {
    return error(400, ex.what());
  } catch (const std::exception& ex) {
    return error(500, std::string("Falha ao ler recurso: ") + ex.what());
  }
}
}

bool is_data_catalog_path(std::string_view path) {
  if (!path.empty() && path.back() == '/') path.remove_suffix(1);
  if (path == "/api/data/catalog" || path == "/api/data/ingest/binance") return true;
  const auto parts = split_path(path);
  return (parts.size() == 5 && parts[0] == "api" && parts[1] == "data" && parts[2] == "dataset") ||
         (parts.size() == 8 && parts[0] == "api" && parts[1] == "data" && parts[2] == "dataset" &&
          parts[5] == "resource" && parts[7] == "preview");
}

EvaluationResponse data_catalog_route(const std::string& method,
                                      std::string_view path,
                                      std::string_view query) {
  if (!path.empty() && path.back() == '/') path.remove_suffix(1);
  if (method == "GET" && path == "/api/data/catalog") return catalog_response();
  if (path == "/api/data/ingest/binance")
    return method == "POST" ? error(501, "Binance ingestion is not ported yet")
                             : error(405, "Method Not Allowed");
  const auto parts = split_path(path);
  if (method == "GET" && parts.size() == 5 && parts[0] == "api" && parts[1] == "data" && parts[2] == "dataset")
    return dataset_response(parts[3], parts[4]);
  if (method == "GET" && parts.size() == 8 && parts[0] == "api" && parts[1] == "data" &&
      parts[2] == "dataset" && parts[5] == "resource" && parts[7] == "preview")
    return preview_response(parts[3], parts[4], parts[6], query);
  return error(405, "Method Not Allowed");
}
}
