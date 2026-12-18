#pragma once

#include <filesystem>
#include <map>
#include <optional>
#include <string>
#include <vector>

namespace tradeswift::cvm {
struct OpenFundDataset {
  std::vector<std::string> columns;
  std::vector<std::map<std::string,std::optional<std::string>>> rows;
};
OpenFundDataset gather_open_fund_data(const std::filesystem::path& extract_dir);
void write_open_fund_data(const std::filesystem::path& destination,const OpenFundDataset& dataset);
}
