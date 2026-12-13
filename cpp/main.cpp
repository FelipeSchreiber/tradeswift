#include <algorithm>
#include <cerrno>
#include <charconv>
#include <chrono>
#include <condition_variable>
#include <csignal>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <iostream>
#include <mutex>
#include <poll.h>
#include <string>
#include <string_view>
#include <system_error>
#include <thread>
#include <utility>
#include <vector>

#include <netinet/in.h>
#include <sys/socket.h>
#include <unistd.h>

#include "evaluation.hpp"
#include "cvm_funds.hpp"
#include "valuation_credit.hpp"
#include "sector_aum.hpp"
#include "ibov_composition.hpp"
#include "ibov_analytics.hpp"
#include "other_data.hpp"
#include "binance_options.hpp"
#include "binance_surface.hpp"
#include "binance_fit.hpp"
#include "binance_localvol.hpp"
#include "hedge_funds.hpp"
#include "surface_api.hpp"
#include "options_api.hpp"
#include "portfolio_api.hpp"
#include "strategy_simulation.hpp"
#include "data_catalog.hpp"

namespace {

using Clock = std::chrono::steady_clock;
using Header = std::pair<std::string, std::string>;

constexpr std::string_view kHealth = R"({"status":"ok"})";
constexpr std::string_view kStubHealth = R"({"status":"stub"})";
constexpr std::string_view kDefaults =
    R"({"market":{"spot":5.4,"rd":0.105,"rf":0.05,"seed":42,"noise_bps":15.0},"tenors":["1W","2W","1M","2M","3M","6M","9M","1Y"]})";
constexpr std::string_view kStrategySchema =
    R"json({"$defs":{"ReturnPoint":{"additionalProperties":false,"description":"Um ponto da série: data e retorno simples do dia.","properties":{"date":{"description":"Data do retorno (ISO YYYY-MM-DD).","format":"date","title":"Date","type":"string"},"return":{"description":"Retorno simples do dia (0.01 = +1%).","title":"Return","type":"number"}},"required":["date","return"],"title":"ReturnPoint","type":"object"}},"additionalProperties":false,"description":"Objeto-estratégia padronizado — única porta de entrada da avaliação.","properties":{"id":{"description":"Identificador único (ex.: 'gbm', 'cvm:<cnpj>').","title":"Id","type":"string"},"name":{"description":"Nome exibido nos relatórios.","title":"Name","type":"string"},"model":{"description":"Origem ou modelo gerador dos retornos.","title":"Model","type":"string"},"description":{"default":"","description":"Descrição livre da estratégia.","title":"Description","type":"string"},"params":{"additionalProperties":{"type":"number"},"description":"Parâmetros numéricos do modelo (pode ser vazio).","title":"Params","type":"object"},"returns":{"description":"Série de retornos diários em ordem cronológica.","items":{"$ref":"#/$defs/ReturnPoint"},"minItems":2,"title":"Returns","type":"array"}},"required":["id","name","model","returns"],"title":"StrategyObject","type":"object"})json";
constexpr std::string_view kNotFound = R"({"detail":"Not Found"})";
constexpr std::string_view kMethodNotAllowed =
    R"({"detail":"Method Not Allowed"})";
constexpr std::string_view kBadRequest =
    "Invalid HTTP request received.";
constexpr std::string_view kRequestTimeout =
    R"({"detail":"Request Timeout"})";
constexpr std::string_view kServiceUnavailable =
    R"({"detail":"Service Unavailable"})";
constexpr std::size_t kMaxHeaderBytes = 16 * 1024;
constexpr std::size_t kMaxBodyBytes = 4 * 1024 * 1024;
constexpr std::chrono::seconds kRequestReadTimeout{2};
constexpr std::chrono::seconds kResponseWriteTimeout{2};
constexpr std::size_t kWorkerCount = 4;
constexpr std::size_t kPendingRequestLimit = 32;
constexpr std::string_view kAllowedMethods =
    "DELETE, GET, HEAD, OPTIONS, PATCH, POST, PUT, QUERY";

constexpr std::string_view kAllowedOrigins[] = {
    "http://localhost:5173",
    "http://127.0.0.1:5173",
};

volatile std::sig_atomic_t g_running = 1;

void stop_server(int) { g_running = 0; }

class SocketGuard {
 public:
  explicit SocketGuard(int socket) : socket_(socket) {}
  ~SocketGuard() { close(socket_); }

  SocketGuard(const SocketGuard&) = delete;
  SocketGuard& operator=(const SocketGuard&) = delete;

 private:
  int socket_;
};

struct Response {
  int status;
  std::string reason;
  std::string body;
  std::string content_type{"application/json"};
  std::vector<Header> headers;
};

struct Request {
  std::string method;
  std::string target;
  std::string version;
  std::vector<Header> headers;
  std::string body;

  bool has_header(std::string_view name) const {
    return std::any_of(headers.begin(), headers.end(),
                       [name](const Header& header) {
                         return header.first == name;
                       });
  }

