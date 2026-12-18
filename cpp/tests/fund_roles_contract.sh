#!/usr/bin/env bash
set -euo pipefail
root=$(mktemp -d)
trap 'rm -rf "$root"' EXIT
export TRADESWIFT_DATA_LAKE="$root"
fixtures=tests/fixtures/cda_roles
mkdir -p "$root/cvm/asset_nav_aum" "$root/cvm/cda_cotas_fundos"
cp "$fixtures/funds.csv" "$root/cvm/asset_nav_aum/tp_fundo_corrigido.csv"
cp "$fixtures"/cda_fi_BLC_2_*.csv "$root/cvm/cda_cotas_fundos/"
"$1"
cmp "$fixtures/expected.csv" "$root/funds/role_corrigido.csv"
printf 'CNPJ_FUNDO;TP_APLIC\n' > "$root/cvm/cda_cotas_fundos/cda_fi_BLC_2_bad.csv"
if "$1" 2>"$root/error"; then exit 1; fi
grep -q 'missing CDA column' "$root/error"
cmp "$fixtures/expected.csv" "$root/funds/role_corrigido.csv"
