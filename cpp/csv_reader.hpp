#pragma once

#include <istream>
#include <string>
#include <utility>
#include <vector>

namespace tradeswift {
inline bool read_csv_record(std::istream &input,
                            std::vector<std::string> &fields) {
  fields.clear();
  std::string field;
  bool quoted = false, consumed = false;
  char ch;
  while (input.get(ch)) {
    consumed = true;
    if (quoted) {
      if (ch == '"') {
        if (input.peek() == '"') {
          input.get(ch);
          field += '"';
        } else
          quoted = false;
      } else
        field += ch;
      continue;
    }
    if (ch == '"' && field.empty()) {
      quoted = true;
      continue;
    }
    if (ch == ',') {
      fields.push_back(std::move(field));
      field.clear();
      continue;
    }
    if (ch == '\n') {
      fields.push_back(std::move(field));
      return true;
    }
    if (ch == '\r')
      continue;
    field += ch;
  }
  if (!consumed)
    return false;
  fields.push_back(std::move(field));
  return true;
}
} // namespace tradeswift
