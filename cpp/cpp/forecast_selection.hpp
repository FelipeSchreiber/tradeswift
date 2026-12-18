#pragma once
#include "../third_party/nlohmann/json.hpp"
#include "forecast_side.hpp"

namespace tradeswift::forecast {
nlohmann::ordered_json select_model(const SideData &data,
                                    const std::filesystem::path &output,
                                    const std::string &asset,
                                    const std::string &mode);
}
