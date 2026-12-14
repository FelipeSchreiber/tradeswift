#pragma once
#include <ctime>
#include <iomanip>
#include <sstream>
#include <stdexcept>
#include <string>

namespace tradeswift {
inline long iso_epoch_day(const std::string &date) {
  std::tm value{};
  std::istringstream input(date);
  input >> std::get_time(&value, "%Y-%m-%d");
  if (input.fail() || value.tm_year < -1899)
    throw std::invalid_argument("invalid date " + date);
  auto seconds = timegm(&value);
  std::ostringstream canonical;
  canonical << std::put_time(&value, "%Y-%m-%d");
  if (canonical.str() != date)
    throw std::invalid_argument("invalid date " + date);
  return seconds / 86400;
}
} // namespace tradeswift
