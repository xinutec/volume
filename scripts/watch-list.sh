#!/usr/bin/env bash
# Watch Volume's list react to headphones connecting and disconnecting.
#
# Measures whether the screen follows the radio without a touch, which is a timing
# question: the A2DP and headset proxies update after the ACL link comes up. It samples
# what the radio says is connected and what the app shows, on one clock, and prints a
# line when either changes; the order and gap between them are the measurement.
#
# Reads the semantics tree (does a card exist), not pixels.
#
# Usage: scripts/watch-list.sh [seconds]   (default 180)
set -euo pipefail

readonly DEADLINE=${1:-180}
readonly PKG=org.xinutec.volume

# Always bounded.
readonly START=$SECONDS

focus() {
    adb shell dumpsys window 2>/dev/null | grep mCurrentFocus | sed -n 1p | tr -d '\r'
}

# What the radio says: the per-profile connected counts, on one line.
radio() {
    adb shell dumpsys bluetooth_manager 2>/dev/null |
        grep -E 'Connected count' | tr -d '\r' | tr -s ' ' | paste -sd' ' -
}

# What the app shows: Compose's semantics tree, text nodes only.
screen() {
    adb exec-out uiautomator dump /dev/tty 2>/dev/null |
        tr '<' '\n' | grep -o 'text="[^"]*"' | grep -v 'text=""' |
        sed 's/^text="//; s/"$//' | paste -sd' | ' -
}

if ! focus | grep "$PKG" >/dev/null; then
    echo "⚠ $PKG is not focused — a backgrounded app does not update, so this"
    echo "  would measure the wrong thing. Foreground it first:"
    echo "  adb shell am start -n $PKG/.VolumeActivity"
    focus
    exit 1
fi

echo "watching for ${DEADLINE}s — connect or disconnect a pair now"
echo

last_radio=""
last_screen=""
while ((SECONDS - START < DEADLINE)); do
    t=$((SECONDS - START))
    r=$(radio) || true
    s=$(screen) || true
    if [[ $r != "$last_radio" ]]; then
        printf '[%3ds] RADIO  %s\n' "$t" "$r"
        last_radio=$r
    fi
    if [[ $s != "$last_screen" ]]; then
        printf '[%3ds] SCREEN %s\n' "$t" "$s"
        last_screen=$s
    fi
done

echo
echo "--- what the stack logged (connection transitions only):"
adb shell dumpsys bluetooth_manager 2>/dev/null |
    grep -E 'connection state changed' | tail -20 | tr -d '\r'