  std::string_view header(std::string_view name) const {
    for (const auto& [key, value] : headers) {
      if (key == name) {
        return value;
      }
    }
    return {};
  }
};

enum class ReadResult { complete, disconnected, bad_request, too_large, timeout };

struct RequestJob {
  int socket;
  Clock::time_point deadline;
};

std::string_view trim(std::string_view value) {
  while (!value.empty() && (value.front() == ' ' || value.front() == '\t')) {
    value.remove_prefix(1);
  }
  while (!value.empty() && (value.back() == ' ' || value.back() == '\t')) {
    value.remove_suffix(1);
  }
  return value;
}

std::string lowercase(std::string_view value) {
  std::string result;
  result.reserve(value.size());
  for (const unsigned char ch : value) {
    result.push_back(static_cast<char>(
        ch >= 'A' && ch <= 'Z' ? ch - 'A' + 'a' : ch));
  }
  return result;
}

bool valid_header_name(std::string_view name) {
  if (name.empty()) {
    return false;
  }
  constexpr std::string_view punctuation = "!#$%&'*+-.^_`|~";
  for (const unsigned char ch : name) {
    const bool alpha_numeric = (ch >= 'a' && ch <= 'z') ||
                               (ch >= 'A' && ch <= 'Z') ||
                               (ch >= '0' && ch <= '9');
    if (!alpha_numeric && punctuation.find(static_cast<char>(ch)) ==
                              std::string_view::npos) {
      return false;
    }
  }
  return true;
}

bool valid_header_value(std::string_view value) {
  for (const unsigned char ch : value) {
    if ((ch < 0x20 && ch != '\t') || ch == 0x7f) {
      return false;
    }
  }
  return true;
}

bool parse_request(const std::string& raw, Request& request) {
  const auto line_end = raw.find("\r\n");
  if (line_end == std::string::npos) {
    return false;
  }
  const std::string_view request_line(raw.data(), line_end);
  const auto first_space = request_line.find(' ');
  const auto second_space =
      first_space == std::string_view::npos
          ? std::string_view::npos
          : request_line.find(' ', first_space + 1);
  if (first_space == std::string_view::npos ||
      second_space == std::string_view::npos || first_space == 0 ||
      second_space == first_space + 1 ||
      request_line.find(' ', second_space + 1) != std::string_view::npos) {
    return false;
  }
  request.method = request_line.substr(0, first_space);
  request.target = request_line.substr(
      first_space + 1, second_space - first_space - 1);
  request.version = request_line.substr(second_space + 1);
  if (request.version != "HTTP/1.0" && request.version != "HTTP/1.1") {
    return false;
  }

  const auto header_end = raw.find("\r\n\r\n");
  if (header_end == std::string::npos) {
    return false;
  }
  std::size_t line_start = line_end + 2;
  while (line_start < header_end) {
    const auto header_line_end = raw.find("\r\n", line_start);
    if (header_line_end == std::string::npos || header_line_end > header_end) {
      return false;
    }
    const std::string_view line(raw.data() + line_start,
                                header_line_end - line_start);
    const auto colon = line.find(':');
    if (colon == std::string_view::npos) {
      return false;
    }
    const auto name = line.substr(0, colon);
    const auto value = trim(line.substr(colon + 1));
    if (!valid_header_name(name) || !valid_header_value(value)) {
      return false;
    }
    request.headers.emplace_back(lowercase(name), value);
    line_start = header_line_end + 2;
  }
  if (request.version == "HTTP/1.1" && request.header("host").empty()) {
    return false;
  }
  return true;
}

int milliseconds_until(Clock::time_point deadline) {
  const auto remaining =
      std::chrono::duration_cast<std::chrono::milliseconds>(deadline -
                                                            Clock::now())
          .count();
  if (remaining <= 0) {
    return 0;
  }
  return static_cast<int>(std::min<long long>(remaining + 1, 2000));
}

ReadResult read_request(int socket, std::string& raw,
                        Clock::time_point deadline) {
  char buffer[1024];
  bool oversized = false;
  std::string overflow_tail;
  while (true) {
    if (!oversized) {
      const auto header_end = raw.find("\r\n\r\n");
      if (header_end != std::string::npos) {
        return header_end + 4 <= kMaxHeaderBytes ? ReadResult::complete
                                                 : ReadResult::too_large;
      }
      if (raw.size() > kMaxHeaderBytes) {
        oversized = true;
        overflow_tail = raw.substr(raw.size() > 3 ? raw.size() - 3 : 0);
      }
    } else if (overflow_tail.find("\r\n\r\n") != std::string::npos) {
      return ReadResult::too_large;
    }

    pollfd descriptor{socket, POLLIN, 0};
    const int wait_ms = milliseconds_until(deadline);
    if (wait_ms == 0) {
      return ReadResult::timeout;
    }
    const int ready = poll(&descriptor, 1, wait_ms);
    if (ready == 0) {
      return ReadResult::timeout;
    }
    if (ready < 0) {
      if (errno == EINTR) {
        continue;
      }
      return ReadResult::bad_request;
    }

    const auto room = kMaxHeaderBytes + 1 - raw.size();
    const auto bytes_to_read =
        oversized ? sizeof(buffer) : std::min(sizeof(buffer), room);
    const auto count = recv(socket, buffer, bytes_to_read, 0);
    if (count < 0) {
      if (errno == EINTR || errno == EAGAIN || errno == EWOULDBLOCK) {
        continue;
      }
      return ReadResult::bad_request;
    }
    if (count == 0) {
      return raw.empty() ? ReadResult::disconnected : ReadResult::bad_request;
    }
    const auto received = static_cast<std::size_t>(count);
    if (oversized) {
      overflow_tail.append(buffer, received);
      if (overflow_tail.find("\r\n\r\n") != std::string::npos) {
        return ReadResult::too_large;
      }
      if (overflow_tail.size() > 3) {
        overflow_tail.erase(0, overflow_tail.size() - 3);
      }
    } else {
      raw.append(buffer, received);
    }
  }
}

ReadResult read_body(int socket, Request& request, const std::string& raw,
                     Clock::time_point deadline) {
  std::size_t length = 0;
  unsigned lengths = 0;
  for (const auto& [name, value] : request.headers) {
    if (name == "transfer-encoding") return ReadResult::bad_request;
    if (name != "content-length") continue;
    if (++lengths != 1 || value.empty()) return ReadResult::bad_request;
    const auto parsed = std::from_chars(value.data(), value.data() + value.size(), length);
    if (parsed.ec != std::errc{} || parsed.ptr != value.data() + value.size())
      return ReadResult::bad_request;
  }
  if (length > kMaxBodyBytes) return ReadResult::too_large;
  auto start = raw.find("\r\n\r\n") + 4;
  request.body = raw.substr(start, length);
  while (request.body.size() < length) {
    const int wait_ms = milliseconds_until(deadline);
    if (!wait_ms) return ReadResult::timeout;
    pollfd descriptor{socket, POLLIN, 0};
    int ready = poll(&descriptor, 1, wait_ms);
    if (!ready) return ReadResult::timeout;
    if (ready < 0) {
      if (errno == EINTR) continue;
      return ReadResult::bad_request;
    }
    char buffer[8192];
    auto count = recv(socket, buffer, std::min(sizeof(buffer), length - request.body.size()), 0);
    if (count < 0 && (errno == EINTR || errno == EAGAIN || errno == EWOULDBLOCK)) continue;
    if (count <= 0) return ReadResult::bad_request;
    request.body.append(buffer, static_cast<std::size_t>(count));
  }
  return ReadResult::complete;
}

bool wait_writable(int socket, Clock::time_point deadline) {
  while (true) {
    const int wait_ms = milliseconds_until(deadline);
    if (wait_ms == 0) {
      return false;
    }
    pollfd descriptor{socket, POLLOUT, 0};
    const int ready = poll(&descriptor, 1, wait_ms);
    if (ready > 0) {
      return (descriptor.revents & POLLOUT) != 0;
    }
    if (ready == 0) {
      return false;
    }
    if (errno != EINTR) {
      return false;
    }
  }
}

bool send_all(int socket, std::string_view data,
              Clock::time_point deadline) {
  std::size_t sent = 0;
  while (sent < data.size()) {
    if (!wait_writable(socket, deadline)) {
      return false;
    }
    const auto count =
        send(socket, data.data() + sent, data.size() - sent, MSG_NOSIGNAL);
    if (count < 0) {
      if (errno == EINTR || errno == EAGAIN || errno == EWOULDBLOCK) {
        continue;
      }
      return false;
    }
    if (count == 0) {
      return false;
    }
    sent += static_cast<std::size_t>(count);
  }
  return true;
}

bool send_response(int socket, const Response& response) {
  std::string head = "HTTP/1.1 " + std::to_string(response.status) + " " +
                     response.reason + "\r\n";
  if (!response.content_type.empty()) {
    head += "Content-Type: " + response.content_type + "\r\n";
  }
  head += "Content-Length: " + std::to_string(response.body.size()) +
          "\r\nConnection: close\r\n";
  for (const auto& [name, value] : response.headers) {
    head += name + ": " + value + "\r\n";
  }
  head += "\r\n";

  const auto deadline = Clock::now() + kResponseWriteTimeout;
  return send_all(socket, head, deadline) &&
         send_all(socket, response.body, deadline);
}

Response json_response(int status, std::string reason, std::string_view body) {
  return {status, std::move(reason), std::string(body), "application/json", {}};
}

bool is_allowed_origin(std::string_view origin) {
  return std::find(std::begin(kAllowedOrigins), std::end(kAllowedOrigins),
                   origin) != std::end(kAllowedOrigins);
}

Response cors_preflight(const Request& request) {
  const auto origin = request.header("origin");
  const auto requested_method =
      request.header("access-control-request-method");
  const auto requested_headers =
      request.header("access-control-request-headers");
  std::vector<Header> headers = {
      {"Vary", "Origin"},
      {"Access-Control-Allow-Methods", std::string(kAllowedMethods)},
      {"Access-Control-Max-Age", "600"},
  };
  std::vector<std::string> failures;
  if (is_allowed_origin(origin)) {
    headers.emplace_back("Access-Control-Allow-Origin", origin);
  } else {
    failures.emplace_back("origin");
  }
  constexpr std::string_view allowed_methods[] = {
      "DELETE", "GET", "HEAD", "OPTIONS", "PATCH", "POST", "PUT", "QUERY"};
  if (std::find(std::begin(allowed_methods), std::end(allowed_methods),
                requested_method) == std::end(allowed_methods)) {
    failures.emplace_back("method");
  }
  if (request.has_header("access-control-request-headers")) {
    headers.emplace_back("Access-Control-Allow-Headers", requested_headers);
  }

  Response response;
  response.status = failures.empty() ? 200 : 400;
  response.reason = failures.empty() ? "OK" : "Bad Request";
  response.body = failures.empty() ? "OK" : "Disallowed CORS ";
  response.content_type = "text/plain; charset=utf-8";
  response.headers = std::move(headers);
  if (!failures.empty()) {
    for (std::size_t index = 0; index < failures.size(); ++index) {
      if (index != 0) {
        response.body += ", ";
      }
      response.body += failures[index];
    }
  }
  return response;
}

void add_simple_cors_headers(Response& response, const Request& request) {
  const auto origin = request.header("origin");
  if (!origin.empty() && is_allowed_origin(origin)) {
    response.headers.emplace_back("Access-Control-Allow-Origin", origin);
    response.headers.emplace_back("Vary", "Origin");
  }
}

bool is_json_request(const Request& request) {
  const auto content_type = lowercase(trim(request.header("content-type").substr(
      0, request.header("content-type").find(';'))));
  return content_type.empty() || content_type == "application/json" ||
      (content_type.rfind("application/", 0) == 0 &&
       content_type.size() >= 5 && content_type.compare(content_type.size() - 5, 5, "+json") == 0);
}

Response route_request(const Request& request, unsigned short port) {
  if (request.method == "OPTIONS" && request.has_header("origin") &&
      request.has_header("access-control-request-method")) {
    return cors_preflight(request);
  }

  const auto query_start = request.target.find('?');
  const std::string_view path(request.target.data(),
                              query_start == std::string::npos
                                  ? request.target.size()
                                  : query_start);
  const std::string_view query =
      query_start == std::string::npos
          ? std::string_view{}
          : std::string_view(request.target).substr(query_start);

  Response response;
  if (path == "/api/health/" || path == "/api/defaults/" ||
      path == "/api/portfolio/health/" || path == "/api/research/health/" ||
      path == "/api/intelligence/health/" || path == "/api/execution/health/" ||
      path == "/api/evaluation/evaluate/" || path == "/api/surface/" ||
      path == "/api/interpolation/" || path == "/api/localvol/surface/" ||
      path == "/api/localvol/decompose/" ||
      path == "/api/greeks/" ||
      path == "/api/simulate/" ||
      path == "/api/price/" ||
      path == "/api/binance/options/chain/" || path == "/api/binance/status/" ||
      path == "/api/binance/options/surface/" ||
      path == "/api/binance/options/fit/" ||
      path == "/api/binance/localvol/surface/" ||
      path == "/api/binance/localvol/decompose/" ||
      path == "/api/binance/simulate/" ||
      path == "/api/localvol/price/" ||
      path == "/api/observed-vol/" || path == "/api/evaluation/schema/" ||
      path == "/api/evaluation/strategies/" ||
      path == "/api/evaluation/cvm-funds/" ||
      path == "/api/evaluation/cvm-fund/" ||
      path == "/api/hedge-funds/aum-time-series/" ||
      path == "/api/hedge-funds/fund-table/" || path == "/api/hedge-funds/top-quant-funds/" ||
      path == "/api/hedge-funds/selected-quant-funds/" || path == "/api/hedge-funds/all-quant-funds/" ||
      path == "/api/hedge-funds/industry-funds/" ||
      path == "/api/valuation-credito/companies/" || path == "/api/valuation-credito/balance-sheet/" ||
      path == "/api/setores/industria-fundos/aum-por-categoria/" ||
      path == "/api/ibov/composition/" || path == "/api/ibov/analytics/" ||
      path == "/api/other-data/cvm-balancos/status/" || path == "/api/other-data/cvm-balancos/plan/" || path == "/api/other-data/cvm-balancos/pull/" ||
      path == "/api/portfolio-opt/catalog/" || path == "/api/portfolio-opt/assets/" ||
      path == "/api/experimental/portfolio-opt/optimize/" ||
      (path.size() > 1 && path.back() == '/' && tradeswift::is_data_catalog_path(path))) {
    const auto host = request.header("host");
    const std::string fallback_host =
        "127.0.0.1:" + std::to_string(port);
    const std::string_view redirect_path = path.substr(0, path.size() - 1);
    response = {307,
                "Temporary Redirect",
                "",
                "",
                {{"Location", "http://" +
                                  std::string(host.empty() ? fallback_host
                                                           : host) +
                                  std::string(redirect_path) +
                                  std::string(query)}}};
  } else if (request.method == "GET" && path == "/api/health") {
    response = json_response(200, "OK", kHealth);
  } else if (request.method == "GET" &&
             (path == "/api/portfolio/health" || path == "/api/research/health" ||
              path == "/api/intelligence/health" || path == "/api/execution/health")) {
    response = json_response(200, "OK", kStubHealth);
  } else if (request.method == "GET" && path == "/api/defaults") {
    response = json_response(200, "OK", kDefaults);
  } else if (tradeswift::is_data_catalog_path(path)) {
    const auto result = tradeswift::data_catalog_route(request.method, path, query, request.body);
    response = {result.status,
        result.status == 200 ? "OK" : result.status == 400 ? "Bad Request" :
        result.status == 404 ? "Not Found" : result.status == 422 ? "Unprocessable Entity" :
        result.status == 501 ? "Not Implemented" : result.status == 502 ? "Bad Gateway" : result.status == 405 ? "Method Not Allowed" :
        "Internal Server Error", result.body, "application/json", {}};
  } else if (request.method == "GET" && path == "/api/ibov/composition") {
    const auto result = tradeswift::ibov_composition_response();
    response = {result.status, result.status == 200 ? "OK" : result.status == 503 ? "Service Unavailable" : "Internal Server Error", result.body, "application/json", {}};
  } else if (request.method == "GET" && path == "/api/ibov/analytics") {
    const auto result = tradeswift::ibov_analytics_response();
    response = {result.status, result.status == 200 ? "OK" : result.status == 503 ? "Service Unavailable" : "Internal Server Error", result.body, "application/json", {}};
  } else if (request.method == "GET" && path == "/api/other-data/cvm-balancos/status") {
    const auto result=tradeswift::other_data_status_response();response={200,"OK",result.body,"application/json",{}};
  } else if (request.method == "GET" && path == "/api/other-data/cvm-balancos/plan") {
    const auto result=tradeswift::other_data_plan_response(query);response={result.status,result.status==200?"OK":result.status==422?"Unprocessable Entity":"Bad Gateway",result.body,"application/json",{}};
  } else if (request.method == "POST" && path == "/api/other-data/cvm-balancos/pull") {
    const auto result=tradeswift::other_data_pull_response(request.body);response={result.status,result.status==200?"OK":result.status==409?"Conflict":"Unprocessable Entity",result.body,"application/json",{}};
  } else if (request.method == "GET" && path == "/api/setores/industria-fundos/aum-por-categoria") {
    const auto result = tradeswift::sector_aum_response();
    response = {result.status, result.status == 200 ? "OK" : "Internal Server Error", result.body, "application/json", {}};
  } else if (request.method == "GET" && (path == "/api/valuation-credito/companies" || path == "/api/valuation-credito/balance-sheet")) {
    const auto result = path == "/api/valuation-credito/companies"
        ? tradeswift::valuation_credit_companies(query)
        : tradeswift::valuation_credit_balance_sheet(query);
    response = {result.status, result.status == 200 ? "OK" : result.status == 404 ? "Not Found" : result.status == 422 ? "Unprocessable Entity" : result.status == 503 ? "Service Unavailable" : "Internal Server Error", result.body, "application/json", {}};
  } else if (request.method == "GET" && path == "/api/evaluation/schema") {
    response = json_response(200, "OK", kStrategySchema);
  } else if (request.method == "GET" &&
             (path == "/api/portfolio-opt/catalog" || path == "/api/portfolio-opt/assets")) {
    const auto result = path == "/api/portfolio-opt/catalog"
        ? tradeswift::portfolio_catalog_response() : tradeswift::portfolio_assets_response(query);
    response = {result.status, result.status == 200 ? "OK" :
        result.status == 422 ? "Unprocessable Entity" : "Internal Server Error",
        result.body, result.status == 500 ? "text/plain; charset=utf-8" : "application/json", {}};
  } else if (request.method == "GET" && path == "/api/hedge-funds/fund-table") {
    const auto result=tradeswift::hedge_fund_table_response();
    response={result.status,result.status==200?"OK":"Internal Server Error",result.body,"application/json",{}};
  } else if (request.method == "GET" &&
      (path == "/api/hedge-funds/top-quant-funds" || path == "/api/hedge-funds/selected-quant-funds" ||
       path == "/api/hedge-funds/all-quant-funds" || path == "/api/hedge-funds/industry-funds")) {
    const std::string name(path.substr(path.find_last_of('/')+1));
    const auto result=tradeswift::hedge_fund_performance_response(name);
    response={result.status,result.status==200?"OK":"Internal Server Error",result.body,"application/json",{}};
  } else if (request.method == "GET" && path == "/api/hedge-funds/aum-time-series") {
    const auto result = tradeswift::hedge_fund_aum_response();
    response = {result.status, result.status == 200 ? "OK" : "Internal Server Error",
        result.body, result.status == 200 ? "application/json" : "text/plain; charset=utf-8", {}};
  } else if (request.method == "POST" && path == "/api/experimental/portfolio-opt/optimize") {
    const auto result = tradeswift::portfolio_optimize_response(request.body);
    response = {result.status, result.status == 200 ? "OK" : result.status == 422 ? "Unprocessable Entity" : "Internal Server Error", result.body, "application/json", {}};
  } else if (request.method == "GET" && path == "/api/evaluation/strategies") {
    const auto result = tradeswift::strategies_response(query);
    response = {result.status, result.status == 200 ? "OK" :
        result.status == 422 ? "Unprocessable Entity" : "Internal Server Error",
        result.body, result.status == 500 ? "text/plain; charset=utf-8" : "application/json", {}};
  } else if (request.method == "GET" &&
             (path == "/api/evaluation/cvm-funds" ||
              path == "/api/evaluation/cvm-fund")) {
    const auto result = path == "/api/evaluation/cvm-funds"
        ? tradeswift::cvm_funds_response(query)
        : tradeswift::cvm_fund_response(query);
    response = {result.status, result.status == 200 ? "OK" :
        result.status == 404 ? "Not Found" :
        result.status == 422 ? "Unprocessable Entity" : "Internal Server Error",
        result.body, "application/json", {}};
  } else if (request.method == "POST" && path == "/api/portfolio-opt/optimize") {
    const auto result = tradeswift::portfolio_run_response(request.body);
    response = {result.status, result.status == 200 ? "OK" : result.status == 422 ? "Unprocessable Entity" : "Internal Server Error", result.body, "application/json", {}};
  } else if (request.method == "POST" && path == "/api/interpolation") {
    const auto result=tradeswift::interpolation_response(request.body);
    response={result.status,result.status==200?"OK":"Unprocessable Entity",result.body,"application/json",{}};
  } else if (request.method == "POST" && path == "/api/localvol/surface") {
    const auto result=tradeswift::local_vol_surface_response(request.body);
    response={result.status,result.status==200?"OK":"Unprocessable Entity",result.body,"application/json",{}};
  } else if (request.method == "POST" && path == "/api/localvol/decompose") {
    const auto result=tradeswift::local_vol_decompose_response(request.body);
    response={result.status,result.status==200?"OK":"Unprocessable Entity",result.body,"application/json",{}};
  } else if (request.method == "POST" && path == "/api/greeks") {
    const auto result=tradeswift::greeks_response(request.body);
    response={result.status,result.status==200?"OK":"Unprocessable Entity",result.body,"application/json",{}};
  } else if (request.method == "POST" && path == "/api/simulate") {
    const auto result=tradeswift::simulation_response(request.body);
    response={result.status,result.status==200?"OK":"Unprocessable Entity",result.body,"application/json",{}};
  } else if (request.method == "POST" && path == "/api/price") {
    const auto result=tradeswift::price_response(request.body);
    response={result.status,result.status==200?"OK":"Unprocessable Entity",result.body,"application/json",{}};
  } else if (request.method == "GET" && path == "/api/binance/status") {
    const auto result=tradeswift::binance_status_response();response={result.status,"OK",result.body,"application/json",{}};
  } else if (request.method == "GET" && path == "/api/binance/options/chain") {
    const auto result=tradeswift::binance_options_chain_response(query);response={result.status,result.status==200?"OK":"Bad Gateway",result.body,"application/json",{}};
  } else if (request.method == "GET" && path == "/api/binance/options/surface") {
    const auto result=tradeswift::binance_surface_response(query);response={result.status,result.status==200?"OK":"Bad Gateway",result.body,"application/json",{}};
  } else if (request.method == "GET" && path == "/api/binance/options/fit") {
    const auto result=tradeswift::binance_fit_response(query);response={result.status,result.status==200?"OK":"Bad Gateway",result.body,"application/json",{}};
  } else if (request.method == "POST" && path == "/api/binance/localvol/surface") {
    const auto result=tradeswift::binance_localvol_surface_response(request.body);response={result.status,result.status==200?"OK":"Bad Gateway",result.body,"application/json",{}};
  } else if (request.method == "POST" && path == "/api/binance/localvol/decompose") {
    const auto result=tradeswift::binance_localvol_decompose_response(request.body);response={result.status,result.status==200?"OK":"Bad Gateway",result.body,"application/json",{}};
  } else if (request.method == "POST" && path == "/api/binance/simulate") {
    const auto result=tradeswift::binance_simulation_response(request.body);response={result.status,result.status==200?"OK":"Bad Gateway",result.body,"application/json",{}};
  } else if (request.method == "POST" && path == "/api/localvol/price") {
    const auto result=tradeswift::local_vol_price_response(request.body);
    response={result.status,result.status==200?"OK":"Unprocessable Entity",result.body,"application/json",{}};
  } else if (request.method == "POST" &&
             (path == "/api/evaluation/evaluate" || path == "/api/surface" ||
              path == "/api/observed-vol")) {
    const auto result = path == "/api/surface"
        ? tradeswift::surface_response(request.body, is_json_request(request))
        : path == "/api/observed-vol"
        ? tradeswift::observed_vol_response(request.body, is_json_request(request))
        : tradeswift::evaluate(request.body, is_json_request(request));
    response = {result.status, result.status == 200 ? "OK" :
        result.status == 422 ? "Unprocessable Entity" : "Internal Server Error",
        result.body, result.status == 500 ? "text/plain; charset=utf-8" : "application/json", {}};
  } else if (path == "/api/evaluation/evaluate" || path == "/api/surface" ||
             path == "/api/observed-vol" || path == "/api/interpolation" ||
             path == "/api/localvol/surface" || path == "/api/localvol/decompose" || path == "/api/localvol/price" || path == "/api/greeks" || path == "/api/simulate" || path == "/api/price" ||
             path == "/api/experimental/portfolio-opt/optimize" || path == "/api/binance/localvol/surface" ||
             path == "/api/binance/localvol/decompose" || path == "/api/binance/simulate") {
    response = json_response(405, "Method Not Allowed", kMethodNotAllowed);
    response.headers.emplace_back("Allow", "POST");
  } else if (path == "/api/health" || path == "/api/defaults" ||
             path == "/api/portfolio/health" || path == "/api/research/health" ||
             path == "/api/intelligence/health" || path == "/api/execution/health" ||
             path == "/api/evaluation/schema" || path == "/api/evaluation/strategies" ||
             path == "/api/evaluation/cvm-funds" || path == "/api/evaluation/cvm-fund" ||
             path == "/api/hedge-funds/aum-time-series" ||
             path == "/api/hedge-funds/fund-table" || path == "/api/hedge-funds/top-quant-funds" ||
             path == "/api/hedge-funds/selected-quant-funds" || path == "/api/hedge-funds/all-quant-funds" ||
             path == "/api/hedge-funds/industry-funds" ||
             path == "/api/valuation-credito/companies" || path == "/api/valuation-credito/balance-sheet" ||
             path == "/api/setores/industria-fundos/aum-por-categoria" || path == "/api/ibov/composition" || path == "/api/ibov/analytics" ||
             path == "/api/other-data/cvm-balancos/status" || path == "/api/other-data/cvm-balancos/plan" ||
             path == "/api/binance/status" || path == "/api/binance/options/chain" || path == "/api/binance/options/surface" || path == "/api/binance/options/fit" ||
             path == "/api/portfolio-opt/catalog" || path == "/api/portfolio-opt/assets") {
    response = json_response(405, "Method Not Allowed", kMethodNotAllowed);
    response.headers.emplace_back("Allow", "GET");
  } else if (path == "/api/other-data/cvm-balancos/pull") {
    response = json_response(405, "Method Not Allowed", kMethodNotAllowed);
    response.headers.emplace_back("Allow", "POST");
  } else {
    response = json_response(404, "Not Found", kNotFound);
  }
  add_simple_cors_headers(response, request);
  return response;
}

void handle_client(int client, Clock::time_point deadline,
                   unsigned short port) {
  SocketGuard socket(client);
  std::string raw;
  const auto read_result = read_request(client, raw, deadline);
  if (read_result == ReadResult::disconnected) {
    return;
  }
  if (read_result == ReadResult::timeout) {
    send_response(client,
                  json_response(408, "Request Timeout", kRequestTimeout));
    return;
  }
  if (read_result == ReadResult::too_large) {
    send_response(client,
                  {400, "Bad Request", std::string(kBadRequest),
                   "text/plain; charset=utf-8", {}});
    return;
  }

  Request request;
  if (read_result != ReadResult::complete || !parse_request(raw, request)) {
    send_response(client,
                  json_response(400, "Bad Request",
                                R"({"detail":"Bad Request"})"));
    return;
  }
  const auto body_result = read_body(client, request, raw, deadline);
  if (body_result != ReadResult::complete) {
    if (body_result == ReadResult::timeout)
      send_response(client, json_response(408, "Request Timeout", kRequestTimeout));
    else if (body_result == ReadResult::too_large)
      send_response(client, json_response(413, "Payload Too Large", R"({"detail":"Payload Too Large"})"));
    else
      send_response(client, json_response(400, "Bad Request", R"({"detail":"Bad Request"})"));
    return;
  }
  send_response(client, route_request(request, port));
}

class WorkerPool {
 public:
  WorkerPool(unsigned short port, std::size_t worker_count,
             std::size_t queue_limit)
      : port_(port), queue_limit_(queue_limit) {
    try {
      workers_.reserve(worker_count);
      for (std::size_t index = 0; index < worker_count; ++index) {
        workers_.emplace_back([this] { worker_loop(); });
      }
    } catch (...) {
      shutdown();
      throw;
    }
  }

