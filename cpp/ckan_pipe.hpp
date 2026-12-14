#pragma once

#include "ckan_schema.hpp"
#include "csv.hpp"
#include "parquet.hpp"
#include "data_lake.hpp"
#include "sha256.hpp"
#include <algorithm>
#include <charconv>
#include <cmath>
#include <cctype>
#include <cstdlib>
#include <cstdint>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <stdexcept>
#include <string>
#include <vector>

namespace tradeswift::ckan {
class Pipe {
 public:
  explicit Pipe(std::filesystem::path root = configured_root()) : root_(std::move(root)) {
    std::filesystem::create_directories(root_);
  }
  static std::filesystem::path configured_root() {
    const char* configured = std::getenv("TRADESWIFT_CKAN_DIR");
    return configured && *configured ? std::filesystem::path(configured) : std::filesystem::path("data_lake/ckan");
  }
  const std::filesystem::path& root() const { return root_; }
  std::filesystem::path dataset_dir(const std::string& owner, const std::string& name) const { return root_ / owner / name; }

  std::filesystem::path ingest(const std::string& bytes, std::uint64_t rows, Dataset& dataset, Resource& resource) const {
    const auto directory = dataset_dir(dataset.owner_org, dataset.name);
    std::filesystem::create_directories(directory);
    const auto data_path = directory / resource.path;
    if (data_path.has_parent_path()) std::filesystem::create_directories(data_path.parent_path());
    { std::ofstream output(data_path, std::ios::binary); if (!output) throw std::runtime_error("cannot write CKAN resource: " + data_path.string()); output.write(bytes.data(), static_cast<std::streamsize>(bytes.size())); }
    resource.bytes = bytes.size(); resource.has_bytes = true;
    resource.hash = "sha256:" + sha256_hex(bytes);
    resource.rowcount = rows; resource.has_rowcount = true; resource.last_modified = utcnow_iso();
    dataset.last_modified = utcnow_iso();
    dataset.resources.erase(std::remove_if(dataset.resources.begin(), dataset.resources.end(), [&resource](const Resource& r) { return r.name == resource.name; }), dataset.resources.end());
    dataset.resources.push_back(resource);
    const auto descriptor = directory / "datapackage.json";
    write_json(descriptor, dataset.to_datapackage());
    register_dataset(dataset, directory);
    return descriptor;
  }

