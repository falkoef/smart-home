#!/usr/bin/env bash
# A short mp4 of the page-change animations (dashboard <-> settings <-> a settings page, calendar, school menu), rendered with sample data.
# Usage: tools/screenshot/transition-video.sh [out.mp4]    (needs ffmpeg)
exec "$(dirname "$0")/video.sh" transitionVideoFrames TRANSITION_VIDEO transition "$@"