  ~WorkerPool() { shutdown(); }

  WorkerPool(const WorkerPool&) = delete;
  WorkerPool& operator=(const WorkerPool&) = delete;

  bool submit(int socket) {
    {
      std::lock_guard<std::mutex> lock(mutex_);
      if (stopping_ || requests_.size() >= queue_limit_) {
        return false;
      }
      requests_.push_back({socket, Clock::now() + kRequestReadTimeout});
    }
    available_.notify_one();
    return true;
  }

 private:
  void worker_loop() {
    while (true) {
      RequestJob job{};
      {
        std::unique_lock<std::mutex> lock(mutex_);
        available_.wait(lock,
                        [this] { return stopping_ || !requests_.empty(); });
        if (stopping_) {
          return;
        }
        job = requests_.front();
        requests_.pop_front();
      }
      try {
        handle_client(job.socket, job.deadline, port_);
      } catch (const std::exception& error) {
        std::cerr << "Request handler failed: " << error.what() << '\n';
      } catch (...) {
        std::cerr << "Request handler failed with an unknown exception\n";
      }
    }
  }

  void shutdown() noexcept {
    {
      std::lock_guard<std::mutex> lock(mutex_);
      if (stopping_) {
        return;
      }
      stopping_ = true;
      while (!requests_.empty()) {
        close(requests_.front().socket);
        requests_.pop_front();
      }
    }
    available_.notify_all();
    for (auto& worker : workers_) {
      if (worker.joinable()) {
        worker.join();
      }
    }
  }

