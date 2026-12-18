#pragma once

#include <algorithm>
#include <cctype>
#include <stdexcept>
#include <string>

namespace tradeswift::ckan {
inline bool latin1_encoding(std::string encoding) {
  std::transform(encoding.begin(), encoding.end(), encoding.begin(),
                 [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
  if (encoding == "utf-8" || encoding == "utf8") return false;
  if (encoding == "latin-1" || encoding == "latin1" ||
      encoding == "iso-8859-1" || encoding == "iso8859-1") return true;
  throw std::invalid_argument("unsupported C++ CKAN CSV encoding: " + encoding);
}

inline std::string decode_csv(std::string bytes, const std::string& encoding) {
  if (!latin1_encoding(encoding)) return bytes;
  std::string result;
  result.reserve(bytes.size());
  for (unsigned char c : bytes) {
    if (c < 128) {
      result.push_back(static_cast<char>(c));
    } else {
      result.push_back(static_cast<char>(0xc0 | (c >> 6)));
      result.push_back(static_cast<char>(0x80 | (c & 63)));
    }
  }
  return result;
}
}  // namespace tradeswift::ckan
