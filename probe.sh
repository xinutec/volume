#!/usr/bin/env bash
# Drives the RFCOMM/GATT probe from the terminal.
#
#   ./probe.sh install            build, install, grant BLUETOOTH_CONNECT
#   ./probe.sh list               bonded devices + the control channel each advertises
#   ./probe.sh send <mac> <uuid> <payload-hex> [type] [seq]
#   ./probe.sh raw  <mac> <uuid> <payload-hex>      bytes verbatim, no framing
#   ./probe.sh scan                                 what is advertising over LE
#   ./probe.sh gattmap <name>                       every GATT service + property
#   ./probe.sh gatt <name> <hex,hex> [service]      BLE: the JBL's control path
#   ./probe.sh anc  <device> [mode]                 read, or set, the ANC mode
#   ./probe.sh settings <device> [k=v ...]          EQ, multipoint, auto-off, button
#   ./probe.sh free               force-stop every vendor app holding a channel
#
#   --apply                       actually send. Without it, anything not recognised as a
#                                 read is printed and not sent (see Frames.reads).
#
# Ops run in ProbeService, not the activity, which can miss its intent. Set
# VOLUME_PROBE_ACTIVITY=1 to route to the activity and watch the run on the phone.
#
# Hearing safety: probe with reads. Never use a volume command as the test, and restore
# any level touched in the same step.
set -euo pipefail

PKG=org.xinutec.volume
ACT="$PKG/.MainActivity"
SVC="$PKG/.ProbeService"
# adb comes from the nix profile (~/.nix-profile/bin/adb); there is no Android SDK on
# this Mac, and ANDROID_HOME is unset outside the devshell.
ADB_BIN="${VOLUME_ADB:-adb}"

# The Pixel 11 over WireGuard, a fallback for when the phone is away from home (mDNS is
# link-local). At home the phone has a different (LAN) address.
FALLBACK=10.100.0.19:5555

# The attached device, or the fallback if none. Only lines whose second field is
# "device" count (not the header, `offline` or `unauthorized`). Two attached devices is
# an error: picking one could drive the wrong phone.
pick_device() {
  [ -z "${VOLUME_ADB_DEVICE:-}" ] || { printf '%s' "$VOLUME_ADB_DEVICE"; return; }
  local serial state found="" n=0
  while read -r serial state _; do
    [ "$state" = "device" ] || continue
    found="$serial"; n=$((n + 1))
  done < <("$ADB_BIN" devices 2>/dev/null)
  case "$n" in
    1) printf '%s' "$found" ;;
    0) "$ADB_BIN" connect "$FALLBACK" >/dev/null 2>&1 || true; printf '%s' "$FALLBACK" ;;
    *)
      echo "$n devices attached — say which with VOLUME_ADB_DEVICE=" >&2
      "$ADB_BIN" devices >&2
      exit 2
      ;;
  esac
}

# Dry run is the default for anything not recognised as a read; `--apply` sends. The
# app decides (`Frames.reads`, `Probes.dryRun`), so callers bypassing this script are
# covered too.
#
# Removed from "$@" before the subcommands read their arguments, so it can go anywhere
# on the line.
APPLY=""
_args=()
for _a in "$@"; do
  if [ "$_a" = "--apply" ]; then APPLY=1; else _args+=("$_a"); fi
done
set -- ${_args+"${_args[@]}"}

DEV="$(pick_device)"
ADB=("$ADB_BIN" -s "$DEV")
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

# The vendor apps hold the RFCOMM channel exclusively; while one runs, a connect
# failure says nothing about the protocol.
VENDOR_APPS=(com.sony.songpal.mdr com.bose.bosemusic com.bose.monet jbl.stc.com
             com.harman.ble.jbllink com.jlab.app)

# The id this invocation stamps on its op; the app prints it first, and check_ran looks
# for it.
RUN_ID=""

# Device-clock timestamp taken just before the op is sent, so the check reads this run's
# lines. The live logcat stream attaches after `am start` and can miss lines printed
# immediately (it once flagged fifteen healthy runs as skipped).
RUN_SINCE=""

