#!/usr/bin/env bash
set -euo pipefail
# The XGBoost4J distribution exports the same C API from its native CPU library.
version=3.0.4
arch=$(uname -m)
case "$(uname -s)-$arch" in
  Linux-x86_64|Linux-aarch64) ;;
  *) echo "The native forecast CLI requires Linux x86_64 or aarch64." >&2; exit 1 ;;
esac
target=${1:?Usage: fetch_xgboost.sh TARGET_DIRECTORY}
cache=${XGBOOST_DOWNLOAD_CACHE:-"$target/.download-cache"}
mkdir -p "$target" "$cache"
work=$(mktemp -d "$target/.xgboost.XXXXXX")
downloads=$(mktemp -d "$cache/.download.XXXXXX")
trap 'rm -rf -- "$work" "$downloads"' EXIT

jar_sha=1f31737562bf45df8b55f59a86d48bd426ae2697a39e0ce006df088edcfd3e3b
header_sha=2ccec6e5301fa5a1324f60af48b9c6be5879e590ed583ec9d74297e6018860bc
archive="$cache/xgboost4j_2.13-$version.jar"
header="$cache/c_api-$version.h"

valid_sha() {
  [[ -f "$2" ]] && printf '%s  %s\n' "$1" "$2" | sha256sum --check --status
}

download() {
  printf 'Fetching XGBoost dependency: %s\n' "$1" >&2
  curl --fail --silent --show-error --location \
    --proto '=https' --proto-redir '=https' \
    --connect-timeout 10 --max-time 120 --retry 1 --retry-max-time 15 \
    --output "$2" "$1"
}

fetch_verified() {
  local sha=$1 destination=$2 url
  shift 2
  for url in "$@"; do
    if download "$url" "$downloads/candidate"; then
      if valid_sha "$sha" "$downloads/candidate"; then
        mv -f -- "$downloads/candidate" "$destination"
        return 0
      fi
      printf 'XGBoost dependency checksum mismatch: %s\n' "$url" >&2
    fi
  done
  return 1
}

if ! valid_sha "$jar_sha" "$archive"; then
  maven_path="ml/dmlc/xgboost4j_2.13/$version/xgboost4j_2.13-$version.jar"
  # The Google-hosted mirror serves the same Maven Central artifact. Every
  # download (and restored cache hit) must match the repository pin.
  fetch_verified "$jar_sha" "$archive" \
    "https://repo.maven.apache.org/maven2/$maven_path" \
    "https://maven-central.storage-download.googleapis.com/maven2/$maven_path" \
    "https://repo1.maven.org/maven2/$maven_path" || {
      echo "Could not fetch the verified XGBoost4J $version JAR from Maven Central." >&2
      exit 1
    }
fi

if ! valid_sha "$header_sha" "$header"; then
  if ! fetch_verified "$header_sha" "$header" \
    "https://raw.githubusercontent.com/dmlc/xgboost/v$version/include/xgboost/c_api.h"; then
    # Use GitHub's official source archive when raw.githubusercontent.com
    # is unavailable. Extract only the known path and verify the same bytes.
    if ! download "https://codeload.github.com/dmlc/xgboost/tar.gz/refs/tags/v$version" "$downloads/source.tar.gz" \
      || ! tar -xOzf "$downloads/source.tar.gz" "xgboost-$version/include/xgboost/c_api.h" > "$downloads/candidate" \
      || ! valid_sha "$header_sha" "$downloads/candidate"; then
      echo "Could not fetch the verified XGBoost $version C API header." >&2
      exit 1
    fi
    mv -f -- "$downloads/candidate" "$header"
  fi
fi

# Publish only fully verified inputs and a successfully extracted native library.
cp -- "$header" "$work/c_api.h"
unzip -p "$archive" "lib/linux/$arch/libxgboost4j.so" > "$work/libxgboost4j.so"
mv -f -- "$work/c_api.h" "$target/c_api.h"
mv -f -- "$work/libxgboost4j.so" "$target/libxgboost4j.so"
