#!/usr/bin/env bash
set -euo pipefail
root=$(mktemp -d)
trap 'rm -rf "$root"' EXIT
export TRADESWIFT_DATA_LAKE="$root"
fixtures=tests/fixtures/fund_reports
cp -r "$fixtures/cvm" "$root/"
"$2" types
cmp "$fixtures/funds/fund_type_time_series.csv" "$root/funds/fund_type_time_series.csv"
"$1"
"$2" all
for file in "$fixtures"/funds/*.csv; do
  cmp "$file" "$root/funds/${file##*/}"
done