# Prints what the app logged for this run only (-T reads from the tail).
watch_log() {
  local live="${TMPDIR:-/tmp}/probe-live.$$"
  "${ADB[@]}" logcat -T 1 -s volume-probe:I > >(tee "$live") &
  local pid=$!
  sleep "${1:-6}"
  kill "$pid" 2>/dev/null || true
  wait "$pid" 2>/dev/null || true
    # The live stream misses lines printed before logcat attached (a refusal, a bad
    # argument, `list`), so the window is re-read and anything missed is printed.
  local dump missed
  dump=$("${ADB[@]}" logcat -d -t "$RUN_SINCE" -s volume-probe:I 2>/dev/null || true)
    # `grep -vxF -f`, not `comm`: comm needs sorted input, which reorders the transcript.
  missed=$(grep -vxF -f "$live" <<<"$dump" 2>/dev/null || true)
  if [ -n "${missed//[[:space:]]/}" ]; then
    echo "--- printed before the log attached:"
    echo "$missed"
  fi
  rm -f "$live"
  check_ran
}

# `am start` can deliver nothing, silently: the activity is resumed ("its current task
# has been brought to the front"), `onNewIntent` never fires, and the run produces no
# output or repeats the previous extras. The app stamps each run with its id, and this
# fails loudly if the id is missing. Reads the log by timestamp (see RUN_SINCE).
check_ran() {
  [ -n "$RUN_ID" ] || return 0
  local log
  log=$("${ADB[@]}" logcat -d -t "$RUN_SINCE" -s volume-probe:I 2>/dev/null || true)
  case "$log" in
    *"run $RUN_ID"*) return 0 ;;
  esac
  echo >&2
  if [ -n "$log" ]; then
    echo "⚠ #967: the log above is NOT this run — it carries no 'run $RUN_ID'." >&2
    echo "  The op was not delivered and you are reading an EARLIER run's output." >&2
  else
    echo "⚠ #967: nothing was delivered — no 'run $RUN_ID' and no output at all." >&2
  fi
  echo "  Retry. If it persists, 'adb shell am force-stop $PKG' fixes delivery," >&2
  echo "  at the cost of tearing the app out of a split screen." >&2
  return 3
}

# Starts the op so this run's extras are the ones handled (check_ran confirms it).
#
# `am start` matches intents with `filterEquals` (action, data, type, component,
# categories); extras are not part of it, so two ops differing only in extras are the
# same intent, and the activity re-runs the old extras, repeating the previous write.
# A unique `-d` mostly prevents that.
start_op() {
  RUN_ID="$RANDOM$$"
    # The device's clock, in logcat's format (host time could be skewed). Quoted for the
    # phone's shell: `adb shell` re-splits its arguments there, and the unquoted format
    # (it contains a space) reached `date` as two arguments.
  RUN_SINCE=$("${ADB[@]}" shell "date '+%m-%d %H:%M:%S.000'" | tr -d '\r')
    # A service, not the activity: `onStartCommand` runs for every start. `$ACT` remains for
    # `--activity`, to watch a run on the phone.
    # `--apply` is added here, once, so no send path can forget it.
  [ -z "$APPLY" ] || set -- "$@" --ez apply true
  if [ -n "${VOLUME_PROBE_ACTIVITY:-}" ]; then
    "${ADB[@]}" shell am start -n "$ACT" -d "probe://run/$RUN_ID" --es run "$RUN_ID" "$@" \
      >/dev/null
  else
    "${ADB[@]}" shell am start-foreground-service -n "$SVC" --es run "$RUN_ID" "$@" \
      >/dev/null
  fi
}

