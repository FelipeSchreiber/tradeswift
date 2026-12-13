#pragma once

#include <string>
#include <utility>
#include <vector>

namespace tradeswift {
inline std::vector<std::vector<std::string>> parse_delimited(const std::string& content, char delimiter) {
  std::vector<std::vector<std::string>> records;
  std::vector<std::string> record;
  std::string field;
  std::size_t i = 0;
  while (i < content.size()) {
    if (field.empty() && content[i] == '"') {
      ++i;
      while (i < content.size()) {
        if (content[i] == '"') {
          if (i + 1 < content.size() && content[i + 1] == '"') {
            field.push_back('"');
            i += 2;
          } else {
            ++i;
            break;
          }
        } else {
          field.push_back(content[i++]);
        }
      }
    } else {
      while (i < content.size() && content[i] != delimiter &&
             content[i] != '\r' && content[i] != '\n')
        field.push_back(content[i++]);
    }
    if (i < content.size() && content[i] == delimiter) {
      record.push_back(std::move(field));
      field.clear();
      ++i;
      continue;
    }
    record.push_back(std::move(field));
    field.clear();
    records.push_back(std::move(record));
    record.clear();
    if (i < content.size() && content[i] == '\r') ++i;
    if (i < content.size() && content[i] == '\n') ++i;
  }
  if (!field.empty() || !record.empty()) {
    record.push_back(std::move(field));
    records.push_back(std::move(record));
  }
  return records;
}
inline std::vector<std::vector<std::string>> parse_csv(const std::string& content) {
  return parse_delimited(content, ',');
}
}
