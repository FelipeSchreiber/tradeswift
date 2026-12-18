#include "openbb_history.hpp"
#include "../third_party/nlohmann/json.hpp"
#include <curl/curl.h>

#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <map>
#include <memory>
#include <regex>
#include <stdexcept>
#include <string>
#include <string_view>

namespace tradeswift {
namespace {
using Json = nlohmann::json;
constexpr std::size_t max_bytes = 2 * 1024 * 1024;
constexpr int max_days = 3660;
const std::regex symbol_pattern("[A-Za-z0-9][A-Za-z0-9._^-]{0,31}");
const std::regex provider_pattern("[a-z][a-z0-9_]{0,31}");
const std::regex day_pattern("[0-9]{4}-[0-9]{2}-[0-9]{2}");
const std::regex date_or_time(
    "[0-9]{4}-[0-9]{2}-[0-9]{2}(?:T(?:[01][0-9]|2[0-3]):[0-5][0-9]:[0-5][0-9](?:\\.[0-9]{1,9})?(?:Z|[+-](?:[01][0-9]|2[0-3]):[0-5][0-9])?)?");
const std::regex token_pattern("[A-Za-z0-9._~+/-]{1,4096}={0,2}");

EvaluationResponse error(int code, std::string_view detail) {
  return {code, Json{{"detail", detail}}.dump()};
}
std::string configured(const char* key) {
  const char* value = std::getenv(key);
  return value == nullptr ? std::string{} : std::string(value);
}
int hex(char c) {
  if (c >= '0' && c <= '9') return c - '0';
  if (c >= 'a' && c <= 'f') return c - 'a' + 10;
  if (c >= 'A' && c <= 'F') return c - 'A' + 10;
  return -1;
}
std::string decode(std::string_view text) {
  std::string result;
  for (std::size_t i = 0; i < text.size(); ++i) {
    char c = text[i];
    if (c == '%') {
      if (i + 2 >= text.size() || hex(text[i + 1]) < 0 || hex(text[i + 2]) < 0)
        throw std::invalid_argument("Malformed query");
      result.push_back(static_cast<char>(16 * hex(text[i + 1]) + hex(text[i + 2])));
      i += 2;
    } else result.push_back(c == '+' ? ' ' : c);
  }
  return result;
}
std::string get(std::string_view query, std::string_view key) {
  if (!query.empty() && query.front() == '?') query.remove_prefix(1);
  while (!query.empty()) {
    const auto amp = query.find('&');
    const auto entry = query.substr(0, amp);
    const auto equal = entry.find('=');
    if (equal != entry.npos && decode(entry.substr(0, equal)) == key)
      return decode(entry.substr(equal + 1));
    if (amp == query.npos) break;
    query.remove_prefix(amp + 1);
  }
  return {};
}
std::string upper(std::string value) {
  for (auto& c : value) if (c >= 'a' && c <= 'z') c = char(c - 'a' + 'A');
  return value;
}
int day(const std::string& date) {
  if (!std::regex_match(date, day_pattern)) throw std::invalid_argument("Invalid date");
  const int year = std::stoi(date.substr(0, 4));
  const int month = std::stoi(date.substr(5, 2));
  const int dom = std::stoi(date.substr(8, 2));
  const int lengths[] = {31,28,31,30,31,30,31,31,30,31,30,31};
  const bool leap = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0);
  if (year < 1 || month < 1 || month > 12 || dom < 1
      || dom > lengths[month - 1] + (month == 2 && leap))
    throw std::invalid_argument("Invalid date");
  const int previous = year - 1;
  int count = 365 * previous + previous / 4 - previous / 100 + previous / 400 + dom;
  for (int i = 1; i < month; ++i) count += lengths[i - 1] + (i == 2 && leap);
  return count;
}

struct CurlAllocation { void operator()(char* p) const { curl_free(p); } };
std::string url_part(CURLU* handle, CURLUPart kind) {
  char* p = nullptr;
  auto rc = curl_url_get(handle, kind, &p, 0);
  std::unique_ptr<char, CurlAllocation> data(p);
  return rc == CURLUE_OK ? data.get() : "";
}
bool part_present(CURLU* handle, CURLUPart kind) {
  char* p = nullptr;
  auto rc = curl_url_get(handle, kind, &p, 0);
  curl_free(p);
  return rc == CURLUE_OK;
}

std::string origin(const std::string& value, const std::string& token) {
  std::unique_ptr<CURLU, decltype(&curl_url_cleanup)> parsed(curl_url(), curl_url_cleanup);
  if (!parsed || !std::regex_match(value, std::regex("https?://[^/?#]+/?"))
      || value.find(static_cast<char>(92)) != value.npos
      || curl_url_set(parsed.get(), CURLUPART_URL, value.c_str(), 0) != CURLUE_OK
      || part_present(parsed.get(), CURLUPART_USER) || part_present(parsed.get(), CURLUPART_PASSWORD)
      || part_present(parsed.get(), CURLUPART_OPTIONS) || part_present(parsed.get(), CURLUPART_QUERY)
      || part_present(parsed.get(), CURLUPART_FRAGMENT))
    return {};
  auto scheme = url_part(parsed.get(), CURLUPART_SCHEME);
  auto host = url_part(parsed.get(), CURLUPART_HOST);
  auto port = url_part(parsed.get(), CURLUPART_PORT);
  if ((scheme != "http" && scheme != "https") || host.empty() || port == "0"
      || (!token.empty() && (scheme != "https" || !std::regex_match(token, token_pattern))))
    return {};
  return scheme + "://" + host + (port.empty() ? "" : ":" + port);
}
std::size_t append_body(char* bytes, std::size_t size, std::size_t items, void* target) noexcept {
  if (size != 0 && items > max_bytes / size) return 0;
  const auto count = size * items;
  auto& out = *static_cast<std::string*>(target);
  if (count > max_bytes - out.size()) return 0;
  try { out.append(bytes, count); } catch (...) { return 0; }
  return count;
}
struct CurlHeaders { void operator()(curl_slist* p) const { curl_slist_free_all(p); } };

std::string fetch(const std::string& base, const std::string& token, bool brazil,
                  const std::string& symbol, const std::string& start,
                  const std::string& end, const std::string& provider) {
  static const auto initialized = curl_global_init(CURL_GLOBAL_DEFAULT);
  if (initialized != CURLE_OK) throw std::runtime_error("OpenBB transport unavailable");
  std::unique_ptr<CURL, decltype(&curl_easy_cleanup)> request(curl_easy_init(), curl_easy_cleanup);
  if (!request) throw std::runtime_error("OpenBB transport unavailable");
  std::unique_ptr<char, CurlAllocation> escaped(curl_easy_escape(request.get(), symbol.c_str(),
                                                              static_cast<int>(symbol.size())));
  if (!escaped) throw std::runtime_error("OpenBB transport unavailable");
  std::string url = base + (brazil ? "/broadcast/equity/price/historical"
                                   : "/api/v1/equity/price/historical")
      + "?symbol=" + escaped.get() + "&start_date=" + start + "&end_date=" + end;
  if (!brazil) url += "&provider=" + provider + "&interval=1d";
  std::unique_ptr<curl_slist, CurlHeaders> headers(curl_slist_append(nullptr, "Accept: application/json"));
  if (!headers) throw std::runtime_error("OpenBB transport unavailable");
  if (!token.empty()) {
    auto* updated = curl_slist_append(headers.get(), ("Authorization: Bearer " + token).c_str());
    if (!updated) throw std::runtime_error("OpenBB transport unavailable");
    headers.release();
    headers.reset(updated);
  }
  std::string body;
  auto set = [&](CURLoption name, auto value) {
    if (curl_easy_setopt(request.get(), name, value) != CURLE_OK)
      throw std::runtime_error("OpenBB transport unavailable");
  };
  set(CURLOPT_URL, url.c_str());
  set(CURLOPT_HTTPHEADER, headers.get());
  set(CURLOPT_PROXY, "");
  set(CURLOPT_PROTOCOLS_STR, "http,https");
  set(CURLOPT_FOLLOWLOCATION, 0L);
  set(CURLOPT_NOSIGNAL, 1L);
  set(CURLOPT_CONNECTTIMEOUT_MS, 3000L);
  set(CURLOPT_TIMEOUT_MS, 10000L);
  set(CURLOPT_WRITEFUNCTION, &append_body);
  set(CURLOPT_WRITEDATA, &body);
  long status = 0;
  if (curl_easy_perform(request.get()) != CURLE_OK
      || curl_easy_getinfo(request.get(), CURLINFO_RESPONSE_CODE, &status) != CURLE_OK
      || status != 200)
    throw std::runtime_error("OpenBB response failed");
  return body;
}
double number(const Json& value) {
  if (!value.is_number() || !std::isfinite(value.get<double>()))
    throw std::runtime_error("Invalid numeric value");
  return value.get<double>();
}
Json parse(const std::string& body, bool brazil, const std::string& provider,
           const std::string& symbol, int start, int end) {
  const auto document = Json::parse(body, [](int depth, Json::parse_event_t, Json&) {
    if (depth > 32) throw std::runtime_error("OpenBB JSON nesting too deep");
    return true;
  });
  if (!document.is_object() || !document.contains("results") || !document["results"].is_array()
      || document["results"].size() > max_days + 1) throw std::runtime_error("Invalid envelope");
  if (document.contains("provider") && !document["provider"].is_null()
      && document["provider"] != provider) throw std::runtime_error("Unexpected provider");
  std::map<std::string, Json> rows;
  for (const auto& item : document["results"]) {
    const auto datetime = item.at("date").get<std::string>();
    if (!std::regex_match(datetime, date_or_time) ||
        (item.contains("symbol") && !item["symbol"].is_null()
          && upper(item["symbol"].get<std::string>()) != symbol))
      throw std::runtime_error("Invalid bar identity");
    const auto date = datetime.substr(0, 10);
    const auto date_value = day(date);
    if (date_value < start || date_value > end || rows.count(date))
      throw std::runtime_error("Unexpected or duplicate date");
    const auto o = number(item.at("open")), h = number(item.at("high"));
    const auto l = number(item.at("low")), c = number(item.at("close"));
    auto v = item.value("volume", Json(nullptr));
    if (o <= 0 || h <= 0 || l <= 0 || c <= 0 || h < std::max(o,c) || l > std::min(o,c)
        || (!v.is_null() && number(v) < 0)) throw std::runtime_error("Invalid bar values");
    rows.emplace(date, Json{{"date",date},{"symbol",symbol},{"open",o},{"high",h},
                            {"low",l},{"close",c},{"volume",v}});
  }
  Json results = Json::array();
  for (auto& entry : rows) results.push_back(std::move(entry.second));
  return {{"source",brazil ? "openbb-brazil" : "openbb"},{"provider",provider},
          {"symbol",symbol},{"results",std::move(results)}};
}
}  // namespace

