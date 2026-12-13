#include "data_catalog.hpp"

#include "csv.hpp"
#include "../third_party/nlohmann/json.hpp"

#include <algorithm>
#include <array>
#include <charconv>
#include <cctype>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdint>
#include <cstdlib>
#include <ctime>
#include <filesystem>
#include <fstream>
#include <iomanip>
#include <iterator>
#include <limits>
#include <map>
#include <optional>
#include <regex>
#include <sstream>
#include <stdexcept>
#include <string>
#include <thread>
#include <vector>

namespace tradeswift {
namespace {
using J = nlohmann::ordered_json;

std::filesystem::path ckan_root() {
  const char* configured = std::getenv("TRADESWIFT_CKAN_DIR");
  return configured && *configured ? configured : "data_lake/ckan";
}

std::filesystem::path dataset_dir(const std::string& org,
                                  const std::string& name) {
  return ckan_root() / org / name;
}

J read_json(const std::filesystem::path& path) {
  std::ifstream input(path, std::ios::binary);
  if (!input) throw std::runtime_error("datapackage.json não encontrado: " + path.string());
  J result;
  input >> result;
  return result;
}

std::string url_decode(std::string_view value) {
  std::string out;
  out.reserve(value.size());
  for (std::size_t i = 0; i < value.size(); ++i) {
    if (value[i] == '%' && i + 2 < value.size()) {
      unsigned int byte = 0;
      const auto first = value.data() + i + 1;
      const auto parsed = std::from_chars(first, first + 2, byte, 16);
      if (parsed.ec == std::errc{} && parsed.ptr == first + 2) {
        out.push_back(static_cast<char>(byte));
        i += 2;
        continue;
      }
    }
    out.push_back(value[i] == '+' ? ' ' : value[i]);
  }
  return out;
}

std::vector<std::string> split_path(std::string_view path) {
  std::vector<std::string> result;
  std::size_t begin = 0;
  while (begin < path.size()) {
    while (begin < path.size() && path[begin] == '/') ++begin;
    if (begin == path.size()) break;
    auto end = path.find('/', begin);
    if (end == std::string_view::npos) end = path.size();
    result.push_back(url_decode(path.substr(begin, end - begin)));
    begin = end;
  }
  return result;
}

J resource_summary(const J& resource) {
  J result = J::object();
  for (const char* key : {"name", "path", "format", "bytes", "rowcount", "hash", "last_modified"})
    if (resource.contains(key)) result[key] = resource[key];
  const auto fields = resource.value("schema", J::object()).value("fields", J::array());
  result["n_fields"] = fields.is_array() ? fields.size() : 0;
  result["primary_key"] = resource.value("schema", J::object()).value("primaryKey", J::array());
  return result;
}

J enrich_dataset(const J& dataset) {
  const std::string org = dataset.value("owner_org", "—");
  const std::string name = dataset.value("name", "");
  J resources = J::array();
  const auto datapackage_path = dataset_dir(org, name) / "datapackage.json";
  try {
    const J datapackage = read_json(datapackage_path);
    for (const auto& resource : datapackage.value("resources", J::array()))
      resources.push_back(resource_summary(resource));
  } catch (const std::runtime_error&) {
    if (std::filesystem::exists(datapackage_path)) throw;
    for (const auto& resource : dataset.value("resources", J::array()))
      resources.push_back(J{{"name", resource}});
  }
  std::int64_t bytes = 0, rows = 0;
  for (const auto& resource : resources) {
    if (resource.contains("bytes") && resource["bytes"].is_number()) bytes += resource["bytes"].get<std::int64_t>();
    if (resource.contains("rowcount") && resource["rowcount"].is_number()) rows += resource["rowcount"].get<std::int64_t>();
  }
  J result = J::object();
  for (const char* key : {"id", "name", "title", "version", "keywords", "last_modified"})
    if (dataset.contains(key)) result[key] = dataset[key];
  result["owner_org"] = org;
  result["bytes"] = bytes;
  result["rowcount"] = rows;
  result["resources"] = std::move(resources);
  return result;
}

J csv_value(const std::string& value) {
  if (value.empty() || value == "NA" || value == "NaN" || value == "nan" || value == "null") return nullptr;
  if (value == "True" || value == "true") return true;
  if (value == "False" || value == "false") return false;
  if (value.find_first_of(".eE") == std::string::npos) {
    std::int64_t integer = 0;
    const auto result = std::from_chars(value.data(), value.data() + value.size(), integer);
    if (result.ec == std::errc{} && result.ptr == value.data() + value.size()) return integer;
  }
  char* end = nullptr;
  const double number = std::strtod(value.c_str(), &end);
  if (end == value.c_str() + value.size() && std::isfinite(number)) return number;
  return value;
}

J json_table(const std::filesystem::path& path, const std::string& format,
             std::size_t limit) {
  std::ifstream input(path, std::ios::binary);
  if (!input) throw std::runtime_error("cannot open resource file");
  J columns = J::array(), rows = J::array();
  if (format == "csv") {
    const std::string content((std::istreambuf_iterator<char>(input)), {});
    const auto records = parse_csv(content);
    if (records.empty()) return {{"columns", columns}, {"rows", rows}};
    for (const auto& column : records.front()) columns.push_back(column);
    for (std::size_t i = 1; i < records.size() && rows.size() < limit; ++i) {
      const auto& record = records[i];
      if (record.size() == 1 && record[0].empty()) continue;
      J row = J::array();
      for (std::size_t c = 0; c < columns.size(); ++c)
        row.push_back(c < record.size() ? csv_value(record[c]) : J(nullptr));
      rows.push_back(std::move(row));
    }
  } else if (format == "json") {
    J data;
    input >> data;
    if (data.is_array() && !data.empty() && data.front().is_object()) {
      for (auto it = data.front().begin(); it != data.front().end(); ++it) columns.push_back(it.key());
      for (const auto& item : data) {
        if (rows.size() == limit) break;
        J row = J::array();
        for (const auto& col : columns) row.push_back(item.value(col.get<std::string>(), J(nullptr)));
        rows.push_back(std::move(row));
      }
    } else if (data.is_object()) {
      std::size_t size = 0;
      for (auto it = data.begin(); it != data.end(); ++it) {
        columns.push_back(it.key());
        if (it->is_array()) size = std::max(size, it->size());
      }
      for (std::size_t i = 0; i < std::min(limit, size); ++i) {
        J row = J::array();
        for (const auto& col : columns) {
          const auto& values = data.at(col.get<std::string>());
          row.push_back(values.is_array() && i < values.size() ? values[i] : J(nullptr));
        }
        rows.push_back(std::move(row));
      }
    }
  } else if (format == "ndjson") {
    std::string line;
    std::vector<J> items;
    while (items.size() < limit && std::getline(input, line)) {
      if (!line.empty()) items.push_back(J::parse(line));
    }
    if (!items.empty() && items.front().is_object())
      for (auto it = items.front().begin(); it != items.front().end(); ++it) columns.push_back(it.key());
    for (const auto& item : items) {
      J row = J::array();
      for (const auto& col : columns) row.push_back(item.value(col.get<std::string>(), J(nullptr)));
      rows.push_back(std::move(row));
    }
  } else {
    throw std::invalid_argument("Formato não suportado: " + format);
  }
  return {{"columns", std::move(columns)}, {"rows", std::move(rows)}};
}

std::string query_value(std::string_view query, std::string_view key) {
  if (!query.empty() && query.front() == '?') query.remove_prefix(1);
  while (!query.empty()) {
    const auto amp = query.find('&');
    const auto part = query.substr(0, amp);
    const auto eq = part.find('=');
    if (url_decode(part.substr(0, eq)) == key)
      return eq == std::string_view::npos ? "" : url_decode(part.substr(eq + 1));
    if (amp == std::string_view::npos) break;
    query.remove_prefix(amp + 1);
  }
  return {};
}

EvaluationResponse error(int status, const std::string& detail);

std::int64_t iso_to_millis(const std::string& value) {
  static const std::regex pattern(
      R"(^([0-9]{4})-([0-9]{2})-([0-9]{2})(?:[T ]([0-9]{2}):([0-9]{2}):([0-9]{2})(?:\.([0-9]+))?(Z|[+-][0-9]{2}:?[0-9]{2})?)?$)");
  std::smatch match;
  if (!std::regex_match(value, match, pattern))
    throw std::invalid_argument("Invalid ISO datetime: " + value);
  std::tm tm{};
  tm.tm_year = std::stoi(match[1]) - 1900;
  tm.tm_mon = std::stoi(match[2]) - 1;
  tm.tm_mday = std::stoi(match[3]);
  if (match[4].matched) {
    tm.tm_hour = std::stoi(match[4]);
    tm.tm_min = std::stoi(match[5]);
    tm.tm_sec = std::stoi(match[6]);
  }
  const std::time_t seconds = timegm(&tm);
  int millis = 0;
  if (match[7].matched) {
    std::string fraction = match[7];
    fraction.resize(3, '0');
    millis = std::stoi(fraction.substr(0, 3));
  }
  int offset_minutes = 0;
  if (match[8].matched && match[8].str() != "Z") {
    std::string offset = match[8];
    const int sign = offset.front() == '-' ? -1 : 1;
    offset.erase(offset.begin());
    offset.erase(std::remove(offset.begin(), offset.end(), ':'), offset.end());
    offset_minutes = sign * (std::stoi(offset.substr(0, 2)) * 60 + std::stoi(offset.substr(2, 2)));
  }
  const auto result = static_cast<std::int64_t>(seconds) * 1000 + millis - offset_minutes * 60'000LL;
  if (tm.tm_mday < 1 || tm.tm_mday > 31 || tm.tm_mon < 0 || tm.tm_mon > 11 ||
      tm.tm_hour > 23 || tm.tm_min > 59 || tm.tm_sec > 59)
    throw std::invalid_argument("Invalid ISO datetime: " + value);
  return result;
}

std::string url_encode(std::string_view value) {
  constexpr char digits[] = "0123456789ABCDEF";
  std::string result;
  for (const unsigned char ch : value) {
    if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') ||
        (ch >= '0' && ch <= '9') || ch == '-' || ch == '_' || ch == '.' || ch == '~') {
      result.push_back(static_cast<char>(ch));
    } else {
      result.push_back('%');
      result.push_back(digits[ch >> 4]);
      result.push_back(digits[ch & 15]);
    }
  }
  return result;
}

std::string curl_get(const std::string& url) {
  // URL components are percent encoded above; shell quoting keeps the complete
  // URI as one argument without allowing request data to become shell syntax.
  std::string command = "curl --fail --silent --show-error --max-time 15 '";
  for (char ch : url) {
    if (ch == '\'') command += "'\\''";
    else command.push_back(ch);
  }
  command += "'";
  FILE* pipe = popen(command.c_str(), "r");
  if (!pipe) throw std::runtime_error("could not start curl for Binance request");
  std::string response;
  std::array<char, 8192> buffer{};
  while (const auto count = std::fread(buffer.data(), 1, buffer.size(), pipe))
    response.append(buffer.data(), count);
  const int status = pclose(pipe);
  if (status != 0) throw std::runtime_error("Binance HTTP request failed");
  return response;
}

std::string canonical_number(double number) {
  if (!std::isfinite(number)) throw std::invalid_argument("non-finite Binance value");
  char buffer[64];
  const auto result = std::to_chars(buffer, buffer + sizeof(buffer), number,
                                    std::chars_format::general);
  if (result.ec != std::errc{}) throw std::runtime_error("number formatting failed");
  std::string text(buffer, result.ptr);
  if (text.find_first_of(".eE") == std::string::npos) text += ".0";
  return text;
}

std::string csv_escape(const std::string& value) {
  if (value.find_first_of(",\"\r\n") == std::string::npos) return value;
  std::string out = "\"";
  for (char ch : value) {
    if (ch == '"') out.push_back('"');
    out.push_back(ch);
  }
  out.push_back('"');
  return out;
}

std::string timestamp_text(std::int64_t millis) {
  const auto seconds = static_cast<std::time_t>(millis / 1000);
  const int remainder = static_cast<int>(millis % 1000);
  std::tm tm{};
  gmtime_r(&seconds, &tm);
  std::ostringstream out;
  out << std::put_time(&tm, "%Y-%m-%d %H:%M:%S");
  if (remainder != 0) out << '.' << std::setw(6) << std::setfill('0') << remainder * 1000;
  out << "+00:00";
  return out.str();
}

std::string date_text(std::int64_t millis) {
  const auto seconds = static_cast<std::time_t>(millis / 1000);
  std::tm tm{};
  gmtime_r(&seconds, &tm);
  std::ostringstream out;
  out << std::put_time(&tm, "%Y-%m-%d");
  return out.str();
}

std::string utc_now() {
  const auto now = std::chrono::system_clock::now();
  const auto seconds = std::chrono::system_clock::to_time_t(now);
  std::tm tm{};
  gmtime_r(&seconds, &tm);
  std::ostringstream out;
  out << std::put_time(&tm, "%Y-%m-%dT%H:%M:%S+00:00");
  return out.str();
}

std::string sha256(std::string_view input) {
  static constexpr std::array<std::uint32_t, 64> k = {
      0x428a2f98,0x71374491,0xb5c0fbcf,0xe9b5dba5,0x3956c25b,0x59f111f1,0x923f82a4,0xab1c5ed5,
      0xd807aa98,0x12835b01,0x243185be,0x550c7dc3,0x72be5d74,0x80deb1fe,0x9bdc06a7,0xc19bf174,
      0xe49b69c1,0xefbe4786,0x0fc19dc6,0x240ca1cc,0x2de92c6f,0x4a7484aa,0x5cb0a9dc,0x76f988da,
      0x983e5152,0xa831c66d,0xb00327c8,0xbf597fc7,0xc6e00bf3,0xd5a79147,0x06ca6351,0x14292967,
      0x27b70a85,0x2e1b2138,0x4d2c6dfc,0x53380d13,0x650a7354,0x766a0abb,0x81c2c92e,0x92722c85,
      0xa2bfe8a1,0xa81a664b,0xc24b8b70,0xc76c51a3,0xd192e819,0xd6990624,0xf40e3585,0x106aa070,
      0x19a4c116,0x1e376c08,0x2748774c,0x34b0bcb5,0x391c0cb3,0x4ed8aa4a,0x5b9cca4f,0x682e6ff3,
      0x748f82ee,0x78a5636f,0x84c87814,0x8cc70208,0x90befffa,0xa4506ceb,0xbef9a3f7,0xc67178f2};
  std::array<std::uint32_t, 8> h = {0x6a09e667,0xbb67ae85,0x3c6ef372,0xa54ff53a,
                                     0x510e527f,0x9b05688c,0x1f83d9ab,0x5be0cd19};
  std::vector<unsigned char> data(input.begin(), input.end());
  const std::uint64_t bit_length = static_cast<std::uint64_t>(data.size()) * 8;
  data.push_back(0x80);
  while (data.size() % 64 != 56) data.push_back(0);
  for (int shift = 56; shift >= 0; shift -= 8) data.push_back(static_cast<unsigned char>(bit_length >> shift));
  auto rotate = [](std::uint32_t value, unsigned int bits) { return (value >> bits) | (value << (32 - bits)); };
  for (std::size_t offset = 0; offset < data.size(); offset += 64) {
    std::array<std::uint32_t, 64> w{};
    for (std::size_t i = 0; i < 16; ++i) {
      const std::size_t j = offset + i * 4;
      w[i] = (static_cast<std::uint32_t>(data[j]) << 24) | (static_cast<std::uint32_t>(data[j+1]) << 16) |
             (static_cast<std::uint32_t>(data[j+2]) << 8) | data[j+3];
    }
    for (std::size_t i = 16; i < 64; ++i) {
      const std::uint32_t s0 = rotate(w[i-15], 7) ^ rotate(w[i-15], 18) ^ (w[i-15] >> 3);
      const std::uint32_t s1 = rotate(w[i-2], 17) ^ rotate(w[i-2], 19) ^ (w[i-2] >> 10);
      w[i] = w[i-16] + s0 + w[i-7] + s1;
    }
    auto [a0,b0,c0,d0,e0,f0,g0,h0] = h;
    for (std::size_t i = 0; i < 64; ++i) {
      const std::uint32_t s1 = rotate(e0, 6) ^ rotate(e0, 11) ^ rotate(e0, 25);
      const std::uint32_t ch = (e0 & f0) ^ (~e0 & g0);
      const std::uint32_t temp1 = h0 + s1 + ch + k[i] + w[i];
      const std::uint32_t s0 = rotate(a0, 2) ^ rotate(a0, 13) ^ rotate(a0, 22);
      const std::uint32_t maj = (a0 & b0) ^ (a0 & c0) ^ (b0 & c0);
      const std::uint32_t temp2 = s0 + maj;
      h0=g0; g0=f0; f0=e0; e0=d0+temp1; d0=c0; c0=b0; b0=a0; a0=temp1+temp2;
    }
    h[0]+=a0; h[1]+=b0; h[2]+=c0; h[3]+=d0; h[4]+=e0; h[5]+=f0; h[6]+=g0; h[7]+=h0;
  }
  std::ostringstream out;
  out << std::hex << std::setfill('0');
  for (auto value : h) out << std::setw(8) << value;
  return out.str();
}

EvaluationResponse ingest_binance(const std::string& body) {
  struct ValidationError final : std::runtime_error { using std::runtime_error::runtime_error; };
  try {
    if (body.empty()) return error(422, "request must be an object");
    const J request = J::parse(body);
    if (!request.is_object()) return error(422, "request must be an object");
    const auto text_field = [&request](const char* name, const std::string& fallback, bool nullable) {
      if (!request.contains(name)) return fallback;
      if (request[name].is_null() && nullable) return std::string{};
      if (!request[name].is_string()) throw ValidationError(std::string(name) + " must be a string");
      return request[name].get<std::string>();
    };
    const std::string symbol = text_field("symbol", "BTCUSDT", false);
    const std::string interval = text_field("interval", "1d", false);
    const std::string start = text_field("start", "", true);
    const std::string end = text_field("end", "", true);
    std::optional<std::int64_t> requested_limit = 1000;
    if (request.contains("limit")) {
      if (request["limit"].is_null()) requested_limit.reset();
      else if (request["limit"].is_number_integer()) requested_limit = request["limit"].get<std::int64_t>();
      else if (request["limit"].is_boolean()) requested_limit = request["limit"].get<bool>() ? 1 : 0;
      else if (request["limit"].is_number_float()) {
        const auto number = request["limit"].get<double>();
        if (!std::isfinite(number) || std::trunc(number) != number ||
            number < static_cast<double>(std::numeric_limits<std::int64_t>::min()) ||
            number > static_cast<double>(std::numeric_limits<std::int64_t>::max()))
          return error(422, "limit must be an integer");
        requested_limit = static_cast<std::int64_t>(number);
      }
      else if (request["limit"].is_string()) {
        const auto text = request["limit"].get<std::string>();
        std::int64_t value = 0;
        const auto parsed = std::from_chars(text.data(), text.data() + text.size(), value);
        if (parsed.ec != std::errc{} || parsed.ptr != text.data() + text.size()) return error(422, "limit must be an integer");
        requested_limit = value;
      } else return error(422, "limit must be an integer");
    }
    BinanceKlinesRequest fetch_request;
    fetch_request.symbol = symbol;
    fetch_request.interval = interval;
    if (!start.empty()) fetch_request.start = start;
    if (!end.empty()) fetch_request.end = end;
    fetch_request.limit = start.empty() ? requested_limit : std::optional<std::int64_t>{};
    const auto candles = fetch_binance_klines(fetch_request);
    if (candles.empty()) throw std::runtime_error("Nenhum candle retornado para " + symbol + " " + interval + ".");

    const std::string sym = [&] { auto v=symbol; std::transform(v.begin(),v.end(),v.begin(),[](unsigned char c){return static_cast<char>(std::tolower(c));}); return v; }();
    const std::string ival = [&] { auto v=interval; std::transform(v.begin(),v.end(),v.begin(),[](unsigned char c){return static_cast<char>(std::tolower(c));}); return v; }();
    const std::string dataset_name = "binance-" + sym + "-" + ival;
    const std::string resource_name = sym + "-" + ival;
    const std::string columns[] = {"symbol","interval","open_time","open","high","low","close","volume","close_time","quote_volume","trades","taker_buy_base","taker_buy_quote"};
    std::string csv;
    for (std::size_t i=0;i<std::size(columns);++i) { if(i)csv+=','; csv+=columns[i]; }
    csv+='\n';
    for (const auto& c : candles) {
      const std::string fields[] = {symbol,interval,timestamp_text(c.open_time_ms),canonical_number(c.open),canonical_number(c.high),
          canonical_number(c.low),canonical_number(c.close),canonical_number(c.volume),timestamp_text(c.close_time_ms),
          canonical_number(c.quote_volume),std::to_string(c.trades),canonical_number(c.taker_buy_base),canonical_number(c.taker_buy_quote)};
      for (std::size_t i=0;i<std::size(fields);++i) { if(i)csv+=','; csv+=csv_escape(fields[i]); }
      csv+='\n';
    }
    const auto root = ckan_root();
    const auto directory = root / "binance" / dataset_name;
    std::filesystem::create_directories(directory);
    const auto data_path = directory / (resource_name + ".csv");
    { std::ofstream output(data_path, std::ios::binary); if(!output)throw std::runtime_error("cannot write CKAN resource"); output.write(csv.data(), static_cast<std::streamsize>(csv.size())); }
    const std::string now = utc_now();
    const std::string coverage_start = date_text(candles.front().open_time_ms);
    const std::string coverage_end = date_text(candles.back().open_time_ms);
    J fields = J::array();
    const std::map<std::string,std::string> docs = {
      {"symbol","Par negociado (ex.: BTCUSDT)."},{"interval","Intervalo do candle (ex.: 1d)."},
      {"open_time","Início do candle (UTC)."},{"open","Preço de abertura."},{"high","Máxima do período."},
      {"low","Mínima do período."},{"close","Preço de fechamento."},{"volume","Volume na moeda base."},
      {"close_time","Fim do candle (UTC)."},{"quote_volume","Volume na moeda de cotação."},
      {"trades","Número de negócios no período."},{"taker_buy_base","Volume comprador (base)."},
      {"taker_buy_quote","Volume comprador (cotação)."}};
    for (const auto& column : columns) {
      std::string type = column == "open_time" || column == "close_time" ? "datetime" : column == "trades" ? "integer" :
          (column == "open" || column == "high" || column == "low" || column == "close" || column == "volume" ||
           column == "quote_volume" || column == "taker_buy_base" || column == "taker_buy_quote") ? "number" : "string";
      fields.push_back({{"name",column},{"type",type},{"description",docs.at(column)}});
    }
    const auto hash = "sha256:" + sha256(csv);
    J resource = {{"name",resource_name},{"path",resource_name+".csv"},{"format","csv"},{"mediatype","text/csv"},
        {"encoding","utf-8"},{"description","OHLCV "+symbol+" "+interval+" (1 linha por candle)."},
        {"created",now},{"last_modified",now},{"bytes",csv.size()},{"hash",hash},{"rowcount",candles.size()},
        {"schema",{{"fields",fields},{"primaryKey",J::array({"open_time"})}}}};
    const std::string title = "Binance " + symbol + " " + interval + " OHLCV";
    J datapackage = {{"name",dataset_name},{"title",title},
        {"description","Candles históricos OHLCV de "+symbol+" no intervalo "+interval+
            ", coletados da Binance Spot API. Cobertura: "+coverage_start+" a "+coverage_end+"."},
        {"owner_org","binance"},{"version","1.0.0"},{"keywords",J::array({"crypto","ohlcv","binance",sym,interval})},
        {"created",now},{"last_modified",now},{"licenses",J::array({{{"name","binance-terms"},{"title","Binance API Terms of Use"},{"path","https://www.binance.com/en/terms"}}})},
        {"sources",J::array({{{"title","Binance Spot API · klines"},{"path","https://api.binance.com/api/v3/klines"}}})},
        {"extras",{{"symbol",symbol},{"interval",interval},{"coverage_start",coverage_start},{"coverage_end",coverage_end},{"frequency",interval}}},
        {"resources",J::array({resource})}};
    { std::ofstream output(directory/"datapackage.json",std::ios::binary); if(!output)throw std::runtime_error("cannot write datapackage.json"); output<<datapackage.dump(2); }

    J catalog = {{"updated",nullptr},{"datasets",J::array()}};
    const auto catalog_path = root/"catalog.json";
    if (std::filesystem::exists(catalog_path)) catalog = read_json(catalog_path);
    J catalog_entries = J::array();
    for (const auto& item : catalog.value("datasets",J::array()))
      if (item.value("id","") != "binance/"+dataset_name) catalog_entries.push_back(item);
    catalog_entries.push_back({{"id","binance/"+dataset_name},{"name",dataset_name},{"title",title},
        {"owner_org","binance"},{"version","1.0.0"},{"keywords",datapackage["keywords"]},
        {"path","binance/"+dataset_name},{"resources",J::array({resource_name})},{"last_modified",now}});
    std::sort(catalog_entries.begin(),catalog_entries.end(),[](const J& a,const J& b){return a.value("id","")<b.value("id","");});
    catalog["updated"] = now;
    catalog["datasets"] = std::move(catalog_entries);
    { std::ofstream output(catalog_path,std::ios::binary); if(!output)throw std::runtime_error("cannot write catalog.json"); output<<catalog.dump(2); }
    return {200,J{{"ok",true},{"dataset_id","binance/binance-"+sym+"-"+ival},
        {"rows",candles.size()},{"coverage_start",timestamp_text(candles.front().open_time_ms)},
        {"coverage_end",timestamp_text(candles.back().open_time_ms)},
        {"datapackage",std::filesystem::absolute(directory/"datapackage.json").lexically_normal().string()}}.dump()};
  } catch (const ValidationError& ex) {
    return error(422, ex.what());
  } catch (const std::exception& ex) {
    return error(502, std::string("Falha na ingestão: ") + ex.what());
  }
}

EvaluationResponse error(int status, const std::string& detail) {
  return {status, J{{"detail", detail}}.dump()};
}

EvaluationResponse catalog_response() {
  J catalog = {{"updated", nullptr}, {"datasets", J::array()}};
  const auto path = ckan_root() / "catalog.json";
  if (std::filesystem::exists(path)) {
    try { catalog = read_json(path); }
    catch (const std::exception& ex) { return error(500, std::string("Falha ao ler catálogo: ") + ex.what()); }
  }
  J datasets = J::array();
  J by_org = J::object();
  std::int64_t resource_count = 0, bytes = 0, rows = 0;
  const J source = catalog.value("datasets", J::array());
  if (!source.is_array()) return error(500, "Falha ao ler catálogo: datasets must be an array");
  try {
    for (const auto& dataset : source) {
      J enriched = enrich_dataset(dataset);
      const auto org = enriched.value("owner_org", "—");
      by_org[org] = by_org.value(org, 0) + 1;
      for (const auto& resource : enriched["resources"]) {
        ++resource_count;
        if (resource.contains("bytes") && resource["bytes"].is_number()) bytes += resource["bytes"].get<std::int64_t>();
        if (resource.contains("rowcount") && resource["rowcount"].is_number()) rows += resource["rowcount"].get<std::int64_t>();
      }
      datasets.push_back(std::move(enriched));
    }
  } catch (const std::exception& ex) {
    return error(500, std::string("Falha ao ler catálogo: ") + ex.what());
  }
  J result = {{"updated", catalog.value("updated", J(nullptr))},
              {"stats", {{"n_datasets", source.size()}, {"n_resources", resource_count},
                         {"n_orgs", by_org.size()}, {"total_bytes", bytes},
                         {"total_rows", rows}, {"by_org", by_org}}},
              {"datasets", datasets}};
  return {200, result.dump()};
}

EvaluationResponse dataset_response(const std::string& org, const std::string& name) {
  const auto path = dataset_dir(org, name) / "datapackage.json";
  try { return {200, read_json(path).dump()}; }
  catch (const std::exception& ex) {
    if (!std::filesystem::exists(path)) return error(404, std::string(ex.what()));
    return error(500, std::string("Falha ao ler datapackage.json: ") + ex.what());
  }
}

EvaluationResponse preview_response(const std::string& org, const std::string& name,
                                    const std::string& resource_name,
                                    std::string_view query) {
  const auto package_path = dataset_dir(org, name) / "datapackage.json";
  J datapackage;
  try { datapackage = read_json(package_path); }
  catch (const std::exception& ex) {
    return error(std::filesystem::exists(package_path) ? 500 : 404, ex.what());
  }
  J resource;
  bool found = false;
  for (const auto& candidate : datapackage.value("resources", J::array())) {
    if (candidate.value("name", "") == resource_name) { resource = candidate; found = true; break; }
  }
  if (!found) return error(404, "Recurso '" + resource_name + "' não existe.");
  int limit = 20;
  const auto limit_text = query_value(query, "limit");
  if (!limit_text.empty()) {
    const auto parsed = std::from_chars(limit_text.data(), limit_text.data() + limit_text.size(), limit);
    if (parsed.ec != std::errc{} || parsed.ptr != limit_text.data() + limit_text.size() || limit < 1 || limit > 500)
      return error(422, "limit must be between 1 and 500");
  }
  const std::string format = resource.value("format", "csv");
  const auto file = dataset_dir(org, name) / resource.value("path", "");
  if (!std::filesystem::exists(file)) return error(404, "Arquivo não encontrado: " + file.string());
  try {
    J table = json_table(file, format, static_cast<std::size_t>(limit));
    table["rowcount"] = resource.value("rowcount", J(nullptr));
    table["preview_rows"] = table["rows"].size();
    return {200, table.dump()};
  } catch (const std::invalid_argument& ex) {
    return error(400, ex.what());
  } catch (const std::exception& ex) {
    return error(500, std::string("Falha ao ler recurso: ") + ex.what());
  }
}
}

