#pragma once

#include "cvm_balance_collector_plan.hpp"

#include <filesystem>
#include <optional>
#include <tuple>

namespace tradeswift::cvm {
struct BalanceDownloadEntry {
  long long zip_bytes;
  std::string etag,last_modified,downloaded_at,diff;
  std::vector<std::string> members;
};
std::string balance_index_diff(const std::map<std::tuple<std::string,std::string,std::string>,std::string>& old_index,
                               const std::map<std::tuple<std::string,std::string,std::string>,std::string>& new_index);
std::optional<BalanceDownloadEntry> download_balance_archive(
    const std::string& url,const std::string& doc,int year,
    const std::optional<std::vector<std::string>>& statements,const std::vector<std::string>& scopes,
    const std::filesystem::path& output_dir);
std::optional<BalanceDownloadEntry> extract_wanted_balance_archive(
    const std::filesystem::path& zip_path,const std::string& doc,int year,
    const std::optional<std::vector<std::string>>& statements,const std::vector<std::string>& scopes,
    const std::filesystem::path& output_dir,std::optional<long long> actual_zip_bytes = std::nullopt,
    const std::string& etag = {},const std::string& last_modified = {});
}
