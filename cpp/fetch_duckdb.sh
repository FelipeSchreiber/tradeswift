#!/usr/bin/env bash
set -euo pipefail
version=1.5.6
case "$(uname -sm)" in
  "Linux x86_64") platform=amd64; hash=b845005f5132a7d8180057c35e14a7626632258782f871a90861b19c1c03841b ;;
  "Linux aarch64") platform=arm64; hash=b72ed9f05003f5e9d2015f7ceada6416b377d9dd33169cdde3c9e33897856eee ;;
  *) echo 'Expected a glibc Linux x86_64 or aarch64 build host. Use Docker Compose on other hosts.' >&2; exit 1 ;;
esac
target=$1
mkdir -p "$target"
archive="$target/libduckdb.zip"
if [[ -n "${DUCKDB_ARCHIVE:-}" ]]; then
  cp "$DUCKDB_ARCHIVE" "$archive"
else
  curl --fail --silent --show-error --location --retry 3 \
    "https://github.com/duckdb/duckdb/releases/download/v$version/libduckdb-linux-$platform.zip" -o "$archive"
fi
echo "$hash  $archive" | sha256sum --check -
unzip -oq "$archive" duckdb.h libduckdb.so -d "$target"
rm "$archive"
touch "$target/duckdb.h" "$target/libduckdb.so"
