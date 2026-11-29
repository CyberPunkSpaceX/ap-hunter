#!/usr/bin/env bash
# Builds AP Hunter without Gradle / Android Studio, using only:
#   aapt2, apksigner, zipalign (Debian/Ubuntu: apt install android-sdk-build-tools apksigner zipalign)
#   dalvik-exchange (dx)       (apt install dalvik-exchange)
#   kotlinc 2.x                (https://github.com/JetBrains/kotlin/releases)
#   an android.jar for API 34  (set ANDROID_JAR)
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_JAR:?set ANDROID_JAR to platforms/android-34/android.jar}"
: "${KOTLINC:=kotlinc}"
KOTLIN_HOME="${KOTLIN_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v "$KOTLINC")")")")}"
SRC=app/src/main
OUT=build-manual
rm -rf "$OUT"; mkdir -p "$OUT"/{res,classes,dex}

echo "== resources"
sed 's|<manifest |<manifest package="dev.wirelesstools.aphunter" android:versionCode="3" android:versionName="1.2" |' \
  "$SRC/AndroidManifest.xml" > "$OUT/AndroidManifest.xml"
aapt2 compile --dir "$SRC/res" -o "$OUT/res.zip"
aapt2 link -I "$ANDROID_JAR" --manifest "$OUT/AndroidManifest.xml" -A "$SRC/assets" \
  --min-sdk-version 26 --target-sdk-version 34 -o "$OUT/unsigned.apk" "$OUT/res.zip"

echo "== kotlin"
"$KOTLINC" -no-jdk -no-reflect -jvm-target 1.8 -Xlambdas=class -Xsam-conversions=class \
  -classpath "$ANDROID_JAR" -d "$OUT/app.jar" $(find "$SRC/java" -name '*.kt')

echo "== dex"
cp "$KOTLIN_HOME/lib/kotlin-stdlib.jar" "$OUT/stdlib.jar"
zip -q -d "$OUT/stdlib.jar" 'META-INF/versions/*' 'META-INF/*.kotlin_module' >/dev/null 2>&1 || true
dalvik-exchange --dex --min-sdk-version=26 --multi-dex --output="$OUT/dex" "$OUT/app.jar" "$OUT/stdlib.jar"

echo "== package"
cp "$OUT/unsigned.apk" "$OUT/with-dex.apk"
(cd "$OUT/dex" && zip -q -j ../with-dex.apk classes*.dex)
zipalign -f -p 4 "$OUT/with-dex.apk" "$OUT/aligned.apk"
KS="${KEYSTORE:-signing/debug.keystore}"; mkdir -p "$(dirname "$KS")"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -storepass android -keypass android -alias apHunter \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=AP Hunter Debug" >/dev/null 2>&1
fi
apksigner sign --ks "$KS" --ks-pass pass:android --key-pass pass:android --ks-key-alias apHunter \
  --out "$OUT/ap-hunter.apk" "$OUT/aligned.apk"
apksigner verify "$OUT/ap-hunter.apk"
ls -la "$OUT/ap-hunter.apk"
