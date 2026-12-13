#pragma once

#include "evaluation.hpp"

#include <string>
#include <string_view>

namespace tradeswift {
bool is_data_catalog_path(std::string_view path);
EvaluationResponse data_catalog_route(const std::string& method,
                                      std::string_view path,
                                      std::string_view query,
                                      const std::string& body);
}