  unsigned short port_;
  std::size_t queue_limit_;
  std::mutex mutex_;
  std::condition_variable available_;
  std::deque<RequestJob> requests_;
  bool stopping_{false};
  std::vector<std::thread> workers_;
};

bool parse_port(const char* value, unsigned short& port) {
  if (value == nullptr || *value == '\0') {
    port = 8001;
    return true;
  }
  char* end = nullptr;
  errno = 0;
  const long parsed = std::strtol(value, &end, 10);
  if (errno != 0 || end == value || *end != '\0' || parsed < 1 ||
      parsed > 65535) {
    return false;
  }
  port = static_cast<unsigned short>(parsed);
  return true;
}

}  // namespace

int main() {
  unsigned short port;
  if (!parse_port(std::getenv("PORT"), port)) {
    std::cerr << "PORT must be an integer between 1 and 65535\n";
    return 2;
  }

  struct sigaction action {};
  action.sa_handler = stop_server;
  sigemptyset(&action.sa_mask);
  action.sa_flags = 0;
  sigaction(SIGINT, &action, nullptr);
  sigaction(SIGTERM, &action, nullptr);
  std::signal(SIGPIPE, SIG_IGN);

  const int listener = socket(AF_INET, SOCK_STREAM, 0);
  if (listener < 0) {
    std::cerr << "socket: " << std::strerror(errno) << '\n';
    return 1;
  }

  int reuse = 1;
  if (setsockopt(listener, SOL_SOCKET, SO_REUSEADDR, &reuse, sizeof(reuse)) <
      0) {
    std::cerr << "setsockopt(SO_REUSEADDR): " << std::strerror(errno) << '\n';
    close(listener);
    return 1;
  }

  sockaddr_in address{};
  address.sin_family = AF_INET;
  address.sin_addr.s_addr = htonl(INADDR_ANY);
  address.sin_port = htons(port);
  if (bind(listener, reinterpret_cast<sockaddr*>(&address), sizeof(address)) <
          0 ||
      listen(listener, 64) < 0) {
    std::cerr << "Unable to listen on port " << port << ": "
              << std::strerror(errno) << '\n';
    close(listener);
    return 1;
  }

  try {
    WorkerPool workers(port, kWorkerCount, kPendingRequestLimit);
    std::cout << "TradeSwift C++ API listening on port " << port
              << " with " << kWorkerCount << " workers" << std::endl;
    while (g_running) {
      const int client = accept(listener, nullptr, nullptr);
      if (client < 0) {
        if (errno == EINTR) {
          continue;
        }
        if (g_running) {
          std::cerr << "accept: " << std::strerror(errno) << '\n';
        }
        break;
      }
      if (!workers.submit(client)) {
        send_response(client, json_response(503, "Service Unavailable",
                                            kServiceUnavailable));
        close(client);
      }
    }
  } catch (const std::exception& error) {
    std::cerr << "Unable to start worker pool: " << error.what() << '\n';
    close(listener);
    return 1;
  }

  close(listener);
  return 0;
}
