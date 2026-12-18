#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
export API_PORT=${API_PORT:-18301} WEB_PORT=${WEB_PORT:-18311}
project="tradeswift-test-$$-$RANDOM"
stack=(docker compose -p "$project" -f compose.yaml -f tests/stack/compose.yaml)
cleanup() {
  "${stack[@]}" down -v --rmi local
}
trap cleanup EXIT
"${stack[@]}" up -d --build --wait
node tests/stack/contract.mjs
if [[ -n "${CHROME_BIN:-}" || "${TEST_BROWSER:-0}" == 1 ]]; then
  node frontend/stack-browser.mjs
fi
