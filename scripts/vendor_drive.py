#!/usr/bin/env python3
"""Drive a vendor headphone app through its own rows, for a protocol capture.

The method is in `docs/captures.md`: every change is followed at once by its inverse,
so the differing bytes are the field and nothing is left changed. Each printed line
becomes a row of the timeline that labels the capture.

This is the device-independent half; a caller supplies the package, its screen map and
its groups, then calls [run] (see `drive_jbl.py`). Use it instead of hand-typed
`adb shell input tap`, which has driven the wrong app and tapped the wrong row.

What it checks, because each has gone wrong:

  1. A tap on a row clipped by the header can hit the neighbour's switch, so rows near
     an edge are scrolled clear first.
  2. Our own app holds the headphones' single LE GATT link; while it does, the vendor
     app is greyed out and taps reach nothing. Preflight releases it.
  3. A run that aborts between a change and its inverse leaves the setting changed, so
     every touched switch is re-read at the end.
  4. The focused app is checked before every dump and tap: `uiautomator dump` returns
     whatever window has focus.
"""

from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from dataclasses import dataclass, field
from typing import Callable, Iterator

OURS = "org.xinutec.volume"

# A row too near an edge is not tapped: a label's switch is found by vertical overlap,
# and a clipped band overlaps the next row.
SAFE_TOP = 380
SAFE_BOTTOM = 2200

# One swipe's maximum travel; a long move is several swipes, since a big one flings.
MAX_SWIPE = 800

# How far above its label a segmented tile may be. Measured 11 px; the next card's
# tiles are hundreds away ([tile_for]).
TILE_GAP = 60

REMOTE_DUMP = "/sdcard/window_dump.xml"

# This phone's device-policy `maximumTimeToUnlock`; more is accepted but has no effect
# ([screen_timeout]).
POLICY_MAX_MS = "300000"


class NotInVendorApp(RuntimeError):
    """The foreground app is not the one being driven."""


_SERIAL: str | None = None


def adb_target() -> list[str]:
    """The `-s <serial>` this run drives, resolved once.

        With two phones attached a bare `adb` fails ("more than one device/emulator"), and
        picking one could drive the wrong phone, so two attached devices is an error unless
        the environment variable names one (as in `probe.sh`).
    """
    global _SERIAL
    if _SERIAL is None:
        forced = os.environ.get("VOLUME_ADB_DEVICE", "")
        if forced:
            _SERIAL = forced
        else:
            listing = subprocess.run(
                ["adb", "devices"], capture_output=True, text=True, check=False
            ).stdout
            # Only "device" entries count: not the header line, `offline` or `unauthorized`.
            ready = [
                parts[0]
                for parts in (line.split() for line in listing.splitlines())
                if len(parts) > 1 and parts[1] == "device"
            ]
            if len(ready) == 1:
                _SERIAL = ready[0]
            elif not ready:
                raise RuntimeError("no adb device is attached — plug one in, or adb connect")
            else:
                raise RuntimeError(
                    f"{len(ready)} devices attached ({', '.join(ready)}) — "
                    "say which with VOLUME_ADB_DEVICE="
                )
    return ["-s", _SERIAL]


def adb(*args: str, check: bool = True) -> str:
    out = subprocess.run(
        ["adb", *adb_target(), *args], capture_output=True, text=True, check=False
    )
    if check and out.returncode != 0:
        raise RuntimeError(f"adb {' '.join(args)}: {out.stderr.strip()}")
    return out.stdout.replace("\r", "")


def say(message: str) -> None:
    print(f"{time.strftime('%H:%M:%S')}  {message}", flush=True)


def focused_package() -> str:
    """The package that owns the focused window, or "" if none."""
    dump = adb("shell", "dumpsys", "window", check=False)
    found = re.search(r"mCurrentFocus=Window\{\S+ \S+ ([^/}]+)", dump)
    return found.group(1) if found else ""


def focused_activity() -> str:
    """The focused activity's short name, or "", to report where a navigation landed."""
    dump = adb("shell", "dumpsys", "window", check=False)
    found = re.search(r"mCurrentFocus=Window\{\S+ \S+ [^/}]+/(\S+?)\}", dump)
    return found.group(1).rsplit(".", 1)[-1] if found else ""