std::vector<BinanceKline> fetch_binance_klines(const BinanceKlinesRequest& request) {
  if (!std::regex_match(request.symbol, std::regex("[A-Za-z0-9_]{1,30}")))
    throw std::invalid_argument("Invalid Binance symbol");
  static const std::map<std::string, std::int64_t> intervals = {
      {"1m",60000},{"3m",180000},{"5m",300000},{"15m",900000},{"30m",1800000},
      {"1h",3600000},{"2h",7200000},{"4h",14400000},{"6h",21600000},{"8h",28800000},
      {"12h",43200000},{"1d",86400000},{"3d",259200000},{"1w",604800000}};
  const auto step_it = intervals.find(request.interval);
  if (step_it == intervals.end()) throw std::invalid_argument("Intervalo inválido: '" + request.interval + "'");
  const auto step = step_it->second;
  auto start_ms = request.start_time_ms;
  auto end_ms = request.end_time_ms;
  if (!start_ms && request.start) start_ms = iso_to_millis(*request.start);
  if (!end_ms && request.end) end_ms = iso_to_millis(*request.end);
  const bool start_given = request.start.has_value() || request.start_time_ms.has_value();
  if (!start_ms && request.limit) {
    const auto anchor = end_ms.value_or(std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::system_clock::now().time_since_epoch()).count());
    start_ms = anchor - *request.limit * step;
  }
  std::string api_base = request.api_base;
  if (api_base.empty()) {
    const char* configured = std::getenv("TRADESWIFT_BINANCE_API");
    api_base = configured && *configured ? configured : "https://api.binance.com";
  }
  while (!api_base.empty() && api_base.back() == '/') api_base.pop_back();

  std::map<std::int64_t, BinanceKline> unique;
  std::optional<std::int64_t> cursor = start_ms;
  std::size_t seen = 0;
  const auto numeric = [](const J& value) {
    if (value.is_number()) return value.get<double>();
    if (value.is_string()) return std::stod(value.get<std::string>());
    throw std::runtime_error("Binance candle field is not numeric");
  };
  const auto integer = [](const J& value) {
    if (value.is_number_integer()) return value.get<std::int64_t>();
    if (value.is_string()) return static_cast<std::int64_t>(std::stoll(value.get<std::string>()));
    throw std::runtime_error("Binance candle field is not an integer");
  };
  while (true) {
    std::string url = api_base + "/api/v3/klines?symbol=" + url_encode(request.symbol) +
        "&interval=" + url_encode(request.interval) + "&limit=1000";
    if (cursor) url += "&startTime=" + std::to_string(*cursor);
    if (end_ms) url += "&endTime=" + std::to_string(*end_ms);
    const J batch = J::parse(curl_get(url));
    if (!batch.is_array()) throw std::runtime_error("Resposta inválida da Binance.");
    if (batch.empty()) break;
    for (const auto& raw : batch) {
      if (!raw.is_array() || raw.size() < 12) throw std::runtime_error("Kline inválida recebida da Binance.");
      BinanceKline kline{request.symbol, request.interval, integer(raw[0]), numeric(raw[1]), numeric(raw[2]),
          numeric(raw[3]), numeric(raw[4]), numeric(raw[5]), integer(raw[6]), numeric(raw[7]),
          integer(raw[8]), numeric(raw[9]), numeric(raw[10])};
      unique.try_emplace(kline.open_time_ms, std::move(kline));
    }
    seen += batch.size();
    if (request.limit && !start_given && static_cast<std::int64_t>(seen) >= *request.limit) break;
    if (batch.size() < 1000) break;
    cursor = integer(batch.back()[0]) + step;
    if (end_ms && *cursor > *end_ms) break;
    if (request.pause.count() > 0) std::this_thread::sleep_for(request.pause);
  }
  std::vector<BinanceKline> candles;
  candles.reserve(unique.size());
  for (auto& [time, candle] : unique) {
    (void)time;
    candles.push_back(std::move(candle));
  }
  if (request.limit) {
    const auto count = static_cast<std::int64_t>(candles.size());
    if (*request.limit >= 0) {
      if (*request.limit == 0) candles.clear();
      else if (count > *request.limit)
        candles.erase(candles.begin(), candles.end() - *request.limit);
    } else {
      const auto keep = std::max<std::int64_t>(0, count + *request.limit);
      candles.resize(static_cast<std::size_t>(keep));
    }
  }
  return candles;
}

