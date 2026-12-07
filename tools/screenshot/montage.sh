#!/usr/bin/env bash
# Stacks a crop of several screenshots into one PNG, to look at many at once (e.g. the top strip of every holiday).
# Usage: tools/screenshot/montage.sh OUT.png [-c x,y,w,h] FILE.png...
# Default crop: the top strip of a tablet shot (380,0,1160,120). Needs python3 with Pillow.
set -euo pipefail
OUT="$1"; shift
CROP=380,0,1160,120
if [ "${1:-}" = "-c" ]; then CROP="$2"; shift 2; fi
python3 -I - "$OUT" "$CROP" "$@" <<'PY'
import sys
from PIL import Image
out, crop, files = sys.argv[1], [int(v) for v in sys.argv[2].split(",")], sys.argv[3:]
x, y, w, h = crop
m = Image.new("RGB", (w, h * len(files)))
for i, f in enumerate(files):
    m.paste(Image.open(f).crop((x, y, x + w, y + h)), (0, i * h))
m.save(out)
print(out)
PY
