#!/usr/bin/env python3
"""Drive Bose Connect through its own rows, for a protocol capture. The general machinery
and its checks are in `vendor_drive`.

Never reach "Connections": it has disconnect-and-forget (BMAP `04 03` REMOVE_DEVICE,
`04 07` CLEAR_DEVICE_LIST). Nothing in [GROUPS] may open it.

Bose Connect is normally disabled on this phone (`pm disable-user`): it auto-starts on
connect and sends a block-`00` read. Disable it again when finished.

A swipe on the landing screen (`ConnectedToHeadphoneActivity`) navigates to
`ProductSettingsActivity` instead of scrolling. The landing screen has no text, only
`content-desc` (the gear is `content-desc="Settings"`), so [Driver.enter] gets in; the
settings list has text, so `--survey` and `--where` work there.

Usage:
    scripts/drive_bose.py --survey        # scroll the whole screen, tap nothing
    scripts/drive_bose.py --where LABEL   # say where a label resolves, tap nothing
"""

from __future__ import annotations

import sys
from typing import Callable

from vendor_drive import Driver, run, say

VENDOR = "com.bose.monet"

# From `--survey`, in drawing order.
SETTINGS_ROWS = [
    "Name", "Connections", "Product Tour", "Music Share", "Noise Cancellation",
    "Action Button", "Self Voice", "Standby Timer", "Voice Prompts", "Prompt Language",
    "DISCONNECT", "User Manual", "Product Info",
]

# Never tap these; each has its own reason.
FORBIDDEN = {
    "Connections": "carries disconnect-and-forget — BMAP 04 03 / 04 07",
    "DISCONNECT": "drops the headphones off the phone mid-run",
    "Prompt Language": "pushes a language file over DFU — firmware work, out of scope",
    "Name": "renames the device; reversible but it churns the pairing record",
}

def group_prompts(d: Driver) -> None:
    """Voice Prompts, cycled and put back: `01 03` on the wire.

        A plain switch touching no volume, pairing or firmware. `01 03` applies
        asynchronously and answers nothing, so an immediate Get reads the old state.
    """
    say("--- Voice Prompts (a switch; cycled and put back) ---")
    if not d.enter("Settings"):
        return
    d.cycle("Voice Prompts")


GROUPS: dict[str, Callable[[Driver], None]] = {
    "prompts": group_prompts,
}


def main() -> int:
    return run(
        GROUPS,
        package=VENDOR,
        banner="=== Bose capture begins — every change is undone before the next starts ===",
        description=__doc__ or "",
                # Bose Connect shows the battery as `70`, no percent sign.
                # Never scroll the landing screen: a swipe navigates away from it.
        landing_scrolls=False,
        ready=r"\d+",
        forbidden=FORBIDDEN,
        default="prompts",
    )


if __name__ == "__main__":
    sys.exit(main())
