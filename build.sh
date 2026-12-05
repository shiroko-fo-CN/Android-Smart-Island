#!/usr/bin/env bash
#
# SmartIsland · 手工构建脚本（不用 Gradle）
#
# 依赖：JDK 17+、Android SDK（build-tools + platform）。
# 用法：
#   ./build.sh
#   ANDROID_SDK_ROOT=~/Library/Android/sdk ./build.sh
#   API_LEVEL=34 BUILD_TOOLS=34.0.0 ./build.sh
#
# 产物：build/SmartIsland-<versionName>.apk
#
set -euo pipefail

PROJ="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}"
API_LEVEL="${API_LEVEL:-34}"
OUT="$PROJ/build"
LIBS="$PROJ/libs"
KS="${ISLAND_KEYSTORE:-$PROJ/.keystore/debug.keystore}"

if [ ! -d "$SDK" ]; then
  echo "找不到 Android SDK：$SDK"
  echo "请设置 ANDROID_SDK_ROOT（或 ANDROID_HOME）后重试。"
  exit 1
fi

# build-tools：优先环境变量，其次 SDK 里版本号最大的
BT="${BUILD_TOOLS:-}"
if [ -z "$BT" ]; then
  BT="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort | tail -1 || true)"
fi
# 兼容把 build-tools 直接放在 SDK 根目录的布局
if [ -z "$BT" ] && [ -d "$SDK/android-14" ]; then BT="$SDK/android-14"; fi
if [ -z "$BT" ] || [ ! -x "$BT/aapt2" ]; then
  echo "找不到 aapt2，请安装 build-tools（sdkmanager \"build-tools;$API_LEVEL.0.0\"）"
  exit 1
fi

# android.jar：标准 platforms/ 布局，或直接放在 SDK 根目录
AJ=""
for c in "$SDK/platforms/android-$API_LEVEL/android.jar" "$SDK/android-$API_LEVEL/android.jar"; do
  if [ -f "$c" ]; then AJ="$c"; break; fi
done
if [ -z "$AJ" ]; then
  echo "找不到 android.jar（API $API_LEVEL），请安装对应 platform。"
  exit 1
fi

VER="$(grep -o 'android:versionName="[^"]*"' "$PROJ/AndroidManifest.xml" | head -1 | cut -d'"' -f2)"
echo "== SmartIsland $VER =="
echo "   SDK: $SDK"
echo "   BT : $BT"
echo "   API: $AJ"

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "== aapt2 compile =="
"$BT/aapt2" compile --dir "$PROJ/res" -o "$OUT/res.zip"

echo "== aapt2 link =="
"$BT/aapt2" link -o "$OUT/base.apk" -I "$AJ" \
  --manifest "$PROJ/AndroidManifest.xml" \
  -R "$OUT/res.zip" \
  --java "$OUT/gen" \
  --auto-add-overlay \
  -0 ttf \
  --min-sdk-version 26 --target-sdk-version 32

echo "== javac =="
CP="$AJ:$(ls "$LIBS"/*.jar | tr '\n' ':')"
javac --release 8 -nowarn -cp "$CP" \
  -d "$OUT/classes" \
  $(find "$PROJ/src" "$OUT/gen" -name "*.java")

echo "== d8 =="
"$BT/d8" --release --min-api 26 --lib "$AJ" \
  --output "$OUT/dex" \
  $(find "$OUT/classes" -name "*.class") \
  "$LIBS"/shizuku-api.jar "$LIBS"/shizuku-aidl.jar "$LIBS"/shizuku-provider.jar

echo "== pack =="
cd "$OUT" && zip -q -j base.apk dex/classes.dex
"$BT/zipalign" -f 4 base.apk aligned.apk

# 本地调试签名：仅用于自己装，不要用它上架
if [ ! -f "$KS" ]; then
  mkdir -p "$(dirname "$KS")"
  keytool -genkeypair -v -keystore "$KS" -storepass android \
    -alias androiddebugkey -keypass android -dname "CN=SmartIsland,OU=Island,O=Dev,C=CN" \
    -keyalg RSA -keysize 2048 -validity 10950 >/dev/null 2>&1
fi

APK="$OUT/SmartIsland-$VER.apk"
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android --out "$APK" aligned.apk

echo "== OK =="
ls -la "$APK"
"$BT/apksigner" verify --print-certs "$APK" | head -3