def screen_timeout(value: str | None = None) -> str:
    """Read, or set, the display sleep in milliseconds.

        A long poll without touches lets the screen sleep (`dumpsys` and `uiautomator dump`
        are not touches). Values above the device policy's maximum are stored and read back
        but silently capped: this phone's `maximumTimeToUnlock` is 300000, so five minutes is
        the most a run gets. Check with:

            adb shell dumpsys device_policy | grep -i maximumTimeToUnlock
    """
    if value is None:
        return adb("shell", "settings", "get", "system", "screen_off_timeout", check=False).strip()
    adb("shell", "settings", "put", "system", "screen_off_timeout", value, check=False)
    return value


def wake() -> None:
    """Light the screen and close the shade. Safe to repeat."""
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP", check=False)
    adb("shell", "cmd", "statusbar", "collapse", check=False)


def locked() -> bool:
    """Whether the keyguard is up.

        A locked phone focuses `NotificationShade`, which otherwise looks like an app that is
        slow to connect. Waiting cannot fix it, and unlocking needs the user's credential,
        which this does not touch.
    """
    return "isKeyguardShowing=true" in adb("shell", "dumpsys", "window", check=False)


def require_vendor() -> None:
    """Raise unless the vendor app is in front.

        Called before every dump and tap: the foreground can change during a run (a
        notification, a crash, our app relaunching), and actions after that are wrong or
        harmful.
    """
    front = focused_package()
    if front != VENDOR:
        raise NotInVendorApp(f"focused app is {front or '(none)'}, not {VENDOR}")


@dataclass(frozen=True)
class Node:
    text: str
    x0: int
    y0: int
    x1: int
    y1: int
    checkable: bool
    checked: bool
    clickable: bool
        # Controls with empty text are invisible to label matching (Bose Connect's gear is
        # `content-desc="Settings"`, `text=""`).
    desc: str = ""
        # Kept because hazards are identified by widget: Sony's draggable equaliser is
        # `eq_graph`, while "Equalizer" is also a normal settings row.
    rid: str = ""

    @property
    def centre(self) -> tuple[int, int]:
        return (self.x0 + self.x1) // 2, (self.y0 + self.y1) // 2

    @property
    def clipped(self) -> bool:
        return self.y0 < SAFE_TOP or self.y1 > SAFE_BOTTOM

    @property
    def off_by(self) -> int:
        """How far to scroll to bring this row to the middle of the safe band, signed.

                Positive means the row is below the band and the list must come up. Aims for the
                middle: a correction of only the overhang can fall under the touch slop and not
                move the list at all.
        """
        if not self.clipped:
            return 0
        return (self.y0 + self.y1) // 2 - (SAFE_TOP + SAFE_BOTTOM) // 2


def _nodes(root: ET.Element) -> Iterator[Node]:
    for element in root.iter("node"):
        bounds = element.get("bounds", "")
        numbers = [int(n) for n in re.findall(r"-?\d+", bounds)]
        if len(numbers) != 4:
            continue
        yield Node(
            text=element.get("text", ""),
            desc=element.get("content-desc", ""),
            rid=element.get("resource-id", ""),
            x0=numbers[0],
            y0=numbers[1],
            x1=numbers[2],
            y1=numbers[3],
            checkable=element.get("checkable") == "true",
            checked=element.get("checked") == "true",
            clickable=element.get("clickable") == "true",
        )


def dump() -> list[Node]:
    require_vendor()
    for _ in range(3):
        adb("shell", "uiautomator", "dump", REMOTE_DUMP, check=False)
        xml = adb("shell", "cat", REMOTE_DUMP, check=False)
        if xml.strip():
            return list(_nodes(ET.fromstring(xml)))
        time.sleep(1)
    raise RuntimeError("uiautomator returned nothing three times")


def survey() -> list[str]:
    """Every label in the scrollable list, in drawing order.

        A single dump sees one viewport, so this scrolls from the top and accumulates; an
        absence here is an absence from the whole screen. Stops when a nudge adds nothing.
        Read-only: scrolls, never taps.
    """
    refuse_scroll(dump())
    to_top()
    seen: list[str] = []
    for _ in range(24):
        fresh = [n.text for n in dump() if n.text and n.text not in seen]
        if not fresh:
            break
        seen.extend(fresh)
        nudge()
    return seen


