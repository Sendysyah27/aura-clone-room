#!/usr/bin/env bash
# Manual APK build: javac -> d8 -> aapt2 -> zipalign -> apksigner. Framework-only, no external deps.
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-$HOME/android-sdk}"
if [ ! -d "$SDK/platforms" ]; then echo "Android SDK not found at $SDK (set ANDROID_HOME)"; exit 1; fi
PLATFORM=$(ls "$SDK/platforms" | sort -V | tail -1)
ANDROID_JAR="$SDK/platforms/$PLATFORM/android.jar"
BT=""
for d in $(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -Vr); do
  if [ -x "$d/aapt2" ] && [ -x "$d/d8" ]; then BT="$d"; break; fi
done
[ -n "$BT" ] || { echo "build-tools with aapt2/d8 not found under $SDK/build-tools"; exit 1; }
AAPT2="$BT/aapt2"; D8="$BT/d8"
ZIPALIGN="$BT/zipalign"; [ -x "$ZIPALIGN" ] || ZIPALIGN=""
APKSIGNER="$BT/apksigner"; [ -x "$APKSIGNER" ] || APKSIGNER="$(command -v apksigner || true)"
echo "SDK=$SDK PLATFORM=$PLATFORM BT=$BT"

BUILD=build; DIST=dist
rm -rf "$BUILD" "$DIST"; mkdir -p "$BUILD/classes" "$BUILD/dex" "$BUILD/gen" "$DIST"

find src -name '*.java' > "$BUILD/sources.txt"
echo "Compiling $(wc -l < "$BUILD/sources.txt") java files..."
javac --release 17 -nowarn -cp "$ANDROID_JAR" -d "$BUILD/classes" @"$BUILD/sources.txt"

echo "Dexing..."
find "$BUILD/classes" -name '*.class' > "$BUILD/classlist.txt"
"$D8" --min-api 29 --lib "$ANDROID_JAR" --output "$BUILD/dex" @"$BUILD/classlist.txt"

echo "Packaging resources..."
"$AAPT2" compile --dir res -o "$BUILD/res.zip"
"$AAPT2" link -o "$BUILD/app-unsigned.apk" -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml \
  --min-sdk-version 29 --target-sdk-version 34 \
  --version-code 1 --version-name 1.0.0 \
  "$BUILD/res.zip"
cp "$BUILD/dex/classes.dex" "$BUILD/"
( cd "$BUILD" && zip -q app-unsigned.apk classes.dex )

UNSIGNED="$BUILD/app-unsigned.apk"
if [ -n "$ZIPALIGN" ]; then "$ZIPALIGN" -f 4 "$UNSIGNED" "$BUILD/app-aligned.apk"; UNSIGNED="$BUILD/app-aligned.apk"; fi

KS="${KEYSTORE:-$BUILD/debug.keystore}"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
OUT="$DIST/muse-room-clone.apk"
"$APKSIGNER" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android --out "$OUT" "$UNSIGNED"
"$APKSIGNER" verify --verbose --print-certs "$OUT" | head -5
"$AAPT2" dump badging "$OUT" | head -3
echo "OK: $OUT"
