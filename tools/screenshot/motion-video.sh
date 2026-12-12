#!/usr/bin/env bash
# A short mp4 of the clock digits rolling (dashboard and screen saver) and the 8 ways out of the screen saver, rendered with sample data.
# Usage: tools/screenshot/motion-video.sh [out.mp4]    (needs ffmpeg)
set -euo pipefail
cd "$(dirname "$0")/../.."
OUT="${1:-tools/screenshot/target/shots/motion.mp4}"
MOTION_VIDEO=1 SHOT_TEST='ShotTest#motionVideoFrames' bash tools/screenshot/run.sh >/dev/null
ffmpeg -y -loglevel error -framerate 25 -i tools/screenshot/target/shots/motion/m%04d.png -c:v libx264 -pix_fmt yuv420p -crf 20 "$OUT"
echo "$OUT"
