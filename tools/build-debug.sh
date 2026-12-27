#!/usr/bin/env bash
# Build directly with Android SDK tools. The cache holds downloaded dependencies and the debug key.
set -euo pipefail
repo=$(cd "$(dirname "$0")/.." && pwd)
cache=${SHIYIN_CACHE:-"$HOME/.cache/shiyin-android"}
mkdir -p "$cache" "$repo/build"
cache=$(cd "$cache" && pwd)
work=$(mktemp -d "$cache/build.XXXXXX")
trap 'rm -rf "$work"' EXIT
fetch() {
    local url=$1 dest=$2 algo=$3 sum=$4 mirror=${5:-}
    if ! echo "$sum  $cache/$dest" | "$algo" --check --status; then
        if ! curl -fsSL --retry 2 "$url" -o "$work/download"; then
            if [[ -z "$mirror" ]] || ! curl -fsSL --retry 2 "$mirror" -o "$work/download"; then
                echo "::error::Failed to download $dest from $url"
                exit 1
            fi
        fi
        echo "$sum  $work/download" | "$algo" --check
        mv "$work/download" "$cache/$dest"
    fi
}
if [[ -n "${ANDROID_HOME:-}" && -f "$ANDROID_HOME/platforms/android-35/android.jar" && -x "$ANDROID_HOME/build-tools/35.0.0/aapt2" ]]; then
    bt="$ANDROID_HOME/build-tools/35.0.0"
    platform="$ANDROID_HOME/platforms/android-35/android.jar"
else
    sdk=https://dl.google.com/android/repository
    fetch "$sdk/platform-35_r02.zip" platform.zip sha1sum 0bb560a90a7a2cbd0dd8348224d518b638fe7949
    fetch "$sdk/build-tools_r35_linux.zip" build.zip sha1sum 2cfaa0bbb2336e9ec18ed3ecea84fa2e2af607bc
    unzip -qo "$cache/platform.zip" '*/android.jar' -d "$work"
    unzip -qo "$cache/build.zip" -d "$work"
    bt="$work/android-15"
    platform="$work/android-35/android.jar"
fi
for a in tensorflow-lite tensorflow-lite-api; do
    sum=709db81fbfba461b1ed27e9c1e83817c2d7cc60469074eaa36c88fb8dbea4886
    if [[ $a == tensorflow-lite-api ]]; then sum=1d1ffffe9d15969882c856249a3018ccd2199319e195a63b7b58699fc8cb836f; fi
    path="org/tensorflow/$a/2.14.0/$a-2.14.0.aar"
    fetch "https://repo.maven.apache.org/maven2/$path" "$a.aar" sha256sum "$sum" \
        "https://maven-central.storage-download.googleapis.com/maven2/$path"
    unzip -p "$cache/$a.aar" classes.jar > "$work/$a.jar"
done
src="$repo/app/src/main"
echo "10c95ea3eb9a7bb4cb8bddf6feb023250381008177ac162ce169694d05c317de  $src/assets/yamnet.tflite" | sha256sum --check --status
echo "3db297d54af8e01c6e5618245c956b1d71b6a2b978cb2dedb527173186552676  $src/assets/basic-pitch.tflite" | sha256sum --check --status
echo "0c94a1a6598a072e1536c3cac6eac895db55acbe5763de480c3f986693a88a10  $src/assets/timbre.bin" | sha256sum --check --status
echo "18ba4485e580af439b26027a38d9f096b5da0bc7862a57aec6122428e4e13a26  $src/assets/fusion.bin" | sha256sum --check --status
echo "9cac59b032a791918f15b607fab78cf07ef13ae2a7d0c1727d1cd6dd87a40eec  $src/assets/trees.bin" | sha256sum --check --status
echo "cc43efaf7dd425d837f3b487d4036d0df45cefe3fdfd75b91a7b83c73549baa5  $src/assets/folk.bin" | sha256sum --check --status
cd "$work"
mkdir classes
java com.sun.tools.javac.Main -encoding UTF-8 -source 8 -target 8 -bootclasspath "$bt/core-lambda-stubs.jar:$platform" \
  -cp tensorflow-lite.jar:tensorflow-lite-api.jar -d classes "$src"/java/org/shiyin/notebook/*.java
(cd classes && zip -qr ../app.jar .)
"$bt/d8" --min-api 26 --lib "$platform" --output "$work" app.jar tensorflow-lite.jar tensorflow-lite-api.jar
"$bt/aapt2" compile --dir "$src/res" -o res.zip
"$bt/aapt2" link --debug-mode -I "$platform" res.zip --manifest "$src/AndroidManifest.xml" -A "$src/assets" -0 tflite -o unsigned.apk
unzip -qo "$cache/tensorflow-lite.aar" 'jni/*'
mv jni lib
zip -q unsigned.apk classes.dex
zip -q -r unsigned.apk lib
"$bt/zipalign" -f 4 unsigned.apk aligned.apk
if [[ "${REQUIRE_UPGRADE_SIGNER:-0}" == 1 && ! -f "$cache/debug.jks" ]]; then
    echo "缺少升级签名文件，取消发布构建。" >&2
    exit 1
fi
if [[ ! -f "$cache/debug.jks" ]]; then
    keytool -genkeypair -keystore "$work/debug.jks" -storepass android -keypass android -alias androiddebugkey \
      -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Android Debug,O=Android,C=US'
    mv -n "$work/debug.jks" "$cache/debug.jks"
fi
"$bt/apksigner" sign --ks "$cache/debug.jks" --ks-pass pass:android --out debug.apk aligned.apk
"$bt/apksigner" verify --verbose debug.apk
if [[ "${REQUIRE_UPGRADE_SIGNER:-0}" == 1 ]]; then
    APKSIGNER="$bt/apksigner" bash "$repo/tools/verify-upgrade.sh" debug.apk
fi
"$bt/aapt" dump badging debug.apk | sed -n '1,8p'
if (( $(stat -c %s debug.apk) > 1000000000 )); then
    echo "::error::APK 超过 1 GB"
    exit 1
fi
cp debug.apk "$repo/build/拾音手记.apk"
