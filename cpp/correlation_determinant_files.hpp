#pragma once
#include <filesystem>
#include <optional>
#include <string>
#include <vector>

namespace tradeswift::anomaly_measures {
struct CorrelationDeterminantRow {
  std::string date;
  double di_ibov{}, di_usdbrl{}, ibov_usdbrl{};
  std::optional<double> determinant;
};
std::vector<CorrelationDeterminantRow> run_correlation_determinant_files(
    const std::filesystem::path& input_directory,
    const std::filesystem::path& output_csv,
    std::size_t window_size = 30);
}
