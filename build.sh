#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_HOME:?Android SDK with platform 35}"
: "${XPOSED_API_JAR:?compile-only Xposed API 82 jar}"
: "${KEYSTORE:?signing keystore}"
: "${APKSIGNER_KS_PASS:?keystore password}"
export APKSIGNER_KS_PASS
t="$ANDROID_HOME/build-tools/35.0.0"
a="$ANDROID_HOME/platforms/android-35/android.jar"
rm -rf build
mkdir -p build/classes build/dex
"$t/aapt2" compile --dir res -o build/resources.zip
"$t/aapt2" link -I "$a" --manifest AndroidManifest.xml -A assets -o build/resources.apk build/resources.zip
if [[ -n "${ECJ_JAR:-}" ]]; then
  java -jar "$ECJ_JAR" -1.8 -proc:none -encoding UTF-8 -cp "$a:$XPOSED_API_JAR" -d build/classes $(find src -name '*.java')
else
  javac --release 8 -encoding UTF-8 -cp "$a:$XPOSED_API_JAR" -d build/classes $(find src -name '*.java')
fi
"$t/d8" --release --min-api 26 --lib "$a" --classpath "$XPOSED_API_JAR" --output build/dex $(find build/classes -name '*.class')
cp build/resources.apk build/unsigned.apk
(cd build/dex && zip -q -9 ../unsigned.apk classes.dex)
"$t/zipalign" -f 4 build/unsigned.apk build/aligned.apk
version="$(sed -n 's/.*android:versionName="\([0-9][0-9.]*\)".*/\1/p' AndroidManifest.xml)"
: "${version:?numeric android:versionName is required}"
apk="build/OnePlus-Native-Search-Actions-Amap-${version}.apk"
"$t/apksigner" sign --ks "$KEYSTORE" --ks-pass env:APKSIGNER_KS_PASS --out "$apk" build/aligned.apk
"$t/apksigner" verify --verbose "$apk"
