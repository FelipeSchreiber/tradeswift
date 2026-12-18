#!/usr/bin/env bash
set -euo pipefail

server_binary="${1:?usage: http_contract.sh /path/to/server}"
port="${TEST_PORT:-18121}"
base_url="http://127.0.0.1:${port}"

PORT="$port" "$server_binary" &
server_pid=$!
cleanup() {
  kill "$server_pid" 2>/dev/null || true
  wait "$server_pid" 2>/dev/null || true
}
trap cleanup EXIT

ready=false
for _ in $(seq 1 50); do
  if curl --silent --fail "$base_url/api/health" >/dev/null; then
    ready=true
    break
  fi
  sleep 0.1
done
if [[ "$ready" != true ]]; then
  echo "Server failed to start on port $port" >&2
  exit 1
fi

assert_response() {
  local method="$1"
  local path="$2"
  local expected_status="$3"
  local expected_body="$4"
  local actual_status actual_body

  actual_status="$(curl --silent --output /dev/null --write-out '%{http_code}' \
    --request "$method" "$base_url$path")"
  actual_body="$(curl --silent --request "$method" "$base_url$path")"
  if [[ "$actual_status" != "$expected_status" ]]; then
    echo "$method $path: expected HTTP $expected_status, received $actual_status" >&2
    exit 1
  fi
  if [[ "$actual_body" != "$expected_body" ]]; then
    echo "$method $path: response body differs" >&2
    echo "expected: $expected_body" >&2
    echo "actual:   $actual_body" >&2
    exit 1
  fi
}

assert_response GET /api/health 200 '{"status":"ok"}'
assert_response GET /api/portfolio/health 200 '{"status":"stub"}'
assert_response GET /api/research/health 200 '{"status":"stub"}'
assert_response GET /api/intelligence/health 200 '{"status":"stub"}'
assert_response GET /api/execution/health 200 '{"status":"stub"}'
assert_response GET "/api/health?probe=1" 200 '{"status":"ok"}'
assert_response GET /api/defaults 200 \
  '{"market":{"spot":5.4,"rd":0.105,"rf":0.05,"seed":42,"noise_bps":15.0},"tenors":["1W","2W","1M","2M","3M","6M","9M","1Y"]}'
assert_response GET /api/price 405 '{"detail":"Method Not Allowed"}'
assert_response POST /api/health 405 '{"detail":"Method Not Allowed"}'

price_response="$(curl --silent --show-error --write-out $'\n%{http_code}' \
  --header 'Content-Type: application/json' \
  --data '{"n_paths":2}' "$base_url/api/price")"
price_status="${price_response##*$'\n'}"
price_body="${price_response%$'\n'*}"
if [[ "$price_status" != "200" ]] || [[ "$price_body" != *'"style":"european"'* ]]; then
  echo "POST /api/price did not match the legacy Python route contract" >&2
  echo "status: $price_status" >&2
  echo "body: $price_body" >&2
  exit 1
fi

assert_curl_response() {
  local expected_status="$1"
  local expected_body="$2"
  shift 2
  local response actual_status actual_body

  response="$(curl --silent --show-error --write-out $'\n%{http_code}' "$@")"
  actual_status="${response##*$'\n'}"
  actual_body="${response%$'\n'*}"
  if [[ "$actual_status" != "$expected_status" ]]; then
    echo "Expected HTTP $expected_status, received $actual_status for $*" >&2
    exit 1
  fi
  if [[ "$actual_body" != "$expected_body" ]]; then
    echo "Unexpected response body for $*" >&2
    echo "expected: $expected_body" >&2
    echo "actual:   $actual_body" >&2
    exit 1
  fi
}

assert_header() {
  local expected="$1"
  shift
  local headers
  headers="$(curl --silent --show-error --dump-header - --output /dev/null "$@")"
  if ! grep --ignore-case --fixed-strings --quiet -- "$expected" <<<"$headers"; then
    echo "Missing response header '$expected' for $*" >&2
    exit 1
  fi
}

assert_no_header() {
  local name="$1"
  shift
  local headers
  headers="$(curl --silent --show-error --dump-header - --output /dev/null "$@")"
  if grep --ignore-case --extended-regexp --quiet "^${name}:" <<<"$headers"; then
    echo "Unexpected response header '$name' for $*" >&2
    exit 1
  fi
}

assert_curl_response 200 OK \
  --request OPTIONS \
  --header 'Origin: http://localhost:5173' \
  --header 'Access-Control-Request-Method: GET' \
  --header 'Access-Control-Request-Headers: content-type,authorization' \
  "$base_url/api/health"
assert_header 'Access-Control-Allow-Origin: http://localhost:5173' \
  --request OPTIONS \
  --header 'Origin: http://localhost:5173' \
  --header 'Access-Control-Request-Method: GET' \
  --header 'Access-Control-Request-Headers: content-type,authorization' \
  "$base_url/api/health"
assert_header 'Access-Control-Allow-Methods: DELETE, GET, HEAD, OPTIONS, PATCH, POST, PUT, QUERY' \
  --request OPTIONS \
  --header 'Origin: http://localhost:5173' \
  --header 'Access-Control-Request-Method: GET' \
  "$base_url/api/health"
assert_header 'Access-Control-Allow-Headers: content-type,authorization' \
  --request OPTIONS \
  --header 'Origin: http://localhost:5173' \
  --header 'Access-Control-Request-Method: GET' \
  --header 'Access-Control-Request-Headers: content-type,authorization' \
  "$base_url/api/health"
