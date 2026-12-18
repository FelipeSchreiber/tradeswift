#pragma once

#include "ckan_schema.hpp"
#include <filesystem>
#include <optional>

namespace tradeswift::ckan {
Json parquet_table(const std::filesystem::path &file,
                   std::optional<std::size_t> limit = std::nullopt);
std::string parquet_bytes(const std::vector<std::string> &columns,
                          const std::vector<std::vector<Json>> &rows);
} // namespace tradeswift::ckan
