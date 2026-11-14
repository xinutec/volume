#!/usr/bin/env python3
"""Read a Java enum's name -> wire-byte table out of apktool's smali.

The ordinal is not the wire byte. An enum carrying a protocol byte declares it as a
separate constructor argument:

    invoke-direct {v0, v1, v2, v3}, ...Command;-><init>(Ljava/lang/String;IB)V
                       ^name ^ordinal ^the byte

(Sony's `Command`: they agree for eight entries, then `GET_TEST` is ordinal 8, byte
`0f`.) So this reads `<clinit>`, tracks each register's constant, and takes the byte
from the constructor argument. Enums with no byte argument use the ordinal.

    scripts/smali_enum.py ~/.cache/volume-apks/sony-smali/**/EqPresetId.smali

The row count is checked against the file's `.field ... enum` declarations, and a
mismatch is reported on stderr with a non-zero exit; do not widen the regex to make it
agree. Only `<clinit>` is read: constructor overloads delegate with the same signature.

This is the vendor app's claim, not the headphones'; it must still be met on the wire
(`docs/captures.md`).
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

# `<init>(String name, int ordinal, ...)` starts every enum; the vendor's arguments
# follow, and a leading B/S/I there is the byte. Both invoke spellings: smali uses
# `/range` once register numbers outgrow a nibble, i.e. in long enums.
INIT = re.compile(
    r"invoke-direct(/range)? \{([^}]*)\}, L[^;]+;-><init>\(Ljava/lang/String;I([^)]*)\)V"
)
NUMBER = re.compile(r"const(?:/4|/16|/high16)? (v\d+), (-?0x[0-9a-f]+)$")
TEXT = re.compile(r'const-string (v\d+), "(.*)"$')
DECLARED = re.compile(r"\.field public static final enum (\w+):")
CLINIT = re.compile(r"\.method static constructor <clinit>\(\)V")
END = re.compile(r"\.end method")


def registers_of(invoke: re.Match[str]) -> list[str]:
    """The argument registers, for either spelling of the invoke.

        `{v5 .. v10}` is a range and is expanded to six registers.
    """
    inside = invoke.group(2).strip()
    if invoke.group(1):
        first, last = (part.strip() for part in inside.split(".."))
        return [f"v{n}" for n in range(int(first[1:]), int(last[1:]) + 1)]
    return [part.strip() for part in inside.split(",")]


def table(path: Path) -> tuple[list[tuple[int, str]], list[str]]:
    """Every `(wire byte, name)` this enum declares, plus how the count disagrees.

        Only `<clinit>` is read (see the module docstring).
    """
    text = path.read_text(errors="replace")
    registers: dict[str, int | str] = {}
    out: list[tuple[int, str]] = []
    inside = False
    for raw in text.splitlines():
        line = raw.strip()
        if CLINIT.match(line):
            inside, registers = True, {}
            continue
        if inside and END.match(line):
            inside = False
            continue
        if not inside:
            continue
        number = NUMBER.match(line)
        if number:
            registers[number.group(1)] = int(number.group(2), 16)
            continue
        label = TEXT.match(line)
        if label:
            registers[label.group(1)] = label.group(2)
            continue
        init = INIT.match(line)
        if not init:
            continue
        args = registers_of(init)
        if len(args) < 3:
            continue
        name = registers.get(args[1])
        ordinal = registers.get(args[2])
                # Only a numeric first vendor argument is the wire byte (some pass a Class or a
                # String there).
        carries_byte = init.group(3)[:1] in "BSI" and len(args) > 3
        value = registers.get(args[3]) if carries_byte else ordinal
        if not isinstance(name, str):
            continue
        if not isinstance(value, int):
            value = ordinal if isinstance(ordinal, int) else 0
                # A negative constant is a signed byte: `const/4 v3, -0x1` is `0xff`.
        out.append((value & 0xFF, name))
    declared = DECLARED.findall(text)
    found = [name for _, name in out]
    complaints = [f"{name}: no row" for name in declared if name not in found]
    complaints += [
        f"{name}: {found.count(name)} rows" for name in sorted(set(found))
        if found.count(name) > 1
    ]
    complaints += [f"{name}: not declared" for name in found if name not in declared]
    if len(out) != len(declared) and not complaints:
        complaints.append(f"{len(out)} rows for {len(declared)} declared entries")
    return out, complaints


def main(argv: list[str]) -> int:
    if not argv:
        print(__doc__, file=sys.stderr)
        return 2
    short = False
    for name in argv:
        path = Path(name).expanduser()
        rows, complaints = table(path)
        print(f"── {path.stem} ({len(rows)}) ──")
        print("   " + "  ".join(f"{value:02x}={label}" for value, label in rows))
        if complaints:
            short = True
            print(
                f"⚠ {path.stem} does not match its own declarations — "
                + "; ".join(complaints),
                file=sys.stderr,
            )
    return 1 if short else 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