assert_header 'Vary: Origin' \
  --request OPTIONS \
  --header 'Origin: http://localhost:5173' \
  --header 'Access-Control-Request-Method: GET' \
  "$base_url/api/health"
assert_curl_response 200 OK \
  --request OPTIONS \
  --header 'Origin: http://127.0.0.1:5173' \
  --header 'Access-Control-Request-Method: PUT' \
  "$base_url/api/health"
assert_curl_response 200 OK \
  --request OPTIONS \
  --header 'Origin: http://127.0.0.1:5173' \
  --header 'Access-Control-Request-Method: QUERY' \
  "$base_url/api/health"
assert_curl_response 400 'Disallowed CORS method' \
  --request OPTIONS \
  --header 'Origin: http://localhost:5173' \
  --header 'Access-Control-Request-Method: TRACE' \
  "$base_url/api/health"
assert_curl_response 400 'Disallowed CORS origin' \
  --request OPTIONS \
  --header 'Origin: https://untrusted.example' \
  --header 'Access-Control-Request-Method: GET' \
  "$base_url/api/health"
assert_no_header 'Access-Control-Allow-Origin' \
  --request OPTIONS \
  --header 'Origin: https://untrusted.example' \
  --header 'Access-Control-Request-Method: GET' \
  "$base_url/api/health"
assert_response GET /api/health 200 '{"status":"ok"}'
assert_header 'Access-Control-Allow-Origin: http://127.0.0.1:5173' \
  --header 'Origin: http://127.0.0.1:5173' "$base_url/api/health"
assert_no_header 'Access-Control-Allow-Origin' \
  --header 'Origin: https://untrusted.example' "$base_url/api/health"

assert_curl_response 307 '' --max-redirs 0 "$base_url/api/health/?probe=1"
assert_header "Location: $base_url/api/health?probe=1" \
  --max-redirs 0 "$base_url/api/health/?probe=1"
assert_curl_response 307 '' --max-redirs 0 "$base_url/api/defaults/"
assert_header "Location: $base_url/api/defaults" \
  --max-redirs 0 "$base_url/api/defaults/"

exec {slow_fd}<>"/dev/tcp/127.0.0.1/$port"
printf 'GET /api/health HTTP/1.1\r\nHost: localhost\r\nX-Pending: ' >&"$slow_fd"
sleep 1
printf 'still-incomplete' >&"$slow_fd"
if ! IFS= read -r -t 4 slow_status <&"$slow_fd"; then
  echo "Timed-out request did not receive an HTTP response" >&2
  exit 1
fi
if [[ "$slow_status" != "HTTP/1.1 408 Request Timeout"* ]]; then
  echo "Expected HTTP 408 for a slow request, received: $slow_status" >&2
  exit 1
fi
while IFS= read -r slow_header <&"$slow_fd"; do
  [[ "$slow_header" == $'\r' ]] && break
done
slow_body="$(cat <&"$slow_fd")"
if [[ "$slow_body" != '{"detail":"Request Timeout"}' ]]; then
  echo "Unexpected slow-request response body: $slow_body" >&2
  exit 1
fi
exec {slow_fd}>&-

exec {large_fd}<>"/dev/tcp/127.0.0.1/$port"
large_prefix='GET /api/health HTTP/1.1
Host: localhost
X-Large: '
large_prefix="${large_prefix//$'\n'/$'\r\n'}"
printf '%s' "$large_prefix" >&"$large_fd"
large_value_size=$((16 * 1024 + 1 - ${#large_prefix}))
printf -v large_value '%*s' "$large_value_size" ''
large_value="${large_value// /A}"
printf '%s\r\n\r\n' "$large_value" >&"$large_fd"
if ! IFS= read -r -t 3 large_status <&"$large_fd"; then
  echo "Oversized request did not receive an HTTP response" >&2
  exit 1
fi
if [[ "$large_status" != "HTTP/1.1 400 Bad Request"* ]]; then
  echo "Expected HTTP 400 for oversized headers, received: $large_status" >&2
  exit 1
fi
while IFS= read -r large_header <&"$large_fd"; do
  [[ "$large_header" == $'\r' ]] && break
done
large_body="$(cat <&"$large_fd")"
if [[ "$large_body" != "Invalid HTTP request received." ]]; then
  echo "Unexpected oversized-request response body: $large_body" >&2
  exit 1
fi
exec {large_fd}>&-

declare -a pending_fds=()
for _ in $(seq 1 36); do
  exec {pending_fd}<>"/dev/tcp/127.0.0.1/$port"
  pending_fds+=("$pending_fd")
  printf 'GET /api/health HTTP/1.1\r\nHost: localhost\r\nX-Pending: ' >&"$pending_fd"
done
sleep 0.1
exec {overload_fd}<>"/dev/tcp/127.0.0.1/$port"
printf 'GET /api/health HTTP/1.1\r\nHost: localhost\r\n\r\n' >&"$overload_fd"
if ! IFS= read -r -t 3 overload_status <&"$overload_fd"; then
  echo "Saturated service did not return an HTTP response" >&2
  exit 1
fi
if [[ "$overload_status" != "HTTP/1.1 503 Service Unavailable"* ]]; then
  echo "Expected bounded-queue HTTP 503, received: $overload_status" >&2
  exit 1
fi
for pending_fd in "${pending_fds[@]}"; do
  exec {pending_fd}>&-
done
exec {overload_fd}>&-

echo "HTTP contract and hardening tests passed (28 assertions)"
