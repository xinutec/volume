#!/usr/bin/env bash
# Find the phone's adb listener after a reboot.
#
# `adb tcpip 5555` does not survive a reboot; wireless debugging picks a random port
# each boot and only opens it on WiFi. The VPN carries it once open, so this scans the
# VPN address.
#
# With the phone in hand, Settings > Developer options > Wireless debugging shows the
# port faster.
set -euo pipefail

HOST="${1:-10.100.0.12}"
LO="${2:-1024}"
HI="${3:-65535}"
CHUNK=1000

for start in $(seq "$LO" "$CHUNK" "$HI"); do
  end=$((start + CHUNK - 1))
  [ "$end" -gt "$HI" ] && end=$HI
  for p in $(seq "$start" "$end"); do
    (nc -z -G 1 -w 1 "$HOST" "$p" 2>/dev/null && echo "$p") &
  done
    # `|| true` is required: `wait` returns the last child's status, a closed port's `nc`
    # fails, and under `set -e` the scan would abort and report no listener.
  wait || true
done | sort -n