def label(nodes: list[Node], want: str) -> Node | None:
    return next((n for n in nodes if n.text == want), None)


def described(nodes: list[Node], want: str) -> Node | None:
    """Find a clickable node by its `content-desc`, for screens without text.

        Requires exactly one match: two would leave the target ambiguous.
    """
    want = want.strip().lower()
    hits = [n for n in nodes if n.clickable and n.desc.strip().lower() == want]
    if len(hits) != 1:
        return None
    return hits[0]


def switch_for(nodes: list[Node], want: str) -> Node | None:
    """The checkable node on the same row: rightmost, overlapping vertically."""
    row = label(nodes, want)
    if row is None or row.clipped:
        return None
    same_band = [
        n for n in nodes if n.checkable and not (n.y1 < row.y0 or n.y0 > row.y1)
    ]
    return max(same_band, key=lambda n: n.x0, default=None)


def tile_for(nodes: list[Node], row: Node) -> Node | None:
    """The clickable tile a segmented label names, which is not the label.

        Segmented labels (`Movie`, `Low`, `Audio Mode`, ...) are non-clickable TextViews; the
        touch goes to a tile (`relativeLayoutText{1,2,3}`). Tapping the label hits nothing,
        silently.

        The tile is looked for first directly above the label with exactly the same
        x-bounds (Spatial Sound: `Movie` `[84,866][388,902]`, tile `[84,718][388,855]`), then
        as the smallest clickable containing the label (Smart Talk nests its labels inside
        the tile). In that order: for a label with no tile, the smallest container is the
        whole card, whose centre falls between two tiles.

        The gap is bounded by TILE_GAP: all segmented cards share the same columns, so an
        unbounded search reached the card above (asking for VoiceAware's `Low`, which has no
        tiles, pressed Smart Talk's timeout). A control with neither gets its label and sends
        nothing.
    """
    above = [
        n
        for n in nodes
        if n.clickable
        and n.x0 == row.x0
        and n.x1 == row.x1
        and 0 <= row.y0 - n.y1 < TILE_GAP
    ]
    if above:
        return max(above, key=lambda n: n.y1)
        # No width limit: full-width rows are valid targets (the product picker's
        # `JBL TOUR ONE M2` taps on the image below the label). The ordering above already
        # avoids picking a whole card.
    x, y = row.centre
    inside = [
        n for n in nodes if n.clickable and n.x0 <= x <= n.x1 and n.y0 <= y <= n.y1
    ]
    return min(inside, key=lambda n: (n.x1 - n.x0) * (n.y1 - n.y0), default=None)


def nudge(distance: int = 600) -> None:
    """Scroll by `distance` px; positive brings content up (moves the list down).

        Each swipe's travel is capped at MAX_SWIPE, since a long swipe flings past its target;
        a long move is several short swipes.
    """
    while distance:
        step = max(-MAX_SWIPE, min(MAX_SWIPE, distance))
        adb("shell", "input", "swipe", "540", "1500", "540", str(1500 - step), "400")
        distance -= step
        time.sleep(0.6)


def to_top() -> None:
    for _ in range(12):
        adb("shell", "input", "swipe", "540", "700", "540", "1500", "400")
    time.sleep(1)


