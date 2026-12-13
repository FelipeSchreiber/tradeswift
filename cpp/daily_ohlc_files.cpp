#include "daily_ohlc_files.hpp"
#include "csv.hpp"
#include <cmath>
#include <cstdlib>
#include <fstream>
#include <iomanip>
#include <map>
#include <sstream>
#include <stdexcept>
#include <string>

namespace tradeswift::etl {
namespace {
std::optional<double> numeric(const std::string& text) {
  if (text.empty() || text == "NA" || text == "na" || text == "NaN" || text == "nan") return std::nullopt;
  char* end = nullptr;
  double value = std::strtod(text.c_str(), &end);
  if (end == text.c_str() || !end || *end != '\0' || !std::isfinite(value)) return std::nullopt;
  return value;
}
std::string escape_csv(const std::string& value) {
  if (value.find_first_of(",\"\r\n") == std::string::npos) return value;
  std::string result="\"";
  for (char c : value) { result.push_back(c); if (c=='"') result.push_back('"'); }
  result.push_back('"'); return result;
}
std::string maybe_number(const std::optional<double>& value) {
  if (!value) return "";
  std::ostringstream out; out << std::setprecision(17) << *value; return out.str();
}
}
std::vector<OhlcBar> aggregate_daily_ohlc_csv(const std::filesystem::path& input,
                                              const std::filesystem::path& output) {
  std::ifstream in(input, std::ios::binary);
  if (!in) throw std::runtime_error("Cannot open OHLC input: " + input.string());
  std::string content((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
  auto records=parse_csv(content);
  if (records.empty()) throw std::invalid_argument("OHLC CSV is empty");
  std::map<std::string,std::size_t> columns;
  for(std::size_t i=0;i<records.front().size();++i)columns[records.front()[i]]=i;
  for(const auto* name:{"timestamp","O","H","L","C"})
    if(!columns.count(name))throw std::invalid_argument("OHLC CSV must contain timestamp, O, H, L and C columns: "+input.string());
  std::vector<PriceTick> ticks;
  for(std::size_t i=1;i<records.size();++i){const auto&row=records[i];auto field=[&](const char*name)->std::string{auto index=columns.at(name);return index<row.size()?row[index]:std::string{};};
    std::string timestamp=field("timestamp");if(timestamp.size()<10||timestamp[4]!='-'||timestamp[7]!='-')throw std::invalid_argument("Invalid timestamp: "+timestamp);
    std::string date=timestamp.substr(0,10);auto old_high=numeric(field("H")),old_low=numeric(field("L"));
    // Match the source script, which swaps high and low before aggregating.
    ticks.push_back({date,timestamp,numeric(field("O")),old_low,old_high,numeric(field("C"))});
  }
  auto bars=aggregate_daily_ohlc(ticks);
  for(const auto&bar:bars)if(!bar.low||!bar.close||!(*bar.low<=*bar.close))throw std::runtime_error("There is close higher than low.");
  if(output.has_parent_path())std::filesystem::create_directories(output.parent_path());
  std::ofstream out(output,std::ios::binary);if(!out)throw std::runtime_error("Cannot open OHLC output: "+output.string());
  out<<"date,O,H,L,C\n";
  for(const auto&bar:bars)out<<escape_csv(bar.date)<<','<<maybe_number(bar.open)<<','<<maybe_number(bar.high)<<','<<maybe_number(bar.low)<<','<<maybe_number(bar.close)<<'\n';
  if(!out)throw std::runtime_error("Failed writing OHLC output: "+output.string());
  return bars;
}
}