bool is_data_catalog_path(std::string_view path) {
  if (!path.empty() && path.back() == '/') path.remove_suffix(1);
  if (path == "/api/data/catalog" || path == "/api/data/ingest/binance") return true;
  const auto parts = split_path(path);
  return (parts.size() == 5 && parts[0] == "api" && parts[1] == "data" && parts[2] == "dataset") ||
         (parts.size() == 8 && parts[0] == "api" && parts[1] == "data" && parts[2] == "dataset" &&
          parts[5] == "resource" && parts[7] == "preview");
}

EvaluationResponse data_catalog_route(const std::string& method,
                                      std::string_view path,
                                      std::string_view query,
                                      const std::string& body) {
  if (!path.empty() && path.back() == '/') path.remove_suffix(1);
  if (method == "GET" && path == "/api/data/catalog") return catalog_response();
  if (path == "/api/data/ingest/binance")
    return method == "POST" ? ingest_binance(body)
                             : error(405, "Method Not Allowed");
  const auto parts = split_path(path);
  if (method == "GET" && parts.size() == 5 && parts[0] == "api" && parts[1] == "data" && parts[2] == "dataset")
    return dataset_response(parts[3], parts[4]);
  if (method == "GET" && parts.size() == 8 && parts[0] == "api" && parts[1] == "data" &&
      parts[2] == "dataset" && parts[5] == "resource" && parts[7] == "preview")
    return preview_response(parts[3], parts[4], parts[6], query);
  return error(405, "Method Not Allowed");
}
}
