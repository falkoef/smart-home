#!/usr/bin/env python3
"""Generates res/drawable/ic_*.xml (stroke-only vector drawables, 24x24) and a preview sheet.
Icons are tinted in code, so the stroke colour here is just a placeholder."""
import os, sys, html

ICONS = {
 "bulb":    "M9 18h6 M10 21h4 M12 3a6 6 0 0 0-3.5 10.9c.6.5 1 1.2 1 2.1h5c0-.9.4-1.6 1-2.1A6 6 0 0 0 12 3z",
 "ceiling": "M12 3v4 M4 16a8 8 0 0 1 16 0z M9 20h6",
 "lamp":    "M8 4h8l2 7H6z M12 11v9 M8 20h8",
 "switch":  "M7 3h10a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z M10 8h4v8h-4z",
 "bed":     "M3 6v13 M3 16h18 M21 19v-6a3 3 0 0 0-3-3h-7v6",
 "plug":    "M9 3v5 M15 3v5 M6 8h12v3a6 6 0 0 1-12 0z M12 17v4",
 "clock":   "M12 3a9 9 0 1 0 .01 0z M12 7v5l3 2",
 "heater":  "M8 3c-1 2 1 3 0 5s1 3 0 5 M12 3c-1 2 1 3 0 5s1 3 0 5 M16 3c-1 2 1 3 0 5s1 3 0 5 M5 17h14 M7 17v3 M17 17v3",
 "fan":     "M12 12m-1.5 0a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0-3 0 M12 10.5C12 6 14 3 16 3c2 0 2 3-.5 5.5 M13.5 12c4.5 0 7.5 2 7.5 4s-3 2-5.5-.5 M12 13.5C12 18 10 21 8 21c-2 0-2-3 .5-5.5 M10.5 12C6 12 3 10 3 8s3-2 5.5.5",
 "ac":      "M3 5h18v8H3z M7 9h10 M7 17l-1 3 M12 17v3 M17 17l1 3",
 "curtain": "M3 4h18 M6 4c0 6-1 10-2 16 M6 4c1 6 2 10 3 16 M18 4c0 6 1 10 2 16 M18 4c-1 6-2 10-3 16",
 "tv":      "M3 5h18v12H3z M8 21h8 M12 17v4",
 "door":    "M6 21V4h12v17 M4 21h16 M14 12h.01",
 "lock":    "M6 11h12v9H6z M8 11V8a4 4 0 0 1 8 0v3",
 "camera":  "M3 7h12v10H3z M15 11l6-3v8l-6-3",
 "sensor":  "M10 14V5a2 2 0 0 1 4 0v9a4 4 0 1 1-4 0z M12 9v6",
 "power":   "M12 3v8 M6.3 6.3a8 8 0 1 0 11.4 0",
 "water":   "M12 3c4 5 6 8 6 11a6 6 0 0 1-12 0c0-3 2-6 6-11z",
 "sofa":    "M5 11V8a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2v3 M3 13a2 2 0 0 1 4 0v2h10v-2a2 2 0 0 1 4 0v5H3z M6 18v2 M18 18v2",
 "kitchen": "M5 10h14v8a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2z M3 10h18 M9 6c0-1 1-1 1-2 M14 6c0-1 1-1 1-2",
 "bath":    "M4 12h16v3a4 4 0 0 1-4 4H8a4 4 0 0 1-4-4z M6 12V6a2 2 0 0 1 4 0 M7 19l-1 2 M17 19l1 2",
 "plant":   "M12 21v-8 M12 13c-4 0-6-3-6-7 4 0 6 3 6 7z M12 15c3 0 5-2 5-5-3 0-5 2-5 5z",
 "sun":     "M12 8a4 4 0 1 0 .01 0z M12 2v2 M12 20v2 M2 12h2 M20 12h2 M5 5l1.5 1.5 M17.5 17.5L19 19 M5 19l1.5-1.5 M17.5 6.5L19 5",
 "moon":    "M20 14.5A8 8 0 1 1 9.5 4 6.5 6.5 0 0 0 20 14.5z",
 "generic": "M7 7h10v10H7z M10 3v4 M14 3v4 M10 17v4 M14 17v4 M3 10h4 M3 14h4 M17 10h4 M17 14h4",
 "family":  "M8.5 6a2.5 2.5 0 1 0 .01 0z M17 8a2 2 0 1 0 .01 0z M3 20v-3a3 3 0 0 1 3-3h5a3 3 0 0 1 3 3v3z M15.5 13.5h2.5a3 3 0 0 1 3 3V20h-4",
 "list":    "M9 6h12 M9 12h12 M9 18h12 M4 6h.01 M4 12h.01 M4 18h.01",
 "gear":    "M12 15.5a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7z M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z",
 # weather
 "w_cloud": "M7 18a4 4 0 0 1-.5-8 5.5 5.5 0 0 1 10.6-1A4.5 4.5 0 0 1 17 18z",
 "w_rain":  "M7 15a4 4 0 0 1-.5-8 5.5 5.5 0 0 1 10.6-1A4.5 4.5 0 0 1 17 15z M8 18l-1 3 M12 18l-1 3 M16 18l-1 3",
 "w_snow":  "M7 15a4 4 0 0 1-.5-8 5.5 5.5 0 0 1 10.6-1A4.5 4.5 0 0 1 17 15z M8 19h.01 M12 21h.01 M16 19h.01 M12 18h.01",
 "w_bolt":  "M7 14a4 4 0 0 1-.5-7 5.5 5.5 0 0 1 10.6-1A4.5 4.5 0 0 1 17 14 M12 12l-2 4h3l-1 5",
 "w_fog":   "M4 8h16 M6 12h12 M4 16h16 M7 20h10",
 # small UI glyphs
 "chev_l":  "M15 5l-7 7 7 7",
 "chev_r":  "M9 5l7 7-7 7",
 "back":    "M10 5l-7 7 7 7 M3 12h18",
 "check":   "M5 12l5 5 9-10",
 "drop":    "M12 3c4 5 6 8 6 11a6 6 0 0 1-12 0c0-3 2-6 6-11z",
 "eye":     "M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z M12 9a3 3 0 1 0 .01 0z",
 "eye_off": "M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z M12 9a3 3 0 1 0 .01 0z M4 4l16 16",
 "play":    "M7 4.5v15l12-7.5z",
 "wind":    "M3 8h11a3 3 0 1 0-3-3 M3 12h16a3 3 0 1 1-3 3 M3 16h7",
 "snowflake": "M12 2v20 M3.3 7l17.4 10 M3.3 17l17.4-10 M9.5 3.5L12 6l2.5-2.5 M9.5 20.5L12 18l2.5 2.5 M3.2 10.3l3.3-.9-.9-3.3 M20.8 13.7l-3.3.9.9 3.3 M3.2 13.7l3.3.9-.9 3.3 M20.8 10.3l-3.3-.9.9-3.3",
}

def xml(path):
    return f'''<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp" android:height="24dp"
    android:viewportWidth="24" android:viewportHeight="24">
    <path android:pathData="{path}"
        android:strokeColor="#FFFFFFFF" android:strokeWidth="1.8"
        android:strokeLineCap="round" android:strokeLineJoin="round" />
</vector>
'''

out = sys.argv[1]
os.makedirs(out, exist_ok=True)
for name, p in ICONS.items():
    with open(os.path.join(out, f"ic_{name}.xml"), "w") as f:
        f.write(xml(p))
if len(sys.argv) > 2:
    cells = ""
    for i, (n, p) in enumerate(ICONS.items()):
        x, y = (i % 8) * 110, (i // 8) * 110
        cells += f'<g transform="translate({x+25},{y+10}) scale(2.5)"><path d="{html.escape(p)}" fill="none" stroke="#fff" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></g><text x="{x+55}" y="{y+95}" fill="#9cf" font-size="12" text-anchor="middle">{n}</text>'
    rows = (len(ICONS) + 7) // 8
    open(sys.argv[2], "w").write(f'<svg xmlns="http://www.w3.org/2000/svg" width="880" height="{rows*110}"><rect width="100%" height="100%" fill="#0b1b3a"/>{cells}</svg>')
