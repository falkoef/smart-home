#!/usr/bin/env bash
# One command for the pre-push checks: the pure-logic tests and the APK build (in parallel), then the screenshots.
# Usage: tools/check.sh [output-dir]
#        SHOT_TEST='ShotTest#saverHanukkah*' tools/check.sh   screenshots of the matching tests only
#        NO_SHOTS=1 tools/check.sh                            skip the screenshots (logic-only change)
# Not in parallel with the screenshots: build.sh and run.sh both write out/.
set -uo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?set ANDROID_HOME}"
T="$(mktemp -d)"
bash test/run.sh >"$T/test.log" 2>&1 & TP=$!
bash build.sh >"$T/build.log" 2>&1; BR=$?
wait $TP; TR=$?
grep -E "^(FAIL|ALL PASSED|[0-9]+ FAILED)" "$T/test.log" || tail -5 "$T/test.log"
tail -1 "$T/build.log"
if [ $TR -ne 0 ] || [ $BR -ne 0 ]; then echo "check failed: tests=$TR build=$BR (logs in $T)" >&2; exit 1; fi
[ "${NO_SHOTS:-}" = 1 ] || bash tools/screenshot/run.sh "$@"