EvaluationResponse openbb_history(std::string_view query) {
  std::string symbol, provider, start, end;
  int from, to;
  try {
    symbol = get(query, "symbol");
    provider = get(query, "provider");
    if (!std::regex_match(symbol, symbol_pattern) || !std::regex_match(provider, provider_pattern))
      return error(400, "Supply one valid symbol and an explicit provider");
    symbol = upper(symbol);
    start = get(query, "start_date");
    end = get(query, "end_date");
    from = day(start);
    to = day(end);
    if (from > to || to - from > max_days)
      return error(400, "Date range must be ordered and span at most 3660 days");
  } catch (const std::invalid_argument&) {
    return error(400, "Supply valid start_date and end_date in YYYY-MM-DD format");
  }
  const bool brazil = provider == "broadcast";
  const auto token = configured(brazil ? "TRADESWIFT_OPENBB_BRAZIL_TOKEN" : "TRADESWIFT_OPENBB_TOKEN");
  const auto base = origin(configured(brazil ? "TRADESWIFT_OPENBB_BRAZIL_URL" : "TRADESWIFT_OPENBB_URL"),
                           token);
  if (base.empty()) return error(503, "The selected OpenBB service is not configured");
  try {
    return {200, parse(fetch(base, token, brazil, symbol, start, end, provider), brazil, provider,
                       symbol, from, to).dump()};
  } catch (const std::exception&) {
    return error(502, "OpenBB request failed or returned an invalid response");
  }
}
}  // namespace tradeswift
