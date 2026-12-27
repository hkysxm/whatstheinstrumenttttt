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
# The release branch carries the signed artifact. Its first parent identifies
# the exact source. Only this new binary is staged, using an isolated index.
export GIT_INDEX_FILE="$dir/release-index"
git read-tree "$sha"
blob=$(git hash-object -w "$dir/shiyin-debug.apk")
git update-index --add --cacheinfo "100644,$blob,shiyin-debug.apk"
parents=(-p "$sha")
previous=$(git ls-remote origin refs/heads/signed-apk)
if [[ -n "$previous" ]]; then
    git fetch origin refs/heads/signed-apk
    parents+=(-p "$(git rev-parse FETCH_HEAD)")
fi
commit=$(git commit-tree "$(git write-tree)" "${parents[@]}" -m "拾音手记升级包 ${sha:0:7}")
git push origin "$commit:refs/heads/signed-apk"
echo "已提交签名包，等待 GitHub Actions 验证和发布。"
