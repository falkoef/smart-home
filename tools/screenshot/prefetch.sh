#!/usr/bin/env bash
# Prepares everything the screenshot run needs: the app resources (R.java), the two Robolectric android-all jars
# (cached in ~/.cache/smarthome-shots), the two androidx.test jars and the Robolectric test_config. Idempotent: with a
# warm cache it only redoes the (fast) resource step. run.sh calls it; a cloud environment's setup script can call it
# once with PREFETCH_WARM=1 to also warm ~/.m2 (Maven plugins, surefire provider) with one cheap test.
# Usage: tools/screenshot/prefetch.sh        Needs: ANDROID_HOME, java 17+, mvn, curl.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
: "${ANDROID_HOME:?set ANDROID_HOME}"
CACHE="${SHOT_CACHE:-$HOME/.cache/smarthome-shots}"
mkdir -p "$CACHE" "$HERE/target"

# 1. Current resources + R.java (the same steps as build.sh, without dex/sign).
BT="$ANDROID_HOME/build-tools/$(ls "$ANDROID_HOME/build-tools" | sort -V | tail -1)"
AJ="$ANDROID_HOME/platforms/android-34/android.jar"
cd "$ROOT"
rm -rf out/gen out/res.zip out/base.apk && mkdir -p out/gen
"$BT/aapt2" compile --dir res -o out/res.zip
"$BT/aapt2" link -o out/base.apk -I "$AJ" --manifest AndroidManifest.xml out/res.zip --java out/gen \
  --min-sdk-version 24 --target-sdk-version 34

# 2. Robolectric's Android 14 jar. Maven Central rate-limits sometimes: retry, then fall back to a mirror. Not committed (150 MB).
JAR=android-all-instrumented-14-robolectric-10818077-i7.jar
P=org/robolectric/android-all-instrumented/14-robolectric-10818077-i7/$JAR
if [ ! -f "$CACHE/$JAR" ]; then
  for base in https://maven-central.storage-download.googleapis.com/maven2 https://repo.maven.apache.org/maven2 https://repo1.maven.org/maven2; do
    curl -fsSL --retry 4 --retry-delay 5 --retry-all-errors -o "$CACHE/$JAR.part" "$base/$P" && mv "$CACHE/$JAR.part" "$CACHE/$JAR" && break
  done
  [ -f "$CACHE/$JAR" ] || { echo "could not download $JAR" >&2; exit 1; }
fi
# The sdk-35 jar is what Robolectric asks for when the app's target SDK is newer than it knows; same download.
JAR15=android-all-instrumented-15-robolectric-12650502-i7.jar
P15=org/robolectric/android-all-instrumented/15-robolectric-12650502-i7/$JAR15
if [ ! -f "$CACHE/$JAR15" ]; then
  for base in https://maven-central.storage-download.googleapis.com/maven2 https://repo.maven.apache.org/maven2 https://repo1.maven.org/maven2; do
    curl -fsSL --retry 4 --retry-delay 5 --retry-all-errors -o "$CACHE/$JAR15.part" "$base/$P15" && mv "$CACHE/$JAR15.part" "$CACHE/$JAR15" && break
  done
  [ -f "$CACHE/$JAR15" ] || { echo "could not download $JAR15" >&2; exit 1; }
fi

# 3. Two androidx.test jars that Maven only offers as .aar: unpack their classes.jar.
for spec in "monitor|androidx/test/monitor/1.7.2/monitor-1.7.2.aar" "idling|androidx/test/espresso/espresso-idling-resource/3.6.1/espresso-idling-resource-3.6.1.aar"; do
  n="${spec%%|*}"; u="${spec#*|}"
  if [ ! -f "$HERE/target/aar/$n/classes.jar" ]; then
    mkdir -p "$HERE/target/aar/$n"
    curl -fsSL --retry 3 -o "$HERE/target/aar/$n.aar" "https://dl.google.com/dl/android/maven2/$u"
    unzip -qo "$HERE/target/aar/$n.aar" classes.jar -d "$HERE/target/aar/$n"
  fi
done

# 4. Where Robolectric finds the app's resources.
mkdir -p "$HERE/src/test/resources/com/android/tools"
cat > "$HERE/src/test/resources/com/android/tools/test_config.properties" <<EOT
android_merged_manifest=$ROOT/AndroidManifest.xml
android_resource_apk=$ROOT/out/base.apk
android_custom_package=com.elchanan.smarthome
EOT


# 5. Optional (PREFETCH_WARM=1): one cheap test, so Maven's plugins and the surefire provider are downloaded now.
# Retries, because Maven Central sometimes answers 429.
if [ "${PREFETCH_WARM:-}" = 1 ]; then
  WARM_OUT="$(mktemp -d)"
  for i in 1 2 3; do
    (cd "$HERE" && SHOT_DEPS="$CACHE" SHOT_OUT="$WARM_OUT" mvn -q test -Dtest='ShotTest#tablet8') && break
    echo "warm-up attempt $i failed, retrying" >&2; sleep 20
  done
  # for test/run.sh as well
  JSON="${JSON_JAR:-/tmp/json-java.jar}"
  [ -f "$JSON" ] || { curl -fsSL --retry 3 --retry-all-errors -o "$JSON.part" https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar && mv "$JSON.part" "$JSON"; } || true
fi
