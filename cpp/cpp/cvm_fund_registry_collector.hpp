#pragma once

#include <filesystem>
#include <string>

namespace tradeswift::cvm {
bool download_history_classes(const std::string& url, const std::filesystem::path& destination_dir);
bool download_consolidated_registry(const std::string& url, const std::filesystem::path& destination_dir);
bool download_cvm_fund_history(const std::filesystem::path& destination_dir);
bool download_cvm_consolidated_registry(const std::filesystem::path& destination_dir);
}
