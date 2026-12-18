#pragma once

#include "../third_party/nlohmann/json.hpp"
#include <algorithm>
#include <cctype>
#include <map>
#include <regex>
#include <string>
#include <string_view>
#include <utility>

namespace tradeswift::cvm_query {
using J = nlohmann::ordered_json;
inline std::string decode_query(std::string_view text) {
  std::string out;
  auto hex = [](char ch) -> int {
    if (ch >= '0' && ch <= '9') return ch - '0';
    if (ch >= 'a' && ch <= 'f') return ch - 'a' + 10;
    if (ch >= 'A' && ch <= 'F') return ch - 'A' + 10;
    return -1;
  };
  for (std::size_t i = 0; i < text.size(); ++i) {
    if (text[i] == '+') {
      out.push_back(' ');
    } else if (text[i] == '%' && i + 2 < text.size() &&
               hex(text[i + 1]) >= 0 && hex(text[i + 2]) >= 0) {
      out.push_back(static_cast<char>(hex(text[i + 1]) * 16 + hex(text[i + 2])));
      i += 2;
    } else {
      out.push_back(text[i]);
    }
  }
  return out;
}

inline std::map<std::string, std::string> query_args(std::string_view query) {
  std::map<std::string, std::string> args;
  if (!query.empty() && query.front() == '?') query.remove_prefix(1);
  while (!query.empty()) {
    const auto end = query.find('&');
    const auto part = query.substr(0, end);
    const auto equal = part.find('=');
    args[decode_query(part.substr(0, equal))] =
        equal == part.npos ? "" : decode_query(part.substr(equal + 1));
    if (end == query.npos) break;
    query.remove_prefix(end + 1);
  }
  return args;
}

inline std::string lowercase_utf8(std::string value) {
  for (std::size_t i = 0; i < value.size();) {
    const auto first = static_cast<unsigned char>(value[i]);
    if (first >= 'A' && first <= 'Z') {
      value[i] = static_cast<char>(first - 'A' + 'a');
      ++i;
    } else if (first == 0xc3 && i + 1 < value.size()) {
      const auto second = static_cast<unsigned char>(value[i + 1]);
      if (second >= 0x80 && second <= 0x9e && second != 0x97)
        value[i + 1] = static_cast<char>(second + 0x20);
      i += 2;
    } else {
      ++i;
    }
  }
  return value;
}

inline void query_error(J& errors, const char* type, const std::string& value,
                 const std::string& message, J context = nullptr) {
  J item = {{"type", type}, {"loc", {"query", "limit"}},
            {"msg", message}, {"input", value}};
  if (!context.is_null()) item["ctx"] = std::move(context);
  errors.push_back(std::move(item));
}

inline bool parse_limit(const std::string& text, int& limit, J& errors, int maximum = 1000) {
  static const std::regex integer(
      R"(^\s*[+-]?[0-9](?:_?[0-9])*(?:\.0(?:_?0)*)?\s*$)");
  if (!std::regex_match(text, integer)) {
    query_error(errors, "int_parsing", text,
                "Input should be a valid integer, unable to parse string as an integer");
    return false;
  }
  std::string normalized;
  normalized.reserve(text.size());
  for (const char ch : text)
    if (ch != '_') normalized.push_back(ch);
  const auto begin = normalized.find_first_not_of(" \t\n\r\f\v");
  const auto end = normalized.find_last_not_of(" \t\n\r\f\v");
  normalized = normalized.substr(begin, end - begin + 1);
  std::size_t i = 0;
  while (i < normalized.size() && std::isspace(static_cast<unsigned char>(normalized[i]))) ++i;
  bool negative = false;
  if (i < normalized.size() && (normalized[i] == '+' || normalized[i] == '-')) {
    negative = normalized[i] == '-';
    ++i;
  }
  long long value = 0;
  while (i < normalized.size() && normalized[i] >= '0' && normalized[i] <= '9') {
    value = std::min(maximum + 1LL, value * 10 + (normalized[i] - '0'));
    ++i;
  }
  if (negative) value = -value;
  if (value < 1) {
    query_error(errors, "greater_than_equal", text,
                "Input should be greater than or equal to 1", {{"ge", 1}});
    return false;
  }
  if (value > maximum) {
    query_error(errors, "less_than_equal", text,
                "Input should be less than or equal to " + std::to_string(maximum), {{"le", maximum}});
    return false;
  }
  limit = static_cast<int>(value);
  return true;
}

}  // namespace tradeswift::cvm_query
