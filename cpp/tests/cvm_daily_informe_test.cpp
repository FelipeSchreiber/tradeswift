#include "../cpp/cvm_daily_informe.hpp"

#include <chrono>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <stdexcept>
#include <string>

namespace fs = std::filesystem;
using namespace tradeswift::cvm;

void require(bool condition, const char* message) {
  if (!condition) throw std::runtime_error(message);
}
std::string read_all(const fs::path& path) {
  std::ifstream input(path, std::ios::binary);
  return {std::istreambuf_iterator<char>(input), {}};
}

int main() {
  const auto stamp = std::chrono::steady_clock::now().time_since_epoch().count();
  const auto directory = fs::temp_directory_path() / ("tradeswift-daily-informe-" + std::to_string(stamp));
  fs::create_directories(directory);
  try {
    const auto combined = directory / "combined_data.csv";
    {
      std::ofstream out(combined, std::ios::binary);
      out << "DT_COMPTC,CNPJ_FUNDO,VALOR,NOME\n2024-01-05,existing,2,old\n";
    }
    const auto extracted = directory / "inf_diario_202401.csv";
    {
      std::ofstream out(extracted, std::ios::binary);
      out << "DT_COMPTC;CNPJ_FUNDO_CLASSE;NOME\n"
          << "2024-01-04;old;before\n"
          << "2024-01-06;new;Jos\xE9\n"
          << "not-a-date;invalid;skip\n";
    }
    const auto archive = directory / "archive.zip";
    { std::ofstream out(archive); out << "temporary"; }

    require(daily_informe_last_date(combined) == std::optional<std::string>("2024-01-05"),
            "max DT_COMPTC should be read from the combined file");
    require(append_daily_informe_files(directory, combined, std::string("2024-01-05")) == 1,
            "only rows strictly after since should be appended");
    const auto appended = read_all(combined);
    require(appended.find("2024-01-06,new,") != std::string::npos,
            "post-2024 schema should map to legacy fields");
    require(appended.find("2024-01-04") == std::string::npos &&
            appended.find("not-a-date") == std::string::npos,
            "old and unparseable incremental rows should be filtered");
    require(appended.find("Jos\xC3\xA9") != std::string::npos,
            "Latin-1 CSV values should be written as UTF-8");
    require(!fs::exists(extracted) && !fs::exists(archive),
            "intermediate files should be removed after append");
    require(daily_informe_last_date(combined) == std::optional<std::string>("2024-01-06"),
            "max date should include appended rows");

    {
      std::ofstream out(combined, std::ios::binary | std::ios::trunc);
      out << "DT_COMPTC,value\n2024-01-01,old\n2024-01-06,new\nbad,invalid\n,missing\n";
    }
    const auto counts = truncate_daily_informe_after(combined, "2024-01-03");
    require(counts.first == 3 && counts.second == 1,
            "truncate should retain earlier, missing, and unparseable dates");
    const auto truncated = read_all(combined);
    require(truncated.find("2024-01-01,old") != std::string::npos &&
            truncated.find("2024-01-06") == std::string::npos &&
            truncated.find("bad,invalid") != std::string::npos &&
            truncated.find(",missing") != std::string::npos,
            "truncate output should match Python date retention rules");
    fs::remove_all(directory);
    std::cout << "CVM daily-informe append and truncate tests passed\n";
  } catch (...) {
    fs::remove_all(directory);
    throw;
  }
}
