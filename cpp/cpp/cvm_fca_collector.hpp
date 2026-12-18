#pragma once

#include <filesystem>
#include <string>
#include <vector>

namespace tradeswift::cvm {
std::string fca_archive_url(int year);
std::vector<std::string> extract_fca_members(const std::filesystem::path& zip_path, int year,
                                             const std::filesystem::path& destination_dir);
std::vector<std::string> download_fca_year_from(const std::string& url, int year,
                                                const std::filesystem::path& destination_dir);
std::vector<std::string> download_fca_year(int year, const std::filesystem::path& destination_dir);
int download_fca(int years, int current_year, const std::filesystem::path& destination_dir);
}
