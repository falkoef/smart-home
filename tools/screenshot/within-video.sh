#!/usr/bin/env bash
# A short mp4 of the moves inside the calendar (days, week/month views) and the school menu (days), rendered with sample data.
# Usage: tools/screenshot/within-video.sh [out.mp4]    (needs ffmpeg)
exec "$(dirname "$0")/video.sh" withinVideoFrames WITHIN_VIDEO within "$@"
