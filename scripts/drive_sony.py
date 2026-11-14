#!/usr/bin/env python3
"""Walk Sony's Sound Connect (formerly Headphones Connect) through its screens, for a parity
survey. The general machinery and its checks are in `vendor_drive`; this file has the
package, the navigation and the categories.

Read-only: groups tap category headers and `All device settings`, never a control. The
app has an `NC Optimizer` that plays test tones into worn headphones.

Usage:
    scripts/drive_sony.py --list
    scripts/drive_sony.py categories
"""

from __future__ import annotations

import sys
from typing import Callable

from vendor_drive import Driver, run, say

VENDOR = "com.sony.songpal.mdr"

# A promo dialog can be the first thing on screen. `--tap CLOSE` cannot dismiss it:
# `Driver.show` wants the label clear of the edges, the button is at the bottom, and a
# modal does not scroll. Tap the button's bounds from a `dump()` instead.
#
# Rows here are accordions, and `--where` reports `tile` both for a segmented tile (a
# tap changes a setting) and for a plain clickable row (a tap navigates). A navigation
# row has an `arrow_image_view` in its y-band; check for it before tapping.

# The app is now called Sound Connect; the package is unchanged.
ENTRY = "All device settings"

CATEGORIES = [
    "Noise Canceling/Ambient Sound",
    "Sound Quality/Volume",
    "Connection",
    "Controls",
    "Power/Battery",
    "System",
]

# Never open these; each has its own reason.
FORBIDDEN = {
    "NC Optimizer": "plays test tones into headphones that have to be worn",
    "Find Your Equalizer": "a guided listening test — same class as the optimizer",
    "360 Reality Audio Setup": "account-gated; a login prompt is a hard stop",
    "Download software automatically": "firmware, out of scope",
    "Experience it": "starts a Speak-to-Chat demo on headphones that have to be worn",
}

# Never scroll these screens: `nudge` swipes down the middle (x=540), and Sony's
# equaliser is a custom `eq_graph` at [120,770][960,980] whose band handles take the
# swipe as a drag. The handles are not `SeekBar` nodes, so the widget is named here, and
# `vendor_drive.refuse_scroll` enforces it. Keyed on the widget, not the title:
# "Equalizer" also names a normal, scrollable settings row.
NO_SCROLL = {
    "eq_graph": "the band graph takes a drag anywhere a vertical swipe would land",
}


def group_categories(d: Driver) -> None:
    """Open each category, list its contents, and return the long way.

        BACK from a category lands on the device card, not the category list, so each
        category is reached by re-entering [ENTRY] from the card rather than tapping where
        the list used to be (which hit a shortcut on the card).
    """
    for row in CATEGORIES:
        if not d.pick(ENTRY):
            say(f"!! '{ENTRY}' not reachable — skipping {row}")
            continue
        if d.open_screen(row):
            say(f"--- {row}")


GROUPS: dict[str, Callable[[Driver], None]] = {
    "categories": group_categories,
}


def main() -> int:
    return run(
        GROUPS,
        package=VENDOR,
        banner="=== Sony survey begins — READ ONLY, no control is tapped ===",
        description=__doc__ or "",
                # The device card shows the battery as `50%`.
        ready=r"\d+%",
        forbidden=FORBIDDEN,
        no_scroll=NO_SCROLL,
                # The card scrolls and may have been left scrolled.
        landing_scrolls=True,
        default="categories",
    )


if __name__ == "__main__":
    sys.exit(main())
