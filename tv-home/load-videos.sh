#!/bin/bash
# Puts every live wallpaper on a TV as 4K HEVC (macOS only).
#
# Pexels serves 4K60 clips as H.264, which this TV's decoder only manages at about 40 fps.
# The same clip re-encoded as HEVC plays at a true 60 fps, so this downloads each clip,
# converts it on the Mac with avconvert, and pushes it where the app looks for it. The app
# then skips its own download.
#
#   bash load-videos.sh 192.168.0.104:5555 [clip-id ...]
set -e
TV=${1:?usage: load-videos.sh <tv-ip:port> [clip-id ...]}
shift || true
HERE=$(cd "$(dirname "$0")" && pwd)
WORK=${WORK:-$HOME/Library/Caches/tv-home-videos}
DEST=/sdcard/Android/data/com.custom.home/files/videos
mkdir -p "$WORK"
command -v avconvert >/dev/null || { echo "avconvert not found (it comes with macOS)"; exit 1; }
adb connect "$TV" >/dev/null || true
adb -s "$TV" shell mkdir -p "$DEST"

python3 -I -c '
import json, sys
want = set(sys.argv[2:])
for c in json.load(open(sys.argv[1])):
    if not want or c["id"] in want:
        print(c["id"], c["url4k"])
' "$HERE/assets/videos.json" "$@" | while read -r id url; do
  if adb -s "$TV" shell "[ -s $DEST/$id-4k.mp4 ]" </dev/null; then echo "$id: already on the TV"; continue; fi
  src="$WORK/$id-src.mp4"; out="$WORK/$id-4k.mp4"
  [ -s "$src" ] || { echo "$id: downloading"; curl -sfL -o "$src" "$url"; }
  [ -s "$out" ] || { echo "$id: converting to HEVC"; avconvert --source "$src" --preset PresetHEVC3840x2160 --output "$out" --replace >/dev/null; }
  echo "$id: pushing"
  adb -s "$TV" push "$out" "$DEST/$id-4k.part" </dev/null >/dev/null
  adb -s "$TV" shell mv "$DEST/$id-4k.part" "$DEST/$id-4k.mp4" </dev/null
done
echo "Done."
