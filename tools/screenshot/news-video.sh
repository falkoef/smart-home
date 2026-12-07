#!/usr/bin/env bash
# A short mp4 (14 s, 3 headlines changing) of the screen saver with the news line, rendered with sample data.
# Usage: tools/screenshot/news-video.sh [out.mp4]    (needs ffmpeg)
set -euo pipefail
cd "$(dirname "$0")/../.."
OUT="${1:-tools/screenshot/target/shots/news_transition.mp4}"
NEWS_VIDEO=1 SHOT_TEST='ShotTest#newsVideoFrames' bash tools/screenshot/run.sh >/dev/null
ffmpeg -y -loglevel error -framerate 25 -i tools/screenshot/target/shots/video/f%04d.png -vf "scale=1280:692" -c:v libx264 -pix_fmt yuv420p -crf 20 "$OUT"
echo "$OUT"
