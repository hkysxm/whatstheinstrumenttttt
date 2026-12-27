#!/usr/bin/env bash
# The long-lived local 1.6 signer. Never publish an ephemeral CI key as an update.
set -euo pipefail
expected=0e8383ba3131d45d5ae68051cb7d9477c21750b749e762faa44a6e3c6e367168
signer=${APKSIGNER:-apksigner}
details=$("$signer" verify --print-certs "$1")
actual=$(awk '/certificate SHA-256 digest:/{print $NF}' <<<"$details")
if [[ "$actual" != "$expected" ]]; then
  echo "签名与拾音手记本地升级包不一致，取消发布。" >&2
  exit 1
fi
