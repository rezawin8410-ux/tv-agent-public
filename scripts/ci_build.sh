#!/usr/bin/env bash
# CI build for TV Agent — runs on GitHub ubuntu-latest (Android SDK preinstalled).
# Nothing is downloaded to the phone: only the signed APK artifact comes back.
set -euo pipefail

SDK="${ANDROID_HOME:-/usr/local/lib/android/sdk}"
API="${TV_COMPILE_API:-28}"
BTVER="${TV_BT_VER:-34.0.0}"

BT="$SDK/build-tools/$BTVER"
JAR="$SDK/platforms/android-$API/android.jar"

if [ ! -x "$BT/aapt2" ]; then
  echo "!! build-tools $BTVER not found at $BT" >&2
  ls -d "$SDK"/build-tools/* 2>/dev/null || true
  exit 3
fi
[ -f "$JAR" ] || { echo "!! missing $JAR" >&2; exit 3; }

VERSION="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml | head -1)"
CODE="$(sed -n 's/.*android:versionCode="\([^"]*\)".*/\1/p' AndroidManifest.xml | head -1)"
PKG="$(sed -n 's/.*package="\([^"]*\)".*/\1/p' AndroidManifest.xml | head -1)"
echo "== $PKG v$VERSION (code $CODE) | compileSdk $API | build-tools $BTVER"

rm -rf build out
mkdir -p build/gen build/classes build/dex out

echo "== aapt2 compile"
"$BT/aapt2" compile --dir res -o build/res.zip

echo "== aapt2 link"
"$BT/aapt2" link -o build/base.apk -I "$JAR" \
  --manifest AndroidManifest.xml -A assets \
  --min-sdk-version 21 --target-sdk-version "$API" \
  --java build/gen build/res.zip

echo "== javac"
find src -name '*.java' | sed 's|^|./|' > build/srcs.txt
find build/gen -name 'R.java' >> build/srcs.txt
javac --release 8 -nowarn -classpath "$JAR" -d build/classes -encoding UTF-8 @build/srcs.txt

echo "== d8"
CLASSES="$(find build/classes -name '*.class' | tr '\n' ' ')"
# shellcheck disable=SC2086
"$BT/d8" --release --lib "$JAR" --min-api 21 --output build/dex $CLASSES

echo "== package"
cp build/base.apk build/unsigned.apk
( cd build/dex && zip -q -j ../unsigned.apk classes.dex )
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk

echo "== sign"
KS=release.keystore
PASS="${TV_KS_PASS:-android}"
if [ -n "${TV_KEYSTORE_B64:-}" ]; then
  printf '%s' "$TV_KEYSTORE_B64" | base64 -d > build/injected.keystore
  KS=build/injected.keystore
  echo "   using keystore injected from secret TV_KEYSTORE_B64"
elif [ ! -f "$KS" ]; then
  KS=build/auto-release.keystore
  PASS="android"
  echo "   generating ephemeral CI signing keystore at $KS"
  keytool -genkeypair -v -keystore "$KS" -storepass "$PASS" -keypass "$PASS" \
    -alias tvagent -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=TV Agent, OU=Mobile, O=TVAgent, L=Tehran, ST=Tehran, C=IR" >/dev/null 2>&1
fi
OUT="out/TV-Agent-v${VERSION}-${CODE}.apk"
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$PASS" --key-pass "pass:$PASS" \
  --out "$OUT" build/aligned.apk

echo "== verify"
"$BT/apksigner" verify --verbose "$OUT" | head -8
"$BT/aapt2" dump badging "$OUT" > build/badging.txt || true
sed -n '1,4p;/package:/p;/launchable-activity/p;/sdkVersion/p' build/badging.txt | head -12
ls -l "$OUT"
# basename-only checksums: `sha256sum out/x.apk` writes the path, so `sha256sum -c` fails
# for anyone verifying from a different directory (as the release download does).
( cd out && sha256sum "$(basename "$OUT")" > SHA256SUMS )
cat out/SHA256SUMS
echo "== BUILD OK"
