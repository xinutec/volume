#!/usr/bin/env python3
"""Insert a declaration into a Kotlin file above the anchor's doc comment.

A plain `old -> new` replacement anchored on a declaration line puts the new text
between that declaration and its KDoc, so the doc then describes the wrong thing
(ktlint catches it, but costs a gate run).

    scripts/insert_kotlin.py <file> <anchor-substring> <text-file>

The anchor is matched against declaration lines. The text goes above everything the
declaration carries (KDoc, `//` lines, annotations), or directly above the anchor.
"""

from __future__ import annotations

import sys
from pathlib import Path

# A doc block is `/** ... */`; a run of `//` lines attached to a declaration counts too,
# as ktlint treats it.
DOC_END = "*/"
DOC_START = "/**"


def annotation_start(lines: list[str], end: int) -> int | None:
    """The `@` line opening the annotation that ends at `end`, if it is one.

        Counts brackets textually, so a parenthesis inside a string argument stops the walk
        early; the text then lands lower, which shows in the diff.
    """
    if not lines[end].strip().endswith(")"):
        return None
    depth = 0
    i = end
    while i >= 0:
        depth += lines[i].count(")") - lines[i].count("(")
        if depth == 0:
            return i if lines[i].strip().startswith("@") else None
        i -= 1
    return None


def block_top(lines: list[str], at: int) -> int:
    """The first line of everything the declaration at `at` carries above itself.

        Annotations included: otherwise new code lands between `@Test` and its function,
        which ktlint does not catch. A blank line ends the run.
    """
    i = at - 1
    while i >= 0:
        stripped = lines[i].strip()
        if not stripped:
            break
        if stripped.startswith("@") or stripped.startswith("//"):
            i -= 1
            continue
        if stripped.endswith(DOC_END):
            while i >= 0 and DOC_START not in lines[i]:
                i -= 1
            i -= 1
            continue
        opened = annotation_start(lines, i)
        if opened is None:
            break
        i = opened - 1
    return i + 1


def find_anchor(lines: list[str], anchor: str) -> int:
    hits = [i for i, line in enumerate(lines) if anchor in line]
    if not hits:
        raise SystemExit(f"anchor not found: {anchor!r}")
    if len(hits) > 1:
        raise SystemExit(f"anchor is ambiguous ({len(hits)} lines): {anchor!r}")
    return hits[0]


def main() -> None:
    if len(sys.argv) != 4:
        raise SystemExit(__doc__)
    path, anchor, text_path = Path(sys.argv[1]), sys.argv[2], Path(sys.argv[3])
    lines = path.read_text().splitlines(keepends=True)
    at = block_top(lines, find_anchor(lines, anchor))
    text = text_path.read_text()
    if not text.endswith("\n"):
        text += "\n"
        # ktlint wants a blank line between declarations, and the anchor's doc now sits
        # right below the insert.
    if at < len(lines) and lines[at].strip():
        text += "\n"
    path.write_text("".join(lines[:at]) + text + "".join(lines[at:]))
    print(f"{path}: inserted above line {at + 1}")


if __name__ == "__main__":
    main()
