#pragma once

#include <filesystem>
#include <cstdlib>
#include <stdexcept>
#include <string>
#include <utility>

namespace tradeswift {
class DataLake {
 public:
  explicit DataLake(std::filesystem::path root = configured_root()) : root_(std::move(root)) {
    std::filesystem::create_directories(root_);
  }

  static std::filesystem::path configured_root() {
    const char* configured = std::getenv("TRADESWIFT_DATA_LAKE_DIR");
    return configured && *configured ? std::filesystem::path(configured) : std::filesystem::path("data_lake");
  }

  const std::filesystem::path& root() const { return root_; }

  std::filesystem::path get_path(const std::string& category, const std::string& name) const {
    const auto directory = root_ / category;
    std::filesystem::create_directories(directory);
    return directory / (name + ".parquet");
  }

  void clear() const {
    if (std::filesystem::exists(root_)) std::filesystem::remove_all(root_);
    std::filesystem::create_directories(root_);
  }

  std::string repr() const { return "DataLake(root=" + root_.string() + ")"; }

 private:
  std::filesystem::path root_;
};
}  // namespace tradeswift
