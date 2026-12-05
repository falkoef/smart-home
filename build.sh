#!/usr/bin/env bash
# Builds SmartHome.apk with the plain Android SDK command-line tools (no Gradle).
# Required: ANDROID_HOME (build-tools 35.0.0+, platforms/android-34)
# Optional: VERSION_CODE (default 1), VERSION_NAME (default 0.1.<code>),
#           KEYSTORE / KS_PASS / KEY_ALIAS / KEY_PASS (default: the committed debug.keystore),
#           BUILD_TOOLS_VERSION (default: newest installed)
set -e
cd "$(dirname "$0")"
: "${ANDROID_HOME:?set ANDROID_HOME}"
VERSION_CODE="${VERSION_CODE:-1}"
VERSION_NAME="${VERSION_NAME:-0.1.$VERSION_CODE}"
# The debug key is intentionally public: it only lets new builds install over old ones.
KEYSTORE="${KEYSTORE:-debug.keystore}"; KS_PASS="${KS_PASS:-android}"
KEY_ALIAS="${KEY_ALIAS:-androiddebugkey}"; KEY_PASS="${KEY_PASS:-$KS_PASS}"
KEYSTORE="$(cd "$(dirname "$KEYSTORE")" && pwd)/$(basename "$KEYSTORE")"
export KS_PASS KEY_PASS
BTV="${BUILD_TOOLS_VERSION:-$(ls "$ANDROID_HOME/build-tools" | sort -V | tail -1)}"
BT="$ANDROID_HOME/build-tools/$BTV"; AJ="$ANDROID_HOME/platforms/android-34/android.jar"

rm -rf out && mkdir -p out/gen out/classes out/dex
"$BT/aapt2" compile --dir res -o out/res.zip
"$BT/aapt2" link -o out/base.apk -I "$AJ" --manifest AndroidManifest.xml out/res.zip --java out/gen \
  --min-sdk-version 24 --target-sdk-version 34 --version-code "$VERSION_CODE" --version-name "$VERSION_NAME"
javac -nowarn -Xlint:-options -source 8 -target 8 -bootclasspath "$AJ" -classpath "$BT/core-lambda-stubs.jar" \
  -encoding UTF-8 -d out/classes $(find src out/gen -name '*.java')
"$BT/d8" --release --min-api 24 --lib "$AJ" --output out/dex $(find out/classes -name '*.class')
cd out && cp base.apk unsigned.apk && (cd dex && zip -q ../unsigned.apk classes*.dex)
"$BT/zipalign" -f -p 4 unsigned.apk aligned.apk
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" --ks-pass env:KS_PASS --key-pass env:KEY_PASS \
  --out SmartHome.apk aligned.apk
"$BT/apksigner" verify SmartHome.apk && echo "Built: $(pwd)/SmartHome.apk ($VERSION_NAME / $VERSION_CODE)"