  std::filesystem::path ingest_csv(const std::vector<std::string>& columns,
                                   const std::vector<std::vector<Json>>& rows,
                                   Dataset& dataset, Resource& resource) const {
    if (resource.format != "csv") throw std::invalid_argument("ingest_csv requires a csv resource format");
    std::string encoding = resource.encoding;
    std::transform(encoding.begin(), encoding.end(), encoding.begin(), [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
    const bool latin1 = encoding == "latin-1" || encoding == "latin1" || encoding == "iso-8859-1" || encoding == "iso8859-1";
    if (encoding != "utf-8" && encoding != "utf8" && !latin1)
      throw std::invalid_argument("unsupported C++ CKAN CSV encoding: " + resource.encoding);
    std::string bytes;
    auto escape = [](const std::string& cell) {
      if (cell.find_first_of(",\"\r\n") == std::string::npos) return cell;
      std::string escaped = "\"";
      for (char ch : cell) { escaped.push_back(ch); if (ch == '"') escaped.push_back('"'); }
      escaped.push_back('"');
      return escaped;
    };
    auto cell_text = [](const Json& value) {
      if (value.is_null()) return std::string{};
      if (value.is_string()) return value.get<std::string>();
      if (value.is_boolean()) return value.get<bool>() ? std::string("True") : std::string("False");
      return value.dump();
    };
    auto write_row = [&](const std::vector<std::string>& row) {
      for (std::size_t i = 0; i < row.size(); ++i) { if (i) bytes.push_back(','); bytes += escape(row[i]); }
      bytes.push_back('\n');
    };
    write_row(columns);
    for (const auto& row : rows) {
      if (row.size() != columns.size()) throw std::invalid_argument("CSV row width does not match columns");
      std::vector<std::string> cells; cells.reserve(row.size());
      for (const auto& value : row) cells.push_back(cell_text(value));
      write_row(cells);
    }
    if (latin1) {
      std::string encoded; encoded.reserve(bytes.size());
      for (std::size_t i = 0; i < bytes.size();) {
        const auto lead = static_cast<unsigned char>(bytes[i]);
        if (lead < 0x80) { encoded.push_back(static_cast<char>(lead)); ++i; continue; }
        std::uint32_t codepoint = 0; std::size_t length = 0;
        if ((lead & 0xe0) == 0xc0) { codepoint = lead & 0x1f; length = 2; }
        else if ((lead & 0xf0) == 0xe0) { codepoint = lead & 0x0f; length = 3; }
        else if ((lead & 0xf8) == 0xf0) { codepoint = lead & 0x07; length = 4; }
        else throw std::invalid_argument("invalid UTF-8 input for Latin-1 CKAN encoding");
        if (i + length > bytes.size()) throw std::invalid_argument("truncated UTF-8 input for Latin-1 CKAN encoding");
        for (std::size_t j = 1; j < length; ++j) {
          const auto continuation = static_cast<unsigned char>(bytes[i + j]);
          if ((continuation & 0xc0) != 0x80) throw std::invalid_argument("invalid UTF-8 input for Latin-1 CKAN encoding");
          codepoint = (codepoint << 6) | (continuation & 0x3f);
        }
        if (codepoint > 0xff) throw std::invalid_argument("CSV text cannot be represented in Latin-1");
        encoded.push_back(static_cast<char>(codepoint)); i += length;
      }
      bytes = std::move(encoded);
    }
    return ingest(bytes, rows.size(), dataset, resource);
  }

  std::filesystem::path ingest_records(const std::vector<std::string>& columns,
                                       const std::vector<std::vector<Json>>& rows,
                                       Dataset& dataset, Resource& resource) const {
    if (resource.format == "parquet") return ingest(parquet_bytes(columns, rows), rows.size(), dataset, resource);
    if (resource.format == "csv") return ingest_csv(columns, rows, dataset, resource);
    if (resource.format != "json" && resource.format != "ndjson")
      throw std::invalid_argument("unsupported tabular resource format: " + resource.format);
    Json records = Json::array();
    for (const auto& row : rows) {
      if (row.size() != columns.size()) throw std::invalid_argument("JSON row width does not match columns");
      Json record = Json::object();
      for (std::size_t i = 0; i < columns.size(); ++i) {
        if (row[i].is_number_float()) record[columns[i]] = std::nearbyint(row[i].get<double>() * 1e10) / 1e10;
        else record[columns[i]] = row[i];
      }
      records.push_back(std::move(record));
    }
    // Python's CKANPipe calls DataFrame.to_json(orient="records") for both
    // labels, so the historical ndjson branch also writes one JSON array.
    const std::string compact = records.dump();
    std::string ascii_json; ascii_json.reserve(compact.size());
    bool in_string = false;
    constexpr char hex[] = "0123456789abcdef";
    for (std::size_t i = 0; i < compact.size();) {
      const unsigned char ch = static_cast<unsigned char>(compact[i]);
      if (!in_string) {
        ascii_json.push_back(static_cast<char>(ch));
        if (ch == '"') in_string = true;
        ++i; continue;
      }
      if (ch == '"') { ascii_json.push_back('"'); in_string = false; ++i; continue; }
      if (ch == '\\') { ascii_json.push_back(compact[i++]); if (i < compact.size()) ascii_json.push_back(compact[i++]); continue; }
      if (ch < 0x80) { ascii_json.push_back(static_cast<char>(ch)); ++i; continue; }
      std::uint32_t codepoint = 0; std::size_t length = 0;
      if ((ch & 0xe0) == 0xc0) { codepoint = ch & 0x1f; length = 2; }
      else if ((ch & 0xf0) == 0xe0) { codepoint = ch & 0x0f; length = 3; }
      else if ((ch & 0xf8) == 0xf0) { codepoint = ch & 0x07; length = 4; }
      else throw std::invalid_argument("invalid UTF-8 in CKAN JSON row");
      if (i + length > compact.size()) throw std::invalid_argument("truncated UTF-8 in CKAN JSON row");
      for (std::size_t j = 1; j < length; ++j) {
        const auto continuation = static_cast<unsigned char>(compact[i + j]);
        if ((continuation & 0xc0) != 0x80) throw std::invalid_argument("invalid UTF-8 in CKAN JSON row");
        codepoint = (codepoint << 6) | (continuation & 0x3f);
      }
      auto escape_unit = [&](std::uint16_t unit) {
        ascii_json += "\\u";
        for (int shift : {12, 8, 4, 0}) ascii_json.push_back(hex[(unit >> shift) & 0xf]);
      };
      if (codepoint <= 0xffff) escape_unit(static_cast<std::uint16_t>(codepoint));
      else {
        codepoint -= 0x10000;
        escape_unit(static_cast<std::uint16_t>(0xd800 + (codepoint >> 10)));
        escape_unit(static_cast<std::uint16_t>(0xdc00 + (codepoint & 0x3ff)));
      }
      i += length;
    }
    return ingest(ascii_json, rows.size(), dataset, resource);
  }

  Json load_datapackage(const std::string& owner, const std::string& name) const {
    return read_json(dataset_dir(owner, name) / "datapackage.json", "datapackage.json não encontrado: ");
  }
  std::string read_resource(const std::string& owner, const std::string& name, const std::string& resource_name) const {
    const auto package = load_datapackage(owner, name);
    for (const auto& resource : package.value("resources", Json::array())) {
      if (resource.value("name", "") == resource_name) {
        const auto path = dataset_dir(owner, name) / resource.value("path", "");
        std::ifstream input(path, std::ios::binary);
        if (!input) throw std::runtime_error("resource file not found: " + path.string());
        return std::string(std::istreambuf_iterator<char>(input), std::istreambuf_iterator<char>());
      }
    }
    throw std::out_of_range("Recurso '" + resource_name + "' não existe em " + owner + "/" + name);
  }

  Json read_resource_records(const std::string& owner, const std::string& name,
                             const std::string& resource_name) const {
    const auto package = load_datapackage(owner, name);
    for (const auto& resource : package.value("resources", Json::array())) {
      if (resource.value("name", "") != resource_name) continue;
      const auto path = dataset_dir(owner, name) / resource.value("path", "");
      if (resource.value("format", "") == "parquet") {
        const auto table = parquet_table(path);
        Json records = Json::array();
        for (const auto& row : table.at("rows")) {
          Json record = Json::object();
          for (std::size_t i = 0; i < row.size(); ++i)
            record[table.at("columns")[i].get<std::string>()] = row[i];
          records.push_back(std::move(record));
        }
        return records;
      }
      std::ifstream input(path, std::ios::binary);
      if (!input) throw std::runtime_error("resource file not found: " + path.string());
      const std::string bytes((std::istreambuf_iterator<char>(input)), {});
      const auto format = resource.value("format", "csv");
      if (format == "json" || format == "ndjson") {
        Json records = Json::parse(bytes);
        if (!records.is_array()) throw std::invalid_argument("CKAN records resource must contain a JSON array");
        return records;
      }
      if (format != "csv") throw std::invalid_argument("Unsupported table format: " + format);
      const auto table = tradeswift::parse_csv(bytes);
      if (table.empty()) return Json::array();
      const auto& columns = table.front();
      auto is_null = [](const std::string& value) {
        return value.empty() || value == "NA" || value == "N/A" || value == "NaN" || value == "nan" || value == "null" || value == "None";
      };
      auto integer = [&](const std::string& value) {
        std::int64_t result{}; const auto parsed = std::from_chars(value.data(), value.data() + value.size(), result);
        return parsed.ec == std::errc{} && parsed.ptr == value.data() + value.size();
      };
      auto numeric = [](const std::string& value) {
        char* end = nullptr; const double result = std::strtod(value.c_str(), &end);
        return end == value.c_str() + value.size() && std::isfinite(result);
      };
      std::vector<int> types(columns.size()); // 0 text, 1 integer, 2 number, 3 boolean
      for (std::size_t c = 0; c < columns.size(); ++c) {
        bool all_int = true, all_number = true, all_bool = true;
        for (std::size_t r = 1; r < table.size(); ++r) {
          if (c >= table[r].size() || is_null(table[r][c])) continue;
          const auto& value = table[r][c];
          all_int = all_int && integer(value); all_number = all_number && numeric(value);
          all_bool = all_bool && (value == "True" || value == "False" || value == "true" || value == "false");
        }
        types[c] = all_bool ? 3 : all_int ? 1 : all_number ? 2 : 0;
      }
      Json records = Json::array();
      for (std::size_t r = 1; r < table.size(); ++r) {
        Json row = Json::object();
        for (std::size_t c = 0; c < columns.size(); ++c) {
          if (c >= table[r].size() || is_null(table[r][c])) { row[columns[c]] = nullptr; continue; }
          const auto& value = table[r][c];
          if (types[c] == 3) row[columns[c]] = value == "True" || value == "true";
          else if (types[c] == 1) row[columns[c]] = std::stoll(value);
          else if (types[c] == 2) row[columns[c]] = std::stod(value);
          else row[columns[c]] = value;
        }
        records.push_back(std::move(row));
      }
      return records;
    }
    throw std::out_of_range("Recurso '" + resource_name + "' não existe em " + owner + "/" + name);
  }
  Json load_catalog() const {
    const auto path = root_ / "catalog.json";
    if (!std::filesystem::exists(path)) return Json{{"updated", nullptr}, {"datasets", Json::array()}};
    return read_json(path, "cannot read CKAN catalog: ");
  }

 private:
  std::filesystem::path root_;
  static Json read_json(const std::filesystem::path& path, const std::string& missing) {
    std::ifstream input(path, std::ios::binary);
    if (!input) throw std::runtime_error(missing + path.string());
    Json value; input >> value; return value;
  }
  static void write_json(const std::filesystem::path& path, const Json& value) {
    std::ofstream output(path, std::ios::binary);
    if (!output) throw std::runtime_error("cannot write JSON: " + path.string());
    output << value.dump(2);
  }
  void register_dataset(const Dataset& dataset, const std::filesystem::path& directory) const {
    Json catalog = load_catalog();
    const std::string id = dataset.owner_org + "/" + dataset.name;
    Json entries = Json::array();
    for (const auto& item : catalog.value("datasets", Json::array()))
      if (item.value("id", "") != id) entries.push_back(item);
    Json resources = Json::array(); for (const auto& resource : dataset.resources) resources.push_back(resource.name);
    entries.push_back({{"id", id}, {"name", dataset.name}, {"title", dataset.title}, {"owner_org", dataset.owner_org},
        {"version", dataset.version}, {"keywords", dataset.keywords},
        {"path", std::filesystem::relative(directory, root_).generic_string()}, {"resources", resources},
        {"last_modified", dataset.last_modified}});
    std::sort(entries.begin(), entries.end(), [](const Json& a, const Json& b) { return a.value("id", "") < b.value("id", ""); });
    catalog["updated"] = utcnow_iso(); catalog["datasets"] = std::move(entries);
    write_json(root_ / "catalog.json", catalog);
  }
};
}  // namespace tradeswift::ckan
