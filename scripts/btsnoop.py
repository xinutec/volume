#!/usr/bin/env python3
"""Decode a phone's `btsnoop_hci.log` into the vendor frames this repo cares about.

Independent of `tshark`, which is not always available here, and free of its dissector
trap: tshark labels an RFCOMM channel only if it saw the channel set up, so the field is
`data.data` or `btspp.data` depending on when capture started. This reads the frames
straight from the ACL stream.

    scripts/btsnoop.py <btsnoop-file> [more...] [--mac AA:BB:...] [--block 1f] [--all]
    scripts/btsnoop.py <btsnoop-file> --channels     which device said what, and where
    scripts/btsnoop.py <btsnoop-file> --att --all    GATT, where the JBL talks

RFCOMM is not the whole log: the Bose models speak BMAP over RFCOMM, while the JBL speaks
BES over GATT and has only HFP on RFCOMM, so a JBL capture looks empty without `--att`.

Frames are matched by shape (`<block> <fn> <operator> <len>`, the length agreeing with
what follows). Shape is not proof, and "not found" means "did not match", not "not sent";
`--all` prints every payload.
"""

from __future__ import annotations

import argparse
import struct
import sys
from collections.abc import Iterator
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from pathlib import Path

# btsnoop timestamps count microseconds from 0000-01-01, 0x00dcddb30f2f8000 before the
# Unix epoch.
EPOCH_OFFSET_US = 0x00DCDDB30F2F8000

H4_ACL = 0x02

# ATT's L2CAP channel is fixed at 0x0004, so GATT traffic needs no channel tracking.
ATT_CID = 0x0004

# The ATT opcodes that carry a value: vendor frames travel as write or notification
# values.
ATT_VALUE_OPS = {
    0x0B: "ReadRsp",
    0x12: "WriteReq",
    0x1B: "Notify",
    0x1D: "Indicate",
    0x52: "WriteCmd",
}
H4_EVT = 0x04

# LE links are announced by the LE Meta event, with the address in the same place as in
# BR/EDR Connection Complete.
EVT_LE_META = 0x3E
LE_CONNECTION_COMPLETE = 0x01
LE_ENHANCED_CONNECTION_COMPLETE = 0x0A
EVT_CONNECTION_COMPLETE = 0x03

# The operators, from `docs/bose-read-surface.md`; a frame with another operator is not
# BMAP.
OPERATORS = {
    0x00: "SET",
    0x01: "GET",
    0x02: "SET_GET",
    0x03: "STATUS",
    0x04: "ERROR",
    0x05: "START",
    0x06: "RESULT",
    0x07: "PROCESSING",
}

# The QC45's block list (from `00 02`). Restricting to it keeps audio payload from
# decoding as frames.
BOSE_BLOCKS = {0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09,
               0x12, 0x13, 0x16, 0x17, 0x19, 0x1A, 0x1F}


@dataclass
class Payload:
    """One RFCOMM information field, with where and when it was seen."""

    when: datetime
    sent: bool
    handle: int
    dlci: int
    data: bytes


def read_records(path: Path) -> list[tuple[datetime, bool, bytes]]:
    """Every H4 packet in a btsnoop file, with its time and direction."""
    raw = path.read_bytes()
    if not raw.startswith(b"btsnoop\x00"):
        raise SystemExit(f"{path}: not a btsnoop file")
    # 8-byte magic, then version and datalink type, both big-endian.
    version, _datalink = struct.unpack_from(">II", raw, 8)
    if version != 1:
        raise SystemExit(f"{path}: btsnoop version {version}, expected 1")
    out: list[tuple[datetime, bool, bytes]] = []
    i = 16
    while i + 24 <= len(raw):
        _orig, incl, flags, _drops, ts = struct.unpack_from(">IIIIq", raw, i)
        i += 24
        data = raw[i:i + incl]
        if len(data) < incl:
                        # A truncated last record is normal: the log is flushed lazily.
            break
        i += incl
        when = datetime(1970, 1, 1, tzinfo=timezone.utc) + timedelta(
            microseconds=ts - EPOCH_OFFSET_US
        )
                # Bit 0 set: the packet came from the controller, i.e. the device.
        out.append((when, not (flags & 1), data))
    return out


