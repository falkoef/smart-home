#!/usr/bin/env bash
# Renders the main screen to PNG files (tablet8.png, phone.png) with sample data.
# Usage: tools/screenshot/run.sh [output-dir]      (default: tools/screenshot/target/shots)
#        SHOT_TEST='ShotTest#saverHanukkah*' tools/screenshot/run.sh   only the tests that match (mvn -Dtest syntax)
# Needs: ANDROID_HOME (same as build.sh), java 17+, mvn, curl. First run downloads about 200 MB (cached in ~/.cache/smarthome-shots).
# Old PNGs stay in the output folder: a filtered run leaves earlier files next to the new ones.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
: "${ANDROID_HOME:?set ANDROID_HOME}"
OUT="$(mkdir -p "${1:-$HERE/target/shots}" && cd "${1:-$HERE/target/shots}" && pwd)"
CACHE="${SHOT_CACHE:-$HOME/.cache/smarthome-shots}"
bash "$HERE/prefetch.sh"

cd "$HERE"
# Maven Central answers 429 now and then: retry only for that (the downloads are cached, so a retry is cheap).
LOG="$(mktemp)"
for i in 1 2 3; do
  if SHOT_DEPS="$CACHE" SHOT_OUT="$OUT" mvn -q test ${SHOT_TEST:+-Dtest="$SHOT_TEST"} 2>&1 | tee "$LOG"; [ "${PIPESTATUS[0]}" = 0 ]; then break; fi
  if [ "$i" = 3 ] || ! grep -q "Could not transfer\|status code: 429" "$LOG"; then exit 1; fi
  echo "Maven download failed (attempt $i), retrying in 20 s" >&2; sleep 20
done
echo "Screenshots: $OUT"
ls "$OUT"/*.png