# Normalises a hex argument and refuses anything that is not hex.
#
# `adb shell` re-splits on spaces on the phone, so `f8 04 01 11 00` would arrive as `f8`
# and the rest be dropped; a truncated payload can land on a different command. `am`
# still reports success, so it must be caught here. Spaces are stripped (as `Hex.parse`
# does); anything else is refused.
reject_extra() {
  local want=$1
  shift
  if [ $# -gt "$want" ]; then
    local i joined=""
    for ((i = want; i <= $#; i++)); do joined="$joined${!i}"; done
    {
      echo "probe: ${*:want+1} — unexpected extra argument(s)."
      echo "probe: a hex list must be ONE argument. Quote it or close the gaps:"
      echo "         ./probe.sh $1 ... '$joined'"
    } >&2
    exit 2
  fi
}

# Rejects a second argument where one hex list was expected: an unquoted list with a
# space (`01030201 21`) reaches this script as two arguments, and only the first would be
# sent. hex_arg handles spaces inside one quoted argument.
#
# Frame-shape checks are in the app (`Hazards.boseLength`, `Hazards.besLength`), where
# every caller passes and the device's protocol is known. A shell version keyed on the
# payload alone refused the JLab's ANC read (SPP carries both BMAP and the JLab's framing).

hex_arg() {
  local raw="${1//[[:space:]]/}" part
  [ -n "$raw" ] || { echo "empty hex payload" >&2; exit 2; }
  for part in ${raw//,/ }; do
    case "$part" in
      "" | *[!0-9a-fA-F]*)
        echo "not hex: '$part' (in '$1')" >&2
        exit 2
        ;;
    esac
    [ $((${#part} % 2)) -eq 0 ] || {
      echo "hex needs an even number of digits: '$part'" >&2
      exit 2
    }
  done
  printf '%s' "$raw"
}

case "${1:-list}" in
  install)
        # deploy.sh owns build, install and grant, and picks the phone by model.
    (cd "$here" && nix develop ~/Code/recall#android --command ./deploy.sh)
    ;;
  free)
    for app in "${VENDOR_APPS[@]}"; do "${ADB[@]}" shell am force-stop "$app"; done
    echo "force-stopped ${#VENDOR_APPS[@]} vendor apps"
    ;;
  list)
        # `list` walks every bonded device's UUIDs, so it needs a long log window; a short one
        # shuts before the output lands and truncates mid-device.
    start_op --es op list
    watch_log "${LIST_WAIT:-20}"
    ;;
  sweep)
    reject_extra 6 "$@"
        # Walks a protocol's read surface: GET-shaped packets only (Sweep.kt).
    mac="${2:?mac}"; uuid="${3:?uuid}"; proto="${4:?proto: bose|fastpair}"
    args=(--es op sweep --es mac "$mac" --es uuid "$uuid" --es proto "$proto")
    [ -n "${5:-}" ] && args+=(--es blocks "$5")
    [ -n "${6:-}" ] && args+=(--es fns "$6")
    start_op "${args[@]}"
    watch_log "${SWEEP_WAIT:-180}"
    ;;
  seq)
    reject_extra 4 "$@"
        # The write tool: several packets down one socket, for transactions like the Bose ANC
        # write (an operator-05 Start, then the change). Other Bose writes take a plain Set.
    mac="${2:?mac}"; uuid="${3:?uuid}"; packets="$(hex_arg "${4:?comma-separated hex}")"
        # Checked in the app per packet before the socket opens; a refusal cancels the whole
        # run.
    args=(--es op seq --es mac "$mac" --es uuid "$uuid" --es packets "$packets")
        # SONY_SEQ=1 frames each payload and acks the device's data frames: its PARAM reads
        # answer only in such a session.
    [ -n "${SONY_SEQ:-}" ] && args+=(--ez sony true)
        # SONY_TABLE2=1 sends DATA_MDR_NO2 (0e) instead of DATA_MDR (0c): Sony's second command
        # table. The tables overlap (`40`-`49` is VPT on table 1, voice guidance on table 2).
    [ -n "${SONY_TABLE2:-}" ] && args+=(--ez table2 true)
    start_op "${args[@]}"
    watch_log "${SEQ_WAIT:-30}"
    ;;
  scan)
    start_op --es op scan
    watch_log 14
    ;;
  gattmap)
        # What a device's GATT offers.
    who="${2:?device name substring}"
    start_op --es op gattmap --es name "'$who'"
    watch_log "${GATT_WAIT:-60}"
    ;;
  gatt)
    reject_extra 4 "$@"
        # The LE write path, by advertised name: the LE address rotates.
    who="${2:?device name substring, e.g. 'JBL TOUR', or a MAC}"
    packets="$(hex_arg "${3:?comma-separated hex}")"
        # A MAC is accepted when the address is known to be current; anything else is a name.
    if [[ "$who" =~ ^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$ ]]; then
      args=(--es op gatt --es mac "$who" --es packets "$packets")
    else
            # Quoted for the device's shell too: a name with a space would split there.
      args=(--es op gatt --es name "'$who'" --es packets "$packets")
    fi
    [ -n "${4:-}" ] && args+=(--es service "$4")
    start_op "${args[@]}"
    watch_log "${GATT_WAIT:-40}"
    ;;
  anc)
        # The whole stack: resolve a bonded name to a driver, open its channel, read the mode,
        # optionally set one.
    who="${2:?device name substring}"
    args=(--es op anc --es device "'$who'")
    [ -n "${3:-}" ] && args+=(--es mode "$3")
    start_op "${args[@]}"
    watch_log "${ANC_WAIT:-40}"
    ;;
  settings)
        # Everything decoded beyond ANC. With no k=v arguments this only reads.
        #
        #   ./probe.sh settings XM4                     read
        #   ./probe.sh settings XM4 eq=a1               Sony preset id, hex
        #   ./probe.sh settings XM4 eqlevels=3,0,0,2,4,6   dB per band, clear bass first
        #   ./probe.sh settings XM4 autooff=never       never | when_removed
        #   ./probe.sh settings Bose eq=8,0,0           Bose bass,mid,treble in dB
        #   ./probe.sh settings Bose button=spotify     hear_battery_level | spotify
        #   ./probe.sh settings XM4 multipoint=on
        #   ./probe.sh settings XM4 dsee=on            DSEE Extreme
        #   ./probe.sh settings XM4 pause=off          pause when removed
        #   ./probe.sh settings XM4 chat=on            Speak-to-Chat
        #   ./probe.sh settings XM4 voice=on           Focus on Voice (ambient mode only)
    who="${2:?device name substring}"
    args=(--es op settings --es device "'$who'")
    shift 2
    for kv in "$@"; do
            # Split on the first = only: a Bose eq value contains commas, maybe more.
      key="${kv%%=*}"; val="${kv#*=}"
      case "$key" in
        eq|eqlevels|multipoint|autooff|button|quality|dsee|pause|chat|voice|touch)
          args+=(--es "$key" "$val") ;;
        *) echo "unknown setting '$key' — eq, eqlevels, multipoint, autooff, button,\
 quality, dsee, pause, chat, voice, touch" >&2; exit 2 ;;
      esac
    done
    start_op "${args[@]}"
    watch_log "${SETTINGS_WAIT:-60}"
    ;;
  send|raw)
    reject_extra 6 "$@"
    mac="${2:?mac}"; uuid="${3:?uuid}"
        # `if`, not `[ ... ] && ...`: under `set -e` a false test exits, and a payload-less
        # `send` (connect only) is valid.
    payload=""
    if [ -n "${4:-}" ]; then payload="$(hex_arg "$4")"; fi
        # An empty `--es payload ""` is dropped by the shell and `am` takes the next flag as
        # the value, so the extra is omitted (it defaults to empty).
    args=(--es op send --es mac "$mac" --es uuid "$uuid")
        # PROBE_WAIT is how long the socket is held and read; SEND_WAIT (below) is how long
        # this script watches the log.
    [ -n "${PROBE_WAIT:-}" ] && args+=(--ei wait "$PROBE_WAIT" --ei quiet "$PROBE_WAIT")
    [ -n "$payload" ] && args+=(--es payload "$payload")
    [ "$1" = raw ] && args+=(--ez raw true)
    [ -n "${5:-}" ] && args+=(--es type "$5")
    [ -n "${6:-}" ] && args+=(--es seq "$6")
    start_op "${args[@]}"
        # Overridable: 8 s does not cover an RFCOMM connect to a device that is off, and a
        # short window looks like "no reply" (which only means something after `connected`).
    watch_log "${SEND_WAIT:-8}"
    ;;
  *)
    sed -n '2,13p' "${BASH_SOURCE[0]}" >&2
    exit 2
    ;;
esac