@dataclass
class Driver:
    wait: float = 3.0
    baseline: dict[str, bool] = field(default_factory=dict)

    def show(self, want: str) -> list[Node] | None:
        """Bring a label on screen and clear of both edges.

                Prints what it is doing while it searches, so a long hunt does not look stuck.
        """
        for attempt in range(2):
            previous: tuple[tuple[str, int], ...] | None = None
            for step in range(20):
                nodes = dump()
                found = label(nodes, want)
                if found is not None and not found.clipped:
                    if step:
                        say(f"    found '{want}' after {step} scrolls")
                    return nodes
                if step == 0:
                    say(f"    scrolling to '{want}'…")
                # A downward sweep cannot find a row above. If a nudge moved nothing, this
                                # is the end of the list and further steps cannot help.
                here = tuple((n.text, n.y0) for n in nodes if n.text)
                if found is None and here == previous:
                    say(f"    an end of the list, and no '{want}' this way")
                    break
                previous = here
                                # Checked with the nodes in hand, just before the only swipe here.
                refuse_scroll(nodes)
                # If the row is on screen but clipped, scroll by exactly what it is off by;
                                # only when it is absent, sweep a whole viewport.
                nudge(found.off_by if found is not None else 900)
            if attempt == 0:
                say(f"    '{want}' not seen in one pass — back to the top to retry")
                to_top()
        say(f"!! '{want}' never came up clear of the edges")
        return None

    def tap(self, node: Node, what: str) -> None:
        require_vendor()
        x, y = node.centre
        adb("shell", "input", "tap", str(x), str(y))
        say(f"tapped {what:<34} at {x},{y}")

    def flip(self, want: str) -> bool:
        """Flip a switch and check it flipped."""
        refuse_forbidden(want)
        nodes = self.show(want)
        if nodes is None:
            return False
        before = switch_for(nodes, want)
        if before is None:
            say(f"!! '{want}' has no switch on its row")
            return False
                # How it was found before this run touched it, to judge the restore against.
        self.baseline.setdefault(want, before.checked)
                # A flip right after another can be swallowed (Smart Audio & Video ignored a
                # restoring tap seconds after a change), so retry once.
        for attempt in range(2):
            if attempt:
                say(f"    '{want}' did not take; one retry")
                time.sleep(self.wait)
            self.tap(before, want)
            time.sleep(self.wait)
            after = switch_for(dump(), want)
            if after is not None and after.checked != before.checked:
                say(f"    '{want}' {before.checked} -> {after.checked}")
                return True
        say(f"!! '{want}' did not move (still {before.checked}) — not driven")
        return False

    def note(self, want: str) -> None:
        """Record a switch's state before the group touches anything.

                `flip`'s own "before" is too late when a `pick` moves the switch first (a Spatial
                Sound pick turns the feature on).
        """
        nodes = self.show(want)
        found = switch_for(nodes, want) if nodes else None
        if found is not None:
            self.baseline.setdefault(want, found.checked)

    def unrestored(self) -> list[str]:
        """Re-read every switch this run touched and compare with how it was found.

                Reads rather than counts flips: some groups restore with a single deliberate
                flip. Costs a scroll per touched switch.
        """
        changed = []
        for want, was in self.baseline.items():
            nodes = self.show(want)
            now = switch_for(nodes, want) if nodes else None
            if now is None:
                changed.append(f"{want} (could not re-read)")
            elif now.checked != was:
                changed.append(f"{want} (found {was}, now {now.checked})")
        return changed

    def pick(self, want: str) -> bool:
        """Tap a segmented option on its tile rather than its label ([tile_for]).

                Reports whether it tapped, not whether it took: the selection is drawn in colour
                and absent from the accessibility tree (`selected="false"` on the lit one too).
        """
        refuse_forbidden(want)
        nodes = self.show(want)
        if nodes is None:
            return False
        node = label(nodes, want)
        if node is None:
            return False
        tile = tile_for(nodes, node)
        self.tap(tile or node, want if tile else f"{want} (no tile — label itself)")
        time.sleep(self.wait)
        return True

    def open_screen(self, want: str) -> bool:
        """Open a sub-screen and come straight back.

                Opening is a read (the screen fires its own getter). Personi-Fi is left at once:
                it starts a hearing test that plays tones.
        """
        if not self.pick(want):
            say(f"    (skipped '{want}' — not reachable)")
            return False
        time.sleep(2)
        adb("shell", "input", "keyevent", "KEYCODE_BACK", check=False)
        time.sleep(3)
        return True

    def cycle(self, want: str) -> bool:
        return self.flip(want) and self.flip(want)

    def enter(self, want: str) -> bool:
        """Tap a `content-desc` affordance to navigate, not to change a setting.

                For gears and back arrows: there is no value to read back, so it reports the
                activity it landed on.
        """
        node = described(dump(), want)
        if node is None:
            say(f"!! nothing clickable is described '{want}' on this screen")
            return False
        self.tap(node, want)
        time.sleep(self.wait)
        say(f"    entered '{want}' -> {focused_activity()}")
        return True


