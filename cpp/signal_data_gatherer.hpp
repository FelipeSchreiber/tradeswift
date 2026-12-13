#pragma once

#include <filesystem>
#include <map>
#include <string>
#include <vector>

namespace tradeswift::etl {
struct GatheredSignals { std::string asset; std::filesystem::path output; std::size_t dates; std::size_t columns; };
std::vector<GatheredSignals> gather_signal_data(
    const std::filesystem::path& input_directory, const std::string& signal_substring,
    const std::map<std::string, std::filesystem::path>& output_files,
    const std::vector<std::string>& assets, const std::vector<std::string>& keywords);
}
