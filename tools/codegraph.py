#!/usr/bin/env python3
"""
BIAP live code graph - built from the source every time, never written by hand.

  python tools/codegraph.py            rebuild docs/feature-map/graph.html from the code
  python tools/codegraph.py --stale    exit 1 if the code changed since graph.html was built

How it reads the code
  Every Kotlin file under app/src/main/java is a node. Its public top-level declarations
  (classes, objects, interfaces, functions, values) are collected. File A depends on file B
  when A uses one of B's declarations: a class/object name as a word, a function as `name(`,
  an extension function as `.name(`. No imports needed - Kotlin files in one package use
  each other without them, so this sees links an import scan would miss.
  The curated feature map (docs/feature-map/map.yaml) is folded in as an optional overlay:
  each feature points at the files its "code" anchors name.
"""
import hashlib
import json
import re
import sys
from datetime import datetime
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "app" / "src" / "main" / "java" / "com" / "sc" / "biap"
OUT = ROOT / "docs" / "feature-map"

DECL = re.compile(
    r"^(?:@[\w.]+(?:\([^)]*\))?\s+)*(?P<mods>(?:(?:public|internal|private|protected|data|sealed|enum|abstract|open|inline|value|annotation|fun|const|suspend|operator|infix|tailrec|override|lateinit|expect|actual)\s+)*)"
    r"(?P<kind>class|object|interface|fun|val|var|typealias)\s+(?:<[^>]+>\s+)?(?P<recv>[\w.<>?, ]+\.)?(?P<name>[A-Za-z_]\w*)",
    re.M,
)
COMMENT = re.compile(r"/\*.*?\*/|//[^\n]*", re.S)
STRING = re.compile(r'"""(?:.|\n)*?"""|"(?:\\.|[^"\\\n])*"')


def strip(src):
    return STRING.sub('""', COMMENT.sub("", src))


def area(path):
    rel = path.relative_to(SRC).parent.as_posix()
    return "app" if rel == "." else rel.replace("/", ".")


def scan():
    files = sorted(SRC.rglob("*.kt"))
    code = {f: strip(f.read_text(encoding="utf-8", errors="replace")) for f in files}
    owners = {}  # symbol -> (file, kind, is_extension)
    for f, src in code.items():
        for m in DECL.finditer(src):
            if "private" in (m.group("mods") or ""):
                continue
            name, kind = m.group("name"), m.group("kind")
            # only top-level: declarations at column 0
            line_start = src.rfind("\n", 0, m.start()) + 1
            if m.start() != line_start:
                continue
            recv = (m.group("recv") or "").rstrip(".")
            recv = re.sub(r"<.*", "", recv).strip().rstrip("?").split(".")[-1]
            owners.setdefault(name, (f, kind, recv))
    nodes, edges = [], {}
    index = {f: i for i, f in enumerate(files)}
    for f, src in code.items():
        words = set(re.findall(r"[A-Za-z_]\w*", src))
        calls = set(re.findall(r"(?<![.\w])([A-Za-z_]\w*)\s*\(", src))
        ext_props = set(re.findall(r"\.([a-z_]\w*)\b", src))
        ext_calls = set(re.findall(r"\.([a-z_]\w*)\s*[({]", src))
        for name, (g, kind, recv) in owners.items():
            if g == f:
                continue
            if kind in ("class", "object", "interface", "typealias"):
                hit = name in words
            elif recv:
                # An extension counts only when the file also names the type it extends,
                # so "x.label(" elsewhere does not tie every file to WorkKind.label.
                used = (name in ext_calls) if kind == "fun" else (name in ext_props)
                hit = used and recv in words
            elif kind == "fun":
                hit = name in calls
            else:  # top-level val/var
                hit = re.search(r"(?<![.\w])" + re.escape(name) + r"\b", src) is not None
            if hit:
                edges.setdefault((index[f], index[g]), []).append(name)
    for f in files:
        rel = f.relative_to(ROOT).as_posix()
        nodes.append({
            "id": f.stem if sum(1 for x in files if x.stem == f.stem) == 1 else f"{area(f)}.{f.stem}",
            "file": rel,
            "area": area(f),
            "lines": code[f].count("\n") + 1,
            "decls": sorted(n for n, (g, _, _) in owners.items() if g == f)[:40],
        })
    links = [{"source": a, "target": b, "via": sorted(set(v))[:8]} for (a, b), v in edges.items()]
    return nodes, links, files


def features(nodes):
    try:
        import yaml
        fm = yaml.safe_load((OUT / "map.yaml").read_text(encoding="utf-8"))["nodes"]
    except Exception:
        return [], []
    by_file = {n["file"]: i for i, n in enumerate(nodes)}
    feats, links = [], []
    for fid, f in fm.items():
        targets = {by_file[a.split("::")[0]] for a in (f.get("code") or []) if a.split("::")[0] in by_file}
        if not targets:
            continue
        feats.append({"id": fid, "name": f.get("name", fid), "kind": f.get("kind", "")})
        for t in targets:
            links.append({"feature": len(feats) - 1, "target": t})
    return feats, links


def fingerprint():
    h = hashlib.sha1()
    for f in sorted(SRC.rglob("*.kt")) + [OUT / "map.yaml"]:
        if f.exists():
            h.update(f.as_posix().encode())
            h.update(f.read_bytes())
    return h.hexdigest()[:16]


def main(argv):
    html = OUT / "graph.html"
    fp = fingerprint()
    if "--stale" in argv:
        current = html.read_text(encoding="utf-8") if html.exists() else ""
        stale = f'"fingerprint": "{fp}"' not in current
        print("stale" if stale else "fresh")
        return 1 if stale else 0
    nodes, links, files = scan()
    feats, flinks = features(nodes)
    data = {
        "fingerprint": fp,
        "built": datetime.now().strftime("%d %b %Y, %H:%M"),
        "nodes": nodes, "links": links, "features": feats, "featureLinks": flinks,
    }
    tpl = (OUT / "graph.template.html").read_text(encoding="utf-8")
    payload = json.dumps(data, ensure_ascii=False, indent=0).replace("</", "<" + chr(92) + "/")
    html.write_text(tpl.replace("/*GRAPH_JSON*/", payload), encoding="utf-8")
    print(f"Code graph: {len(nodes)} files, {len(links)} dependencies, {len(feats)} features overlaid -> {html.relative_to(ROOT)}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