def preflight(driver: Driver, ready: str, landing_scrolls: bool) -> None:
    """Release our link, put the vendor app in front, and check it is there.

        Two facts: the app must be focused (so taps land on it) and connected (so they reach
        the headphones).
    """
    say("preflight: releasing our own GATT link")
    wake()
    if locked():
        raise RuntimeError("the phone is locked — unlock it and re-run")
    adb("shell", "am", "force-stop", OURS, check=False)
        # Force-stop the vendor app first, so launching starts on its landing screen (where
        # the battery reading the readiness check looks for is drawn), not wherever the last
        # run left it.
    adb("shell", "am", "force-stop", VENDOR, check=False)
    time.sleep(2)
    adb(
        "shell", "monkey", "-p", VENDOR, "-c",
        "android.intent.category.LAUNCHER", "1", check=False,
    )
    for _ in range(40):
        time.sleep(3)
        if focused_package() != VENDOR:
                        # A dark screen or an open shade keeps focus from the app indefinitely.
            wake()
            if locked():
                raise RuntimeError("the phone locked mid-run — unlock it and re-run")
            continue
                # Connected means the app draws a battery reading, matched only in the vendor
                # app (checked above). Its format is per app, so the caller supplies it (JBL `70%`,
                # Bose Connect `70`).
                #
                # `dump()` re-checks focus and raises if it moved, which happens for an instant
                # while the app launches, so it is caught here and the loop retries.
        try:
            # The battery reading is at the top of the list, so check before scrolling: on
            # Bose Connect a swipe on the landing screen navigates into settings. An app left
                        # scrolled down fails this first look and gets `to_top`.
            settled = any(re.fullmatch(ready, n.text) for n in dump())
            # Scrolling to recover is opt-in: on some apps (Bose Connect) a swipe leaves the
                        # landing screen for good, so it could never succeed after that.
            if not settled and landing_scrolls:
                to_top()
                settled = any(re.fullmatch(ready, n.text) for n in dump())
        except NotInVendorApp:
            continue
        if settled:
            say(f"preflight: {VENDOR} is focused and connected")
            return
    raise RuntimeError(f"{VENDOR} never came up focused and connected")


# Set by [configure]; read transitively by `require_vendor` through `dump`.
VENDOR = ""

# Labels never to tap and resource ids never to scroll over, set by [configure] and
# enforced on every path, including `--tap`, `--flip` and `--survey`, which bypass the
# read-only groups (`--tap "NC Optimizer"` would play test tones).
FORBIDDEN: dict[str, str] = {}
NO_SCROLL: dict[str, str] = {}


def configure(
    package: str,
    forbidden: dict[str, str] | None = None,
    no_scroll: dict[str, str] | None = None,
) -> None:
    """Name the vendor app every check asserts is in front, and its rules.

        `forbidden` maps a label to why it must never be tapped. `no_scroll` maps a
        resource-id fragment to why no swipe may happen while it is on screen.
    """
    global VENDOR, FORBIDDEN, NO_SCROLL
    VENDOR = package
    FORBIDDEN = forbidden or {}
    NO_SCROLL = no_scroll or {}


class Refused(RuntimeError):
    """A rule in the driver script said no. Never caught to continue."""


def refuse_forbidden(want: str) -> None:
    """Stop before a label the driver script forbids tapping."""
    why = FORBIDDEN.get(want)
    if why is not None:
        raise Refused(f"⛔ refusing to tap {want!r} — {why}")


def refuse_scroll(nodes: list[Node]) -> None:
    """Stop before a swipe that would land on something draggable.

        A swipe is a write on some screens: a custom graph view (Sony's equaliser) takes it
        as a drag on whichever handle is under it. The handles are not `SeekBar` nodes, so
        the driver script names the widget.
    """
    for node in nodes:
        for fragment, why in NO_SCROLL.items():
            if fragment in node.rid:
                raise Refused(f"⛔ refusing to scroll — {fragment} is on screen: {why}")


