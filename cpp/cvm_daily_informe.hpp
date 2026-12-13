#pragma once
#include <filesystem>
#include <optional>
#include <string>
namespace tradeswift::cvm {
struct DailyInformeResult { std::optional<std::string> since; int downloads; long long appended,kept,dropped; };
DailyInformeResult run_daily_informe_collector(const std::filesystem::path& extract_dir,
    bool full_mode=false,const std::optional<std::string>& truncate_after=std::nullopt);
}
