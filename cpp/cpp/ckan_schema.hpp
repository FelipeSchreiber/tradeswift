#pragma once

#include "../third_party/nlohmann/json.hpp"
#include <algorithm>
#include <cctype>
#include <chrono>
#include <ctime>
#include <iomanip>
#include <map>
#include <sstream>
#include <string>
#include <utility>
#include <vector>

namespace tradeswift::ckan {
using Json = nlohmann::ordered_json;

inline std::string utcnow_iso() {
  const auto now = std::chrono::system_clock::now();
  const std::time_t time = std::chrono::system_clock::to_time_t(now);
  std::tm utc{};
#if defined(_WIN32)
  gmtime_s(&utc, &time);
#else
  gmtime_r(&time, &utc);
#endif
  std::ostringstream out;
  out << std::put_time(&utc, "%Y-%m-%dT%H:%M:%S+00:00");
  return out.str();
}

inline std::string slugify(std::string value) {
  std::string out;
  bool dash = false;
  for (unsigned char c : value) {
    if (c >= 'A' && c <= 'Z') c = static_cast<unsigned char>(c - 'A' + 'a');
    if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
      if (dash && !out.empty()) out.push_back('-');
      out.push_back(static_cast<char>(c)); dash = false;
    } else dash = true;
  }
  return out.empty() ? "dataset" : out;
}

inline std::string frictionless_type(const std::string& dtype) {
  std::string name = dtype;
  std::transform(name.begin(), name.end(), name.begin(), [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
  if (name.rfind("datetime", 0) == 0) return "datetime";
  if (name.rfind("timedelta", 0) == 0) return "duration";
  if (name.rfind("bool", 0) == 0) return "boolean";
  if (name.rfind("int", 0) == 0 || name.rfind("uint", 0) == 0) return "integer";
  if (name.rfind("float", 0) == 0) return "number";
  return "string";
}

struct Field {
  std::string name, type = "string", description, format;
  Json to_json() const {
    Json value = {{"name", name}, {"type", type}};
    if (!format.empty()) value["format"] = format;
    if (!description.empty()) value["description"] = description;
    return value;
  }
};

struct Resource {
  std::string name, path, format = "csv", description, mediatype = "text/csv", encoding = "utf-8";
  std::vector<Field> fields;
  std::vector<std::string> primary_key;
  bool has_bytes = false, has_rowcount = false;
  std::uint64_t bytes = 0, rowcount = 0;
  std::string hash, created, last_modified;
  Json to_json() const {
    Json value = {{"name", name}, {"path", path}, {"format", format}, {"mediatype", mediatype},
                  {"encoding", encoding}, {"created", created}, {"last_modified", last_modified}};
    if (!description.empty()) value["description"] = description;
    if (has_bytes) value["bytes"] = bytes;
    if (!hash.empty()) value["hash"] = hash;
    if (has_rowcount) value["rowcount"] = rowcount;
    if (!fields.empty()) {
      Json schema = Json::object(); schema["fields"] = Json::array();
      for (const auto& field : fields) schema["fields"].push_back(field.to_json());
      if (!primary_key.empty()) schema["primaryKey"] = primary_key;
      value["schema"] = std::move(schema);
    }
    return value;
  }
};

struct Dataset {
  std::string name, title, owner_org, description, version = "1.0.0", homepage, created, last_modified;
  std::vector<std::string> keywords;
  std::vector<Json> licenses, sources;
  Json extras = Json::object();
  std::vector<Resource> resources;
  Dataset(std::string n, std::string t, std::string org) : name(slugify(std::move(n))), title(std::move(t)), owner_org(slugify(std::move(org))) {}
  Json to_datapackage() const {
    Json value = {{"name", name}, {"title", title}, {"description", description}, {"owner_org", owner_org},
                  {"version", version}, {"keywords", keywords}, {"created", created}, {"last_modified", last_modified}};
    value["resources"] = Json::array();
    for (const auto& resource : resources) value["resources"].push_back(resource.to_json());
    if (!homepage.empty()) value["homepage"] = homepage;
    if (!licenses.empty()) value["licenses"] = licenses;
    if (!sources.empty()) value["sources"] = sources;
    if (!extras.empty()) value["extras"] = extras;
    return value;
  }
};

inline std::vector<Field> fields_from_dtypes(const std::vector<std::pair<std::string, std::string>>& dtypes,
                                             const std::map<std::string, std::string>& descriptions = {}) {
  std::vector<Field> result;
  for (const auto& [name, dtype] : dtypes) {
    const auto found = descriptions.find(name);
    result.push_back({name, frictionless_type(dtype), found == descriptions.end() ? "" : found->second, ""});
  }
  return result;
}
}  // namespace tradeswift::ckan