def handle_addresses(
    records: list[tuple[datetime, bool, bytes]],
) -> list[tuple[datetime, int, str]]:
    """Every connection event, in order: when a handle started meaning an address.

        Needed to tell devices apart: the phone talks to several at once. A handle is reused
        after a disconnect, so this is a timeline, not one map (a flat map once labelled a
        QC35 exchange as the QC45's). LE links are announced by the LE Meta event, not
        `EVT_CONNECTION_COMPLETE`; without it `--mac` matches nothing for a GATT device.
    """
    out: list[tuple[datetime, int, str]] = []
    for when, _sent, data in records:
        if len(data) < 3 or data[0] != H4_EVT:
            continue
        if data[1] == EVT_CONNECTION_COMPLETE:
            if len(data) < 12 or data[3] != 0x00:  # non-zero status: the link failed
                continue
            handle = struct.unpack_from("<H", data, 4)[0] & 0x0FFF
            addr = data[6:12]
        elif data[1] == EVT_LE_META and len(data) > 3 and data[3] in (
            LE_CONNECTION_COMPLETE, LE_ENHANCED_CONNECTION_COMPLETE,
        ):
                        # evt(1) code(1) plen(1) subevent(1) status(1) handle(2) role(1)
                        # peer_address_type(1) peer_address(6). Skipping the type byte shifts the
                        # address by one byte.
            if len(data) < 15 or data[4] != 0x00:
                continue
            handle = struct.unpack_from("<H", data, 5)[0] & 0x0FFF
            addr = data[9:15]
        else:
            continue
                # Little-endian on the wire; written the other way round.
        out.append((when, handle, ":".join(f"{b:02X}" for b in reversed(addr))))
    return out


def address_at(
    events: list[tuple[datetime, int, str]], handle: int, when: datetime
) -> str | None:
    """Which address [handle] meant at [when]: the latest event at or before it.

        None for traffic before any connection event for that handle (a log that starts
        mid-connection); a later event is not used.
    """
    best: str | None = None
    for at, h, addr in events:
        if h == handle and at <= when:
            best = addr
    return best


def _l2cap_pdus(
    records: list[tuple[datetime, bool, bytes]],
) -> Iterator[tuple[datetime, bool, int, int, bytes]]:
    """Reassemble ACL fragments into whole L2CAP PDUs, with their channel.

        Bose batches replies (eight frames in one write) across fragment boundaries, so the
        first fragment alone truncates them. Yields `(when, sent, handle, cid, pdu)`; the CID
        separates GATT from RFCOMM.
    """
    pending: dict[int, tuple[datetime, bool, bytearray, int, int]] = {}
    for when, sent, data in records:
        if not data or data[0] != H4_ACL or len(data) < 5:
            continue
        handle_flags, dlen = struct.unpack_from("<HH", data, 1)
        handle = handle_flags & 0x0FFF
        pb = (handle_flags >> 12) & 0x3
        body = data[5:5 + dlen]
        if pb == 0x1:  # continuation of an L2CAP PDU already begun
            held = pending.get(handle)
            if held is None:
                continue
            held[2].extend(body)
        else:
            if len(body) < 4:
                continue
            l2_len, cid = struct.unpack_from("<HH", body, 0)
            pending[handle] = (when, sent, bytearray(body[4:]), l2_len, cid)
        held = pending.get(handle)
        if held is None:
            continue
        w, s, buf, want, cid = held
        if len(buf) < want:
            continue
        del pending[handle]
        yield w, s, handle, cid, bytes(buf[:want])


def rfcomm_payloads(records: list[tuple[datetime, bool, bytes]]) -> list[Payload]:
    """The RFCOMM information field of every UIH frame in the log."""
    out: list[Payload] = []
    for when, sent, handle, _cid, pdu in _l2cap_pdus(records):
        frame = _rfcomm_information(pdu)
        if frame:
                        # The DLCI separates protocols: one phone-headphone link runs several RFCOMM
                        # channels, and some carry bytes that pass the BMAP shape test by chance.
            out.append(Payload(when=when, sent=sent, handle=handle,
                               dlci=pdu[0] >> 3, data=frame))
    return out


def att_payloads(records: list[tuple[datetime, bool, bytes]]) -> list[Payload]:
    """Attribute values carried over GATT, where the JBL talks.

        `dlci` on the returned [Payload] holds the ATT attribute handle (printed `a<hex>`).

        `--mac` is unreliable here: an LE address rotates, so one address gives a fraction of
        the traffic, and the BR/EDR address matches nothing over ATT. Filter on the frames
        instead: JBL BES frames start `aa` (`--att --all | grep "aa a1"`).
    """
    out: list[Payload] = []
    for when, sent, handle, cid, pdu in _l2cap_pdus(records):
        if cid != ATT_CID or len(pdu) < 3 or pdu[0] not in ATT_VALUE_OPS:
            continue
        value = pdu[3:]
        if value:
            attribute = int.from_bytes(pdu[1:3], "little")
            out.append(Payload(when=when, sent=sent, handle=handle,
                               dlci=attribute, data=value))
    return out


def _rfcomm_information(pdu: bytes) -> bytes:
    """The information field of an RFCOMM UIH frame, or empty for anything else."""
    if len(pdu) < 4:
        return b""
    control = pdu[1]
        # UIH is 0xEF, optionally with the poll/final bit; anything else is link management.
    if control & ~0x10 != 0xEF:
        return b""
    if pdu[2] & 1:
        length = pdu[2] >> 1
        i = 3
    else:
        length = (pdu[2] >> 1) | (pdu[3] << 7)
        i = 4
        # With credit-based flow control a credit octet sits between the length and the data
        # and is not counted in the length.
    if control & 0x10:
        i += 1
    return pdu[i:i + length]


