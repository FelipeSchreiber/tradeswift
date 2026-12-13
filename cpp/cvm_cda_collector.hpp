#pragma once

#include <filesystem>
#include <string>
#include <vector>

namespace tradeswift::cvm {
struct CdaArchiveJob { std::string url; std::filesystem::path destination; };
std::vector<CdaArchiveJob> plan_cda_archives(const std::filesystem::path& destination_dir,
                                              int cutoff_year, int cutoff_month);
bool extract_cda_block(const std::filesystem::path& zip_path, const std::string& block,
                       const std::filesystem::path& destination);
bool download_and_extract_cda(const std::string& url, const std::filesystem::path& destination);
std::vector<bool> download_all_cda(const std::filesystem::path& destination_dir,
                                   int cutoff_year, int cutoff_month);
}
