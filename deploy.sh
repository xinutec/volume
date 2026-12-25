#!/usr/bin/env bash
# Build the app and install it on the Pixel 11.
#
#   nix develop ~/Code/recall#android --command ./deploy.sh
#
# Run inside that devshell, so adb is the SDK's ($ANDROID_HOME/platform-tools/adb).
#
# Device selection takes two steps. The address brings the transport up over the VPN
# (`adb connect`; the phone listens on 5555, set once with `adb tcpip 5555`); the VPN
# address is stable, the LAN lease is not. The model then picks the target, because other
# phones are often connected too and the Pixel 11 can appear on two transports (VPN and
# mdns).
#
# Overridable: VOLUME_ADDR, VOLUME_MODEL.
set -euo pipefail
cd "$(dirname "$0")"

PKG=org.xinutec.volume
ADDR="${VOLUME_ADDR:-10.100.0.19}"
MODEL="${VOLUME_MODEL:-Pixel_11}"
ADB="$ANDROID_HOME/platform-tools/adb"

# Connect only if the phone is not already attached: a second transport for the same
# phone (e.g. also on the LAN) makes every plain `adb` fail with "more than one device".
find_serial() {
  "$ADB" devices -l | awk -v m="model:$MODEL" '$0 ~ m && $2 == "device" { print $1; exit }'
}
serial=$(find_serial)
if [ -z "$serial" ]; then
  "$ADB" connect "$ADDR:5555" >/dev/null 2>&1 || true
  serial=$(find_serial)
fi
if [ -z "$serial" ]; then
  echo "no adb device with model:$MODEL — connected devices:" >&2
  "$ADB" devices -l >&2
  exit 1
fi

echo "building..."
./gradlew --console=plain -q :app:assembleDebug
APK="$PWD/app/build/outputs/apk/debug/app-debug.apk"

echo "=== $serial (model:$MODEL) ==="
"$ADB" -s "$serial" install -r "$APK"
# Pre-granted because the probe runs headless and never shows a permission dialog.
# CONNECT opens sockets to bonded devices; SCAN finds the rotating LE address of a GATT
# control channel.
"$ADB" -s "$serial" shell pm grant "$PKG" android.permission.BLUETOOTH_CONNECT
"$ADB" -s "$serial" shell pm grant "$PKG" android.permission.BLUETOOTH_SCAN
# dev-lint: android-deploy allow=launch,fresh-launch — waived deliberately, not because the rule is
# noise; the block below says why
#
# The rule guards against the old build staying on screen after a deploy. Here
# `install -r` kills the running process, so whatever comes back is the new build.
#
# No `am start` by default, and never `-S`: the phone keeps Volume in a split screen
# with the agent console, and `am start` recreates the task fullscreen, breaking the
# split. After `install -r` the system relaunches the activity in place, in its half.
#
# Pass --start when the app needs foregrounding, accepting the cost to the split.
if [[ ${1:-} == --start ]]; then
    "$ADB" -s "$serial" shell am start -n "$PKG/.VolumeActivity" >/dev/null
    echo "installed and FOREGROUNDED on $serial (this drops the split screen)"
else
    echo "installed on $serial — it relaunches in place; --start to foreground it"
fi
