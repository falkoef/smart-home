#!/usr/bin/env bash
# A short mp4 of the page-change animations (dashboard <-> settings <-> a settings page, calendar, school menu), rendered with sample data.
# Usage: tools/screenshot/transition-video.sh [out.mp4]    (needs ffmpeg)
set -euo pipefail
cd "$(dirname "$0")/../.."
OUT="${1:-tools/screenshot/target/shots/transitions.mp4}"
rm -rf tools/screenshot/target/shots/transition
# run.sh ends with an ls of PNGs, and a video-only run has none: the frames decide.
TRANSITION_VIDEO=1 SHOT_TEST='ShotTest#transitionVideoFrames' bash tools/screenshot/run.sh >/dev/null || [ -f tools/screenshot/target/shots/transition/m0000.png ]
ffmpeg -y -loglevel error -framerate 25 -i tools/screenshot/target/shots/transition/m%04d.png -c:v libx264 -pix_fmt yuv420p -crf 20 "$OUT"
echo "$OUT"
