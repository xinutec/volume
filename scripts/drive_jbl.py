#!/usr/bin/env python3
"""Drive the JBL vendor app through its own rows, for a protocol capture. The general
machinery and its checks are in `vendor_drive`; this file has the package, the
sub-screens and the groups.

Usage:
    scripts/drive_jbl.py --list
    scripts/drive_jbl.py screens
    scripts/drive_jbl.py smarttalk voiceaware
"""

from __future__ import annotations

import sys
from typing import Callable

from vendor_drive import Driver, dump, run, say, switch_for, tile_for

VENDOR = "jbl.stc.com"

SCREENS = [
    "Personi-Fi", "Customize ANC", "Equalizer", "Gestures", "SilentNow",
    "Auracast", "Personal Sound Amplification", "Voice Assistant", "Voice Prompts",
]


def group_screens(d: Driver) -> None:
    say("--- opening each sub-screen; back out of every one ---")
    for row in SCREENS:
        d.open_screen(row)


def group_asc(d: Driver) -> None:
    say("--- Ambient Sound Control master switch (found ON) ---")
    d.cycle("Ambient Sound Control")


def group_lvdeq(d: Driver) -> None:
    say("--- Low Volume Dynamic EQ (found ON) ---")
    d.cycle("Low Volume Dynamic EQ")


def group_spatial(d: Driver) -> None:
    say("--- Spatial Sound (found OFF, Music) ---")
    if d.flip("Spatial Sound"):
        for option in ("Movie", "Game", "Music"):
            d.pick(option)
        d.flip("Spatial Sound")


def group_smarttalk(d: Driver) -> None:
    say("--- Smart Talk (found OFF, 5s) ---")
    if d.flip("Smart Talk"):
        for option in ("15s", "20s", "5s"):
            d.pick(option)
        d.flip("Smart Talk")


def group_voiceaware(d: Driver) -> None:
    say("--- VoiceAware (found OFF, Mid) ---")
    d.cycle("VoiceAware")


def group_vaware_level(d: Driver) -> None:
    """Whether VoiceAware's `02` byte is the level.

        `aa 98 03 00 02 <on>`: at rest the getter answers `aa 98 03 02 02 00` with Mid shown,
        so if byte 4 is the level, Low and High give `01` and `03`. VoiceAware is a gradient
        bar, not tiles, so each level is picked and the switch cycled: either the pick writes
        or the cycle carries the level.

        Found at Mid with the switch off; Mid is picked last.
    """
    say("--- VoiceAware LEVEL: pick, then cycle so a write carries it ---")
    d.note("VoiceAware")
    for level in ("Low", "High", "Mid"):
        if not d.pick(level):
            say(f"!! could not pick '{level}'")
            return
        say(f"    picked {level}; now a cycle to carry it")
        if not d.cycle("VoiceAware"):
            return


def group_spatial_mode(d: Driver) -> None:
    """Spatial Sound's mode byte: each pick on its tile is a write.

        Picking a mode (on the tile, [tile_for]) selects it and switches the feature on, so
        three picks give three frames differing in the mode byte; no cycle needed.

        Found on Music with the switch off, which the restore returns to.
    """
    say("--- Spatial Sound MODE: three picks, each its own write ---")
    d.note("Spatial Sound")
    for mode in ("Movie", "Game", "Music"):
        if not d.pick(mode):
            say(f"!! could not pick '{mode}'")
            return
    say("    restoring: Music is picked, now the switch back OFF")
    if switch_for(dump(), "Spatial Sound") is None:
        say("!! no Spatial Sound switch to restore")
        return
    if not d.flip("Spatial Sound"):
        say("!! LEFT ON — Spatial Sound needs turning off by hand")


def group_smartav(d: Driver) -> None:
    """Smart Audio & Video's payload byte (`e6` off, `96` on in
        `aa 81 08 00 01 35 00 <v> 00 ff ff`).

        Each mode is picked on its tile, then the switch cycled, since whether a pick writes
        by itself is unknown. The selected mode is not in the accessibility tree (both labels
        `selected="false"`), so the restore target is a constant: Audio Mode, picked last.
        At rest `aa 82 00` -> `aa 83 08 00 01 35 00 96 00 ff ff` (Audio Mode, switch on).
    """
    say("--- Smart Audio & Video: Video Mode, restoring Audio Mode ---")
    d.note("Smart Audio & Video")
    try:
        for mode in ("Video Mode", "Audio Mode"):
            if not d.pick(mode):
                say(f"!! could not pick '{mode}'")
                return
            say(f"    picked {mode}; now the on/off that should carry it")
            if not d.cycle("Smart Audio & Video"):
                return
    finally:
                # The mode is restored however this exits: the selection is invisible to
                # `unrestored`, so this is the only way back.
        d.pick("Audio Mode")


def group_leaudio(d: Driver) -> None:
    """Renegotiates the link, so it runs last of the toggles."""
    say("--- LE Audio (found OFF) — connection-disturbing ---")
    d.cycle("LE Audio")


def group_maxvol(d: Driver) -> None:
    """Hearing protection, driven once with the user's explicit approval.

        Through the app's own switch, not a composed write: the `aa a5` set frame has never
        been seen. Off and straight back on, both read back.
    """
    say("--- Max Volume Limiter (found ON) — ⚠ approved once, restored immediately ---")
    if not d.cycle("Max Volume Limiter"):
        say("!! the limiter did not cycle cleanly — CHECK IT BY HAND")


GROUPS: dict[str, Callable[[Driver], None]] = {
    "maxvol": group_maxvol,
    "screens": group_screens,
    "asc": group_asc,
    "lvdeq": group_lvdeq,
    "spatial": group_spatial,
    "smarttalk": group_smarttalk,
    "voiceaware": group_voiceaware,
    "vaware-level": group_vaware_level,
    "spatial-mode": group_spatial_mode,
    "smartav": group_smartav,
    "leaudio": group_leaudio,
}

def main() -> int:
    return run(
        GROUPS,
        package=VENDOR,
        banner="=== JBL capture begins — every change is undone before the next starts ===",
        description=__doc__ or "",
                # JBL shows the battery as `70%`.
                # The JBL list scrolls and may have been left scrolled.
        landing_scrolls=True,
        ready=r"\d+%",
        default="screens",
    )


if __name__ == "__main__":
    sys.exit(main())
