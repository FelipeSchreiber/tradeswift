#include "iso_day.hpp"
#include "csv_reader.hpp"
#include "fund_industry_time_series.hpp"
#include <algorithm>
#include <cerrno>
#include <fstream>
#include <iostream>
#include <regex>
#include <set>
#include <stdexcept>
#include <sys/wait.h>
#include <unistd.h>

namespace {
namespace fs = std::filesystem;
using Row = std::vector<std::string>;
using tradeswift::read_csv_record;

void write_row(std::ostream &out, const Row &row) {
  for (size_t i = 0; i < row.size(); ++i)
    out << (i ? "," : "") << tradeswift::csv_cell(row[i]);
  out << '\n';
}

size_t header(std::ifstream &file, Row &row, const std::string &key) {
  if (!read_csv_record(file, row))
    throw std::invalid_argument("empty or missing CSV");
  auto it = std::find(row.begin(), row.end(), key);
  if (it == row.end())
    throw std::invalid_argument("missing column " + key);
  return it - row.begin();
}

void filter(const fs::path &input, const std::string &key,
            const fs::path &selector, const std::string &selector_key,
            std::ostream &output) {
  std::ifstream keys(selector), source(input);
  Row row;
  auto k = header(keys, row, selector_key);
  std::set<std::string> ids;
  while (read_csv_record(keys, row))
    if (!row.at(k).empty())
      ids.insert(row[k]);
  auto i = header(source, row, key);
  auto width = row.size();
  write_row(output, row);
  while (read_csv_record(source, row)) {
    if (row.size() == 1 && row[0].empty())
      continue;
    if (row.size() != width)
      throw std::invalid_argument("invalid CSV row width");
    if (ids.count(row[i]))
      write_row(output, row);
  }
  if (source.bad() || keys.bad())
    throw std::runtime_error("CSV read failed");
}

void fetch(const std::string &url, const fs::path &file) {
  pid_t pid = fork();
  if (pid < 0)
    throw std::runtime_error("cannot run curl");
  if (pid == 0) {
    execlp("curl", "curl", "--proto", "=https,http", "--fail", "--silent",
           "--show-error", "--max-time", "120", "--output", file.c_str(), "--",
           url.c_str(), static_cast<char *>(nullptr));
    _exit(127);
  }
  int status;
  while (waitpid(pid, &status, 0) < 0)
    if (errno != EINTR)
      throw std::runtime_error("curl wait failed");
  if (!WIFEXITED(status) || WEXITSTATUS(status))
    throw std::runtime_error("CVM download failed");
}

void latest(std::string base, const fs::path &temp, std::ostream &output) {
  if (base.empty() || base.back() != '/')
    base += '/';
  fetch(base, temp);
  std::ifstream index(temp);
  std::string html((std::istreambuf_iterator<char>(index)), {});
  index.close();
  static const std::regex link(
      R"REG(<a\s+[^>]*\bhref\s*=\s*["']([a-zA-Z0-9_.-]*?([0-9]{4}-[0-9]{2}-[0-9]{2})\.csv)["'])REG",
      std::regex::icase);
  std::string name, day;
  for (auto it = std::sregex_iterator(html.begin(), html.end(), link);
       it != std::sregex_iterator(); ++it) {
    tradeswift::iso_epoch_day((*it)[2].str());
    if ((*it)[2].str() > day) {
      day = (*it)[2];
      name = (*it)[1];
    }
  }
  if (name.empty())
    throw std::invalid_argument("no dated CVM CSV links");
  fetch(base + name, temp);
  std::ifstream source(temp);
  Row row;
  if (!read_csv_record(source, row, ';'))
    throw std::invalid_argument("empty CVM file");
  auto width = row.size();
  write_row(output, row);
  while (read_csv_record(source, row, ';')) {
    if (row.size() != width)
      throw std::invalid_argument("invalid CVM row width");
    write_row(output, row);
  }
}

void run(int argc, char **argv) {
  std::string mode = argc >= 2 ? argv[1] : "";
  if (!((mode == "latest" && argc == 4) ||
        ((mode == "filter" || mode == "cached-filter") && argc == 7)))
    throw std::invalid_argument(
        "Usage: fund-csv latest <directory-url> <out> | filter|cached-filter "
        "<source> <column> <selector> <key> <out>");
  fs::path output = fs::absolute(argv[argc - 1]);
  if (fs::exists(output) && mode != "latest" &&
      (fs::equivalent(output, argv[2]) || fs::equivalent(output, argv[4])))
    throw std::invalid_argument("input and output must differ");
  if (mode == "cached-filter" && tradeswift::funds::modified_today(output))
    return;
  fs::create_directories(output.parent_path());
  auto pattern = (output.parent_path() / ".fund-csv-XXXXXX").string();
  if (!mkdtemp(pattern.data()))
    throw std::runtime_error("cannot create staging directory");
  fs::path stage = pattern;
  try {
    std::ofstream file(stage / "data");
    file.exceptions(std::ios::failbit | std::ios::badbit);
    if (mode == "latest")
      latest(argv[2], stage / "download", file);
    else
      filter(argv[2], argv[3], argv[4], argv[5], file);
    file.close();
    fs::rename(stage / "data", output);
  } catch (...) {
    fs::remove_all(stage);
    throw;
  }
  fs::remove_all(stage);
}
} // namespace
int main(int argc, char **argv) {
  try {
    run(argc, argv);
  } catch (const std::exception &e) {
    std::cerr << e.what() << '\n';
    return 2;
  }
}
