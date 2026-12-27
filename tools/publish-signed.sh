#!/usr/bin/env bash
# Fallback for a repository without permission to configure Actions secrets.
# Build exactly the verified main commit, with the existing local keystore.
set -euo pipefail
cd "$(dirname "$0")/.."
sha=$(git rev-parse main)
if [[ "$(gh api 'repos/{owner}/{repo}/commits/main' --jq .sha)" != "$sha" ]]; then
    echo '请先同步本地与云端 main。' >&2
    exit 1
fi
run=$(gh run list --workflow android.yml --branch main --commit "$sha" --limit 1 --json databaseId --jq '.[0].databaseId')
[[ "$run" =~ ^[0-9]+$ ]] || { echo '尚未找到对应的 Android 构建。' >&2; exit 1; }
gh run watch "$run" --exit-status --interval 5
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
git archive "$sha" | tar -x -C "$dir"
(
    cd "$dir"
    bash tools/test-audio.sh
    REQUIRE_UPGRADE_SIGNER=1 bash tools/build-debug.sh
    cp build/拾音手记.apk shiyin-debug.apk
)
[[ "$(gh api 'repos/{owner}/{repo}/commits/main' --jq .sha)" == "$sha" ]]
gh release create "android-$run-local" "$dir/shiyin-debug.apk" --target "$sha" --latest \
    --title "拾音手记 · Android 调试版 ${sha:0:7}" \
    --notes "适用于 Android 8.0 及以上版本。沿用 1.6 本地升级包签名。旧版若签名不同，请先导出重要录音。"
