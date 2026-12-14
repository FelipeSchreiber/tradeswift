#!/usr/bin/env bash
set -euo pipefail
# The XGBoost4J distribution exports the same C API from its native CPU library.
version=3.0.4
arch=$(uname -m)
case "$(uname -s)-$arch" in
  Linux-x86_64|Linux-aarch64) ;;
  *) echo "The native forecast CLI requires Linux x86_64 or aarch64." >&2; exit 1 ;;
esac
target=$1
mkdir -p "$target"
archive="$target/xgboost.jar"
header="$target/c_api.h.tmp"
url="https://repo.maven.apache.org/maven2/ml/dmlc/xgboost4j_2.13/$version/xgboost4j_2.13-$version.jar"
curl --fail --silent --show-error --location --retry 3 "$url" -o "$archive"
curl --fail --silent --show-error --location --retry 3 \
  "https://raw.githubusercontent.com/dmlc/xgboost/v$version/include/xgboost/c_api.h" -o "$header"
echo "1f31737562bf45df8b55f59a86d48bd426ae2697a39e0ce006df088edcfd3e3b  $archive" | sha256sum -c -
echo "2ccec6e5301fa5a1324f60af48b9c6be5879e590ed583ec9d74297e6018860bc  $header" | sha256sum -c -
unzip -ojq "$archive" "lib/linux/$arch/libxgboost4j.so" -d "$target"
mv "$header" "$target/c_api.h"
touch "$target/libxgboost4j.so"
rm "$archive"
