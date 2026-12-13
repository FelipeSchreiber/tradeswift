#pragma once
#include <filesystem>
#include <optional>
#include <string>
#include <utility>
namespace tradeswift::cvm {
struct DailyInformeResult { std::optional<std::string> since; int downloads; long long appended,kept,dropped; };
std::optional<std::string> daily_informe_last_date(const std::filesystem::path& combined);
long long append_daily_informe_files(const std::filesystem::path& directory,
    const std::filesystem::path& combined,const std::optional<std::string>& since=std::nullopt);
std::pair<long long,long long> truncate_daily_informe_after(const std::filesystem::path& combined,
    const std::string& cutoff);
DailyInformeResult run_daily_informe_collector(const std::filesystem::path& extract_dir,
    bool full_mode=false,const std::optional<std::string>& truncate_after=std::nullopt);
}