def run(
    groups: dict[str, Callable[[Driver], None]],
    *,
    package: str,
    banner: str,
    description: str,
    default: str,
    ready: str,
    landing_scrolls: bool,
    forbidden: dict[str, str] | None = None,
    no_scroll: dict[str, str] | None = None,
) -> int:
    configure(package, forbidden, no_scroll)
    parser = argparse.ArgumentParser(description=description)
    parser.add_argument("groups", nargs="*", help="which groups to run")
    parser.add_argument("--list", action="store_true", help="print group names")
    parser.add_argument("--dump", action="store_true", help="print every label ON SCREEN")
    parser.add_argument(
        "--survey", action="store_true", help="scroll the whole list and print every label"
    )
    parser.add_argument("--state", metavar="LABEL", help="print a switch's value")
    parser.add_argument("--tap", metavar="LABEL", help="scroll to a label and tap it")
        # Restoring by hand: `flip` checks the switch moved.
    parser.add_argument("--flip", metavar="LABEL", help="flip one switch and prove it moved")
        # Says where a label resolves without tapping it, so checking the aim changes nothing.
    parser.add_argument("--where", metavar="LABEL", help="say where a label resolves, tap nothing")
    args = parser.parse_args()

    if args.list:
        for name in groups:
            print(name)
        return 0

        # Resolved before touching the phone, so an ambiguous adb is one clear line. After
        # `--list`, which needs no device.
    try:
        adb_target()
    except RuntimeError as which:
        print(which, file=sys.stderr)
        return 2

        # Both assert the vendor app is in front, via `dump`.
    if args.dump:
        for text in sorted({n.text for n in dump() if n.text}):
            print(text)
        return 0

        # Not sorted, unlike --dump: drawing order shows which rows sit under which heading.
    if args.survey:
                # These flags are not read-only like the groups, so each catches refusals itself.
        try:
            for text in survey():
                print(text)
        except Refused as no:
            print(no, file=sys.stderr)
            return 3
        return 0

    if args.tap:
                # Through `pick`, which moves a segmented label's tap onto its tile, as a run does.
        try:
            if not Driver().pick(args.tap):
                print(f"could not reach '{args.tap}'", file=sys.stderr)
                return 2
        except Refused as no:
            print(no, file=sys.stderr)
            return 3
        return 0

    if args.flip:
        try:
            return 0 if Driver().flip(args.flip) else 2
        except Refused as no:
            print(no, file=sys.stderr)
            return 3

    if args.where:
        driver = Driver()
        try:
            nodes = driver.show(args.where)
        except Refused as no:
            print(no, file=sys.stderr)
            return 3
        node = label(nodes, args.where) if nodes is not None else None
        if nodes is None or node is None:
            print(f"could not reach '{args.where}'", file=sys.stderr)
            return 2
        tile = tile_for(nodes, node)
        target = tile or node
        print(f"{target.centre[0]},{target.centre[1]}  {'tile' if tile else 'LABEL — inert'}")
        return 0

    if args.state:
                # Scrolls first, so "no switch for X" means the row has none, not that it is
                # further down.
        driver = Driver()
        try:
            nodes = driver.show(args.state)
        except Refused as no:
            print(no, file=sys.stderr)
            return 3
        found = switch_for(nodes, args.state) if nodes else None
        if found is None:
            print(f"no switch on the '{args.state}' row", file=sys.stderr)
            return 2
        print("true" if found.checked else "false")
        return 0

    chosen = args.groups or [default]
    unknown = [g for g in chosen if g not in groups]
    if unknown:
        print(f"unknown group(s): {', '.join(unknown)}", file=sys.stderr)
        return 2

    driver = Driver()
    say(banner)
        # The phone's screen timeout is borrowed for the run and restored in `finally`,
        # including on Ctrl-C.
    was = screen_timeout()
        # The policy maximum: anything above it is silently capped ([screen_timeout]).
    say(f"screen sleep pushed to the {POLICY_MAX_MS} ms ceiling for the run (was {was} ms)")
    screen_timeout(POLICY_MAX_MS)
    try:
        preflight(driver, ready, landing_scrolls)
        for name in chosen:
            require_vendor()
            groups[name](driver)
    except (NotInVendorApp, RuntimeError) as failure:
        say(f"!! stopped: {failure}")
    finally:
        if was.isdigit():
            screen_timeout(was)
                # However the run ends, re-read and report what was left changed
                # ([Driver.unrestored]). Switches only: a pick's state cannot be read.
        try:
            left = driver.unrestored()
        except (NotInVendorApp, RuntimeError) as failure:
            say(f"!! could not verify the restore: {failure}")
            left = sorted(driver.baseline)
        if left:
            say(f"!! LEFT CHANGED, restore by hand: {', '.join(left)}")
        else:
            say("=== every switch this run touched re-reads as it was found ===")
    return 0

