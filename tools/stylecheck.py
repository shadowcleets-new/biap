#!/usr/bin/env python3
"""
BIAP house-style checks that ktlint does not cover (see docs/CODE_STYLE.md).

  python tools/stylecheck.py          report problems; exit 1 if any
  python tools/stylecheck.py --fix    remove unused imports, then report the rest

Checks
  unused-import   an import whose name never appears in the rest of the file
  file-header     a file over 100 lines without the /** @file ... */ header
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DIRS = [ROOT / "app" / "src", ROOT / "baselineprofile" / "src"]
# Used by Kotlin without being written out: delegates, operators, destructuring.
IMPLICIT = {
    "getValue", "setValue", "provideDelegate", "invoke", "get", "set", "contains", "iterator",
    "plus", "minus", "times", "div", "rem", "compareTo", "unaryMinus", "not", "plusAssign",
    "minusAssign", "rangeTo", "next", "hasNext",
} | {f"component{i}" for i in range(1, 10)}
IMPORT = re.compile(r"^import[ \t]+([\w.]+)(?:[ \t]+as[ \t]+(\w+))?[ \t]*$", re.M)


def without_comments(src):
    """Drop comments but keep strings - "image/*" is text, not the start of a comment, and a
    $name inside a string is a real use of that name."""
    out, i, n = [], 0, len(src)
    while i < n:
        if src.startswith('"""', i):
            j = src.find('"""', i + 3)
            j = n if j < 0 else j + 3
            out.append(src[i:j])
            i = j
        elif src[i] == '"':
            j = i + 1
            while j < n and src[j] != '"' and src[j] != "\n":
                j += 2 if src[j] == "\\" else 1
            out.append(src[i:j + 1])
            i = j + 1
        elif src[i] == "'" and i + 2 < n and src.find("'", i + 1, i + 4) > 0:
            j = src.find("'", i + 1, i + 4)
            out.append(src[i:j + 1])
            i = j + 1
        elif src.startswith("//", i):
            j = src.find("\n", i)
            i = n if j < 0 else j
        elif src.startswith("/*", i):
            depth, j = 1, i + 2
            while j < n and depth:
                if src.startswith("/*", j):
                    depth, j = depth + 1, j + 2
                elif src.startswith("*/", j):
                    depth, j = depth - 1, j + 2
                else:
                    j += 1
            i = j
        else:
            out.append(src[i])
            i += 1
    return "".join(out)


def unused_imports(src):
    body = without_comments(IMPORT.sub("", src))
    words = set(re.findall(r"\w+", body))
    out = []
    for m in IMPORT.finditer(src):
        name = m.group(2) or m.group(1).split(".")[-1]
        if name == "*" or name in IMPLICIT:
            continue
        if name not in words:
            out.append(m.group(0))
    return out


def main(argv):
    fix = "--fix" in argv
    problems = []
    for d in DIRS:
        for f in sorted(d.rglob("*.kt")):
            src = f.read_text(encoding="utf-8")
            rel = f.relative_to(ROOT).as_posix()
            dead = unused_imports(src)
            if dead and fix:
                for line in dead:
                    src = src.replace(line + "\n", "", 1)
                f.write_text(src, encoding="utf-8", newline=chr(10))
            elif dead:
                problems += [f"{rel}: unused-import {line.split()[1]}" for line in dead]
            if src.count("\n") > 100 and "@file" not in src[:600]:
                problems.append(f"{rel}: file-header missing (over 100 lines)")
    for p in problems:
        print(p)
    print(f"stylecheck: {len(problems)} problem(s)")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
