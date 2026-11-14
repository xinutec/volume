#!/usr/bin/env bash
# One cold BMAP read, with both clocks recorded.
#
# Whether a Bose answers a block-01 read in a fresh session depends on time since the
# phone booted and time since the headset reconnected, so both are recorded before
# anything is sent.
#
# The clocks come from `dumpsys bluetooth_manager`'s aclStateChangeCallback /
# encryptionChangeCallback history, a shared rotating buffer that ages out. A blank
# means the log forgot, not that it never reconnected, hence three sources and an
# explicit MISSING marker.
#
# Usage: cold-read.sh <mac> [suffix-for-dumpsys]
# dumpsys redacts the leading address bytes, so it is grepped by suffix.
set -euo pipefail
cd "$(dirname "$0")/.."

MAC="${1:?mac}"
SUFFIX="${2:-${MAC: -5}}"
SPP=00001101-0000-1000-8000-00805f9b34fb
found=0

# The same device selector as probe.sh, so the clocks and the read come from the same
# phone: after a reboot a dead `HOST:5555` entry can linger beside the new port.
ADB=(adb)
[ -z "${VOLUME_ADB_DEVICE:-}" ] || ADB=(adb -s "$VOLUME_ADB_DEVICE")

clock() {
  local label="$1" pattern="$2" v
  v=$("${ADB[@]}" shell "dumpsys bluetooth_manager | grep -i '$SUFFIX' | grep -F -e '$pattern' | tail -1" \
      | tr -d '\r' | sed 's/^ *//')
  if [ -z "$v" ]; then
    printf '  %-14s ⚠ MISSING (log rotated — NOT evidence of no reconnect)\n' "$label"
  else
    printf '  %-14s %s\n' "$label" "$v"
    found=$((found + 1))
  fi
}

echo "=== clocks, read BEFORE the probe ==="
printf '  %-14s %s s\n' "boot age" "$("${ADB[@]}" shell 'cut -d. -f1 /proc/uptime' | tr -d '\r')"
printf '  %-14s %s\n' "phone now" "$("${ADB[@]}" shell "date '+%m-%d %H:%M:%S'" | tr -d '\r')"
clock "profile up" "STATE_CONNECTING -> STATE_CONNECTED"
clock "acl up"     "aclStateChangeCallback: State:Connected"
clock "encrypted"  "encryptionChangeCallback"
if [ "$found" -eq 0 ]; then
  echo
  echo "⛔ NO reconnect clock survived. The reading below lands on ONE axis only,"
  echo "   which is the defect that wasted 2026-08-29. Record it as unplaceable."
fi

echo
echo "=== the read: block 01 fn 06 GET — NOT block 00, which would cure it ==="
# Widens only the host's log window. The app-side wait stays at its 3000 ms default so
# the result is comparable with earlier rows.
#
# Read the verdict, not the echo:
#   `no exchange`                      -> connect failed; the reading is invalid
#   `connected`, then nothing received -> silent
#   `connected`, then N bytes          -> answered
SEND_WAIT=30 ./probe.sh raw "$MAC" "$SPP" 01060100
