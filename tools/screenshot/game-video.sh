#!/usr/bin/env bash
# Falquarium video with its sound (sample game, a Robolectric render, not a recording from the tablet).
# Usage: tools/screenshot/game-video.sh [out.mp4]    (needs ffmpeg)
set -euo pipefail
cd "$(dirname "$0")/../.."
OUT="${1:-tools/screenshot/target/shots/game.mp4}"
FR="tools/screenshot/target/shots/game"
SILENT="$(mktemp --suffix=.mp4)"
tools/screenshot/video.sh gameVideoFrames GAME_VIDEO game "$SILENT" >/dev/null
ffmpeg -y -loglevel error -i "$SILENT" -i "$FR/sound.wav" -c:v copy -c:a aac -b:a 128k -shortest "$OUT"
rm -f "$SILENT"
echo "$OUT"