def bmap_frames(data: bytes, blocks: set[int]) -> list[bytes] | None:
    """Split a payload into BMAP frames, or None if it is not BMAP.

        None rather than a partial list: a payload that starts like BMAP and then stops
        agreeing is more likely something else than a damaged frame.
    """
    out: list[bytes] = []
    i = 0
    while i + 4 <= len(data):
        block, fn, operator, ln = data[i], data[i + 1], data[i + 2], data[i + 3]
        if block not in blocks or operator not in OPERATORS:
            return None
        if i + 4 + ln > len(data):
            return None
        out.append(data[i:i + 4 + ln])
        i += 4 + ln
    return out if out and i == len(data) else None


def show(frame: bytes) -> str:
    """One BMAP frame as `block fn OPERATOR len  payload`."""
    block, fn, operator, ln = frame[0], frame[1], frame[2], frame[3]
    body = frame[4:]
    text = "".join(chr(c) if 32 <= c < 127 else "." for c in body)
    return (
        f"{block:02x} {fn:02x} {OPERATORS[operator]:<10} len={ln:02x}  "
        f"{body.hex(' '):<40} |{text}|"
    )


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("logs", nargs="+", type=Path)
    ap.add_argument("--block", help="only frames in this block, e.g. 1f")
    ap.add_argument("--mac", help="only this device, e.g. E4:58:BC:3E:9D:AA")
    ap.add_argument("--all", action="store_true",
                    help="every RFCOMM payload, decoded or not")
    ap.add_argument("--since", help="HH:MM:SS local, ignore anything earlier")
    ap.add_argument("--dlci", type=int,
                    help="only this RFCOMM channel; --channels lists them")
    ap.add_argument("--channels", action="store_true",
                    help="what each RFCOMM channel carried, then stop")
    ap.add_argument("--att", action="store_true",
                    help="read GATT (ATT) attribute values instead of RFCOMM — "
                         "the JBL talks there, and RFCOMM looks empty for it")
    args = ap.parse_args()

    want_block = int(args.block, 16) if args.block else None

    records: list[tuple[datetime, bool, bytes]] = []
    for log in args.logs:
        records.extend(read_records(log))
    records.sort(key=lambda r: r[0])

    connections = handle_addresses(records)
    transport = "ATT" if args.att else "RFCOMM"
    payloads = att_payloads(records) if args.att else rfcomm_payloads(records)
    if not payloads:
                # An empty result means nothing was sent (`docs/captures.md`), but only on the
                # transport read: a GATT device is silent on RFCOMM, so say which was read and
                # what to try next.
        other = "--att" if not args.att else "without --att"
        print(f"{len(records)} HCI packets, NO {transport} payloads at all. "
              f"If the device talks GATT, try {other}.", file=sys.stderr)
        return 1

    if args.channels:
        seen: dict[tuple[str, int], tuple[int, int]] = {}
        for p in payloads:
            key = (address_at(connections, p.handle, p.when)
                   or f"handle {p.handle}", p.dlci)
            n, ok = seen.get(key, (0, 0))
            seen[key] = (n + 1, ok + (bmap_frames(p.data, BOSE_BLOCKS) is not None))
        print(f"{'device':<20} dlci  payloads  BMAP-shaped")
        for (addr, dlci) in sorted(seen):
            n, ok = seen[(addr, dlci)]
            print(f"{addr:<20} {dlci:4d}  {n:8d}  {ok:11d}")
        return 0

    since = None
    if args.since:
        first = payloads[0].when.astimezone()
        h, m, s = (int(x) for x in args.since.split(":"))
        since = first.replace(hour=h, minute=m, second=s, microsecond=0)

    shown = 0
    for p in payloads:
        local = p.when.astimezone()
        if since and local < since:
            continue
        if args.dlci is not None and p.dlci != args.dlci:
            continue
        if args.mac:
            at = address_at(connections, p.handle, p.when)
            if at is None or at.upper() != args.mac.upper():
                continue
        frames = bmap_frames(p.data, BOSE_BLOCKS)
        arrow = "→" if p.sent else "←"
        if frames is None:
            if args.all:
                chan = f"a{p.dlci:04x} " if args.att else f"d{p.dlci:<2} "
                print(f"{local:%H:%M:%S.%f}  {arrow} {chan}raw  {p.data.hex(' ')}")
                shown += 1
            continue
        if want_block is not None and not any(f[0] == want_block for f in frames):
            continue
        for f in frames:
            if want_block is not None and f[0] != want_block:
                continue
            print(f"{local:%H:%M:%S.%f}  {arrow} d{p.dlci:<2} {show(f)}")
            shown += 1

    print(f"\n{len(records)} HCI packets, {len(payloads)} {transport} payloads, "
          f"{shown} lines shown.", file=sys.stderr)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
