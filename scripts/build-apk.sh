#!/usr/bin/env bash
# Build JL1.apk without Gradle/Android Studio.
# Requires JDK 17 and Android SDK platforms;android-34 + build-tools;34.0.0.
set -euo pipefail
cd "$(dirname "$0")/.."
ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
BUILD_TOOLS="$ANDROID_HOME/build-tools/34.0.0"
ANDROID_JAR="$ANDROID_HOME/platforms/android-34/android.jar"
JAVA_HOME="${JAVA_HOME:-$HOME/jdk}"
export PATH="$JAVA_HOME/bin:$PATH"
OUT="build"
rm -rf "$OUT/gen" "$OUT/classes" "$OUT/dex"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "== Resources =="
sed 's/<manifest /<manifest package="nl.dxjungle.jl1" /' \
    app/src/main/AndroidManifest.xml > "$OUT/AndroidManifest.xml"
"$BUILD_TOOLS/aapt2" compile --dir app/src/main/res -o "$OUT/compiled.zip"
"$BUILD_TOOLS/aapt2" link \
    -o "$OUT/unsigned.apk" \
    -I "$ANDROID_JAR" \
    --manifest "$OUT/AndroidManifest.xml" \
    --auto-add-overlay \
    -R "$OUT/compiled.zip" \
    --java "$OUT/gen" \
    --min-sdk-version 24 \
    --target-sdk-version 34 \
    --version-code 30 \
    --version-name 0.2.26

echo "== Java =="
find app/src/main/java "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -cp "$ANDROID_JAR" \
    -d "$OUT/classes" @"$OUT/sources.txt"

echo "== Dex =="
"$BUILD_TOOLS/d8" --lib "$ANDROID_JAR" --min-api 24 \
    --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')

echo "== Package, align, sign =="
cp "$OUT/unsigned.apk" "$OUT/with-dex.apk"
(cd "$OUT/dex" && zip -q ../with-dex.apk classes.dex)
"$BUILD_TOOLS/zipalign" -f -p 4 "$OUT/with-dex.apk" "$OUT/aligned.apk"
if [ ! -f "$OUT/debug.keystore" ]; then
    keytool -genkeypair -keystore "$OUT/debug.keystore" \
        -storepass android -keypass android \
        -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=DX Jungle Debug,O=DX Jungle,C=NL"
fi
"$BUILD_TOOLS/apksigner" sign \
    --ks "$OUT/debug.keystore" \
    --ks-pass pass:android --key-pass pass:android \
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
    --out "$OUT/JL1.apk" "$OUT/aligned.apk"
"$BUILD_TOOLS/apksigner" verify --verbose "$OUT/JL1.apk"
echo "Done: $OUT/JL1.apk"
