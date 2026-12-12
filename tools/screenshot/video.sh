#!/usr/bin/env bash
# Renders a ShotTest frame test to an mp4 (sample data, not a recording from the tablet).
# Usage: tools/screenshot/video.sh <test-method> <env-var> <frames-dir-name> [out.mp4]    (needs ffmpeg)
#   e.g. tools/screenshot/video.sh transitionVideoFrames TRANSITION_VIDEO transition out.mp4
# The test must write m0000.png, m0001.png ... to <shot.dir>/<frames-dir-name> and skip itself unless <env-var>=1.
# Do not run it at the same time as build.sh or run.sh (all write to out/ and target/).
set -euo pipefail
cd "$(dirname "$0")/../.."
TEST="${1:?test method name}"; VAR="${2:?env var that enables the test}"; DIR="${3:?frames dir name}"
OUT="${4:-tools/screenshot/target/shots/$DIR.mp4}"
FR="tools/screenshot/target/shots/$DIR"
rm -rf "$FR"
# run.sh ends with an ls of PNGs and a video-only run has none: the frames decide.
env "$VAR=1" SHOT_TEST="ShotTest#$TEST" bash tools/screenshot/run.sh >/dev/null || [ -f "$FR/m0000.png" ]
ffmpeg -y -loglevel error -framerate 25 -i "$FR/m%04d.png" -c:v libx264 -pix_fmt yuv420p -crf 20 "$OUT"
echo "$OUT"
