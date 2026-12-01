#!/usr/bin/env python3
"""
Find (and optionally remove) top-level declarations nothing in the project uses.

  python tools/deadcode.py            list them
  python tools/deadcode.py --remove   delete them (with their KDoc and annotations), then list again

A declaration is dead when its name appears nowhere else: not in any Kotlin file (app, tests,
baseline profile), not in any XML (manifest, resources). KEEP below lists the ones that are
used by name from outside the code, or kept on purpose. Always compile and test afterwards.
"""
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from stylecheck import without_comments  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
KEEP = {
    "BaselineProfileGenerator",  # run by the test framework by name
    # The Strong type scale is one set; unused members stay with the ones in use.
    "headlineSmallStrong", "titleSmallStrong", "bodySmallStrong",
}
DECL = re.compile(
    r"^(?:@[\w.]+(?:\([^)]*\))?\s+)*(?:(?:public|internal|data|sealed|enum|abstract|open|inline|value|const|suspend|"
    r"operator|infix|override|lateinit)\s+)*(class|object|interface|fun|val|var|typealias)\s+(?:<[^>]+>\s+)?"
    r"(?:[\w.<>?, ]+\.)?([A-Za-z_]\w*)",
    re.M,
)


def files():
    return [f for d in ("app/src", "baselineprofile/src") for f in (ROOT / d).rglob("*.kt")]


def dead():
    srcs = {f: without_comments(f.read_text(encoding="utf-8")) for f in files()}
    xml = "".join(p.read_text(encoding="utf-8", errors="replace") for p in (ROOT / "app/src/main").rglob("*.xml"))
    out = []
    for f, s in srcs.items():
        if "/test/" in f.as_posix() or "/androidTest/" in f.as_posix():
            continue
        for m in DECL.finditer(s):
            if s.rfind("\n", 0, m.start()) + 1 != m.start() or m.group(2) in KEEP:
                continue
            word = re.compile(r"\b" + re.escape(m.group(2)) + r"\b")
            if sum(len(word.findall(t)) for t in srcs.values()) + len(word.findall(xml)) <= 1:
                out.append((f, m.group(1), m.group(2)))
    return out


PRIVATE = re.compile(
    r"^\s*(?:@\w+\s+)*private\s+(?:(?:suspend|inline|const|lateinit)\s+)*(fun|val|var)\s+(?:<[^>]+>\s*)?"
    r"(?:[\w.]+\.)?(\w+)",
    re.M,
)


def dead_private():
    """Private members whose name appears only once in their own file - the declaration."""
    out = []
    for f in files():
        if "/test/" in f.as_posix() or "/androidTest/" in f.as_posix():
            continue
        s = without_comments(f.read_text(encoding="utf-8"))
        for m in PRIVATE.finditer(s):
            if len(re.findall(r"\b" + re.escape(m.group(2)) + r"\b", s)) == 1:
                out.append((f, "private " + m.group(1), m.group(2)))
    return out


def remove(f, kind, name):
    lines = f.read_text(encoding="utf-8").split("\n")
    pat = re.compile(r"^(?:@[\w.]+(?:\([^)]*\))?\s+)*(?:\w+\s+)*" + kind + r"\s+(?:<[^>]+>\s+)?(?:[\w.<>?, ]+\.)?" + re.escape(name) + r"\b")
    start = next(i for i, l in enumerate(lines) if pat.match(l))
    # The end: the matching close of the first body brace at depth 0, or the end of an
    # expression body / property whose next line is not indented further.
    text = "\n".join(lines[start:])
    depth = paren = 0
    end_off = None
    i = 0
    in_str = False
    while i < len(text):
        ch = text[i]
        if ch == '"' and text[i - 1] != "\\":
            in_str = not in_str
        elif not in_str:
            if ch == "(":
                paren += 1
            elif ch == ")":
                paren -= 1
            elif ch == "{":
                depth += 1
            elif ch == "}":
                depth -= 1
                if depth == 0 and paren == 0:
                    end_off = i
                    break
            elif ch == "\n" and depth == 0 and paren == 0:
                nxt = text[i + 1:].split("\n", 1)[0]
                if not nxt.startswith((" ", "\t")) or nxt.strip() == "":
                    end_off = i - 1
                    break
        i += 1
    end = start + text[: end_off + 1].count("\n")
    # Take the KDoc, comments and annotations directly above it too.
    top = start
    while top > 0 and (lines[top - 1].lstrip().startswith(("*", "/**", "/*", "//", "@")) or lines[top - 1].strip().endswith("*/")):
        top -= 1
    del lines[top:end + 1]
    while top < len(lines) and top > 0 and lines[top].strip() == "" and lines[top - 1].strip() == "":
        del lines[top]
    f.write_text("\n".join(lines), encoding="utf-8", newline="\n")


if __name__ == "__main__":
    found = dead()
    if "--remove" in sys.argv:
        for f, kind, name in found:
            remove(f, kind, name)
            print("removed", f.relative_to(ROOT).as_posix(), kind, name)
        found = dead()
    found += dead_private()  # listed, never auto-removed: a private member can be a deliberate stub
    for f, kind, name in found:
        print("dead", f.relative_to(ROOT).as_posix(), kind, name)
    print(f"deadcode: {len(found)} left")
