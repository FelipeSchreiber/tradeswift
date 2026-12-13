#pragma once

#include "ckan_schema.hpp"
#include "data_lake.hpp"
#include "sha256.hpp"
#include <algorithm>
#include <cstdlib>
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
