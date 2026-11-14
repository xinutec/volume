#!/usr/bin/env bash
# Screenshot just the Volume app, in its half of a split screen.
#
# Volume sits above the agent console, which keeps the screen awake; the split is how
# hardware work avoids unlocking. `am force-stop` and `am start` break the split (`am
# start` recreates the task fullscreen; see `deploy.sh`), so use `./deploy.sh` to reload
# and this script to capture. It launches nothing and does not read the semantics tree
# (`uiautomator dump` returns the focused half, usually the other one). It asks the
# window manager for the app's window and crops to it, so any split ratio works.
#
# Usage: scripts/shot.sh [out.png]
set -euo pipefail

readonly OUT=${1:-/tmp/volume-shot.png}
readonly ACTIVITY=org.xinutec.volume/org.xinutec.volume.VolumeActivity

# The window's own frame. `dumpsys` is read into a variable first: piping into an
# early-exiting `awk`/`head` gets SIGPIPE, which `pipefail` makes fail intermittently.
windows=$(adb shell dumpsys window windows | tr -d '\r')
frame=$(
    awk -v a="$ACTIVITY" '$0 ~ "Window #.*" a {f=1} f && /Frames:/ {print; exit}' <<<"$windows" |
        grep -oE 'frame=\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]'
)
if [[ -z $frame ]]; then
    echo "no window for $ACTIVITY — is it on screen?" >&2
    exit 1
fi
nums=$(echo "$frame" | grep -oE '[0-9]+')
read -r x0 y0 x1 y1 <<<"$(echo "$nums" | paste -sd' ' -)"
w=$((x1 - x0))
h=$((y1 - y0))

adb exec-out screencap -p > "$OUT"
# Not `sips`: its crop offset is measured from the centre. ImageMagick's +x+y is from
# the top left.
nix shell nixpkgs#imagemagick --command \
    magick "$OUT" -crop "${w}x${h}+${x0}+${y0}" +repage "$OUT"

echo "$OUT (${w}x${h} at +${x0}+${y0})"
