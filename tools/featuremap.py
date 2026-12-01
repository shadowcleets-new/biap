#!/usr/bin/env python3
"""
BIAP feature map tool. Reads docs/feature-map/map.yaml.

  python tools/featuremap.py check            every link points at a real node, every code anchor exists
  python tools/featuremap.py impact <query>   what a node touches and what touches it (query: id or words)
  python tools/featuremap.py changed          nodes whose code changed since the last commit, and whether
                                              the map was updated too (used by the end-of-turn reminder)
  python tools/featuremap.py json             the map as JSON
  python tools/featuremap.py html             rebuild docs/feature-map/explorer.html (the visual page)

Exit code is non-zero when `check` finds problems, or `changed --strict` finds code changes
with no map change.
"""
import json
import subprocess
import sys
from collections import defaultdict
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parent.parent
MAP = ROOT / "docs" / "feature-map" / "map.yaml"
KINDS = {"screen", "control", "value", "store", "cloud", "rule", "role", "output", "job", "setting"}
LINKS = {"opens", "writes", "reads", "gated_by", "syncs_to", "feeds", "sits_on"}


def load():
    data = yaml.safe_load(MAP.read_text(encoding="utf-8"))
    return data["nodes"]


def edges(nodes):
    """(from, relation, to) for every link."""
    out = []
    for nid, n in nodes.items():
        for rel, targets in (n.get("links") or {}).items():
            for t in targets or []:
                out.append((nid, rel, t))
    return out


def anchors(n):
    for a in n.get("code") or []:
        path, _, needle = a.partition("::")
        yield path, needle


def check(nodes):
    problems = []
    for nid, n in nodes.items():
        if n.get("kind") not in KINDS:
            problems.append(f"{nid}: unknown kind {n.get('kind')!r}")
        for rel in (n.get("links") or {}):
            if rel not in LINKS:
                problems.append(f"{nid}: unknown link {rel!r}")
        for path, needle in anchors(n):
            f = ROOT / path
            if not f.exists():
                problems.append(f"{nid}: file not found {path}")
            elif needle and needle not in f.read_text(encoding="utf-8", errors="replace"):
                problems.append(f"{nid}: '{needle}' no longer in {path}")
    for a, rel, b in edges(nodes):
        if b not in nodes:
            problems.append(f"{a} --{rel}--> {b}: no such node")
    return problems


def find(nodes, query):
    q = query.lower()
    if query in nodes:
        return [query]
    return [nid for nid, n in nodes.items() if q in nid.lower() or q in n.get("name", "").lower()]


def impact(nodes, nid, depth=2):
    """Neighbours out to `depth` steps, both directions, with the path that reached them."""
    out_links = defaultdict(list)
    in_links = defaultdict(list)
    for a, rel, b in edges(nodes):
        out_links[a].append((rel, b))
        in_links[b].append((rel, a))
    seen = {nid: (0, "")}
    frontier = [nid]
    for d in range(1, depth + 1):
        nxt = []
        for cur in frontier:
            for rel, b in out_links[cur]:
                if b not in seen:
                    seen[b] = (d, f"{cur} {rel} {b}")
                    nxt.append(b)
            for rel, a in in_links[cur]:
                if a not in seen:
                    seen[a] = (d, f"{a} {rel} {cur}")
                    nxt.append(a)
        frontier = nxt
    return seen


def changed_files():
    try:
        out = subprocess.run(["git", "status", "--porcelain"], cwd=ROOT, capture_output=True, text=True, check=True).stdout
    except Exception:
        return []
    return [line[3:].strip().split(" -> ")[-1] for line in out.splitlines() if line.strip()]


def main(argv):
    nodes = load()
    cmd = argv[1] if len(argv) > 1 else "check"

    if cmd == "check":
        problems = check(nodes)
        if problems:
            print(f"Feature map: {len(problems)} problem(s)")
            for p in problems:
                print("  -", p)
            return 1
        print(f"Feature map OK: {len(nodes)} nodes, {len(edges(nodes))} links, every code anchor found.")
        return 0

    if cmd == "impact":
        query = " ".join(argv[2:])
        hits = find(nodes, query)
        if not hits:
            print(f"No node matches {query!r}.")
            return 1
        for nid in hits[:5]:
            print(f"\n=== {nid}: {nodes[nid].get('name', '')}")
            reach = impact(nodes, nid)
            by_kind = defaultdict(list)
            for other, (d, via) in sorted(reach.items(), key=lambda x: x[1][0]):
                if other != nid:
                    by_kind[nodes.get(other, {}).get("kind", "?")].append((d, other, via))
            for kind in ["role", "rule", "screen", "control", "value", "setting", "store", "cloud", "job", "output"]:
                for d, other, via in by_kind.get(kind, []):
                    print(f"  [{kind:7}] {'  ' * (d - 1)}{other}  ({via})")
        return 0

    if cmd == "changed":
        files = changed_files()
        map_touched = any(f.replace("\\", "/").endswith("docs/feature-map/map.yaml") for f in files)
        touched = defaultdict(list)
        for nid, n in nodes.items():
            for path, _ in anchors(n):
                if path in files:
                    touched[path].append(nid)
        code = [f for f in files if f.startswith(("app/src/main", "firestore.rules", "storage.rules"))]
        if not code:
            return 0
        print("Feature map reminder - code changed in this working tree:")
        for f in code:
            print(f"  {f}" + (f"  -> {', '.join(touched[f])}" if touched.get(f) else "  -> (no node anchors this file - add one if it is a feature)"))
        if map_touched:
            print("docs/feature-map/map.yaml was updated too. Run: python tools/featuremap.py check")
            return 0
        print("docs/feature-map/map.yaml was NOT updated. Update the nodes above (links, names, new controls), then run check.")
        return 2 if "--strict" in argv else 0

    if cmd == "hook":
        # End-of-turn reminder for Claude Code (a Stop hook). Says nothing unless BIAP code
        # has uncommitted changes and the map does not; then it asks Claude to keep going and
        # update the map. Only once per stop, so it can never loop.
        try:
            payload = json.loads(sys.stdin.read() or "{}")
        except ValueError:
            payload = {}
        if payload.get("stop_hook_active"):
            return 0
        reasons = []
        files = [f.replace("\\", "/") for f in changed_files()]
        code = [f for f in files if f.startswith(("app/src/main", "firestore.rules", "storage.rules"))]
        if code and not any(f.endswith("docs/feature-map/map.yaml") for f in files):
            reasons.append(
                "these files changed but docs/feature-map/map.yaml did not: " + ", ".join(code[:12])
                + ". Update the affected nodes and links (add nodes for new screens, controls or values) and run "
                "`python tools/featuremap.py check`, then tell the owner what the change touched.")
        # The live code graph: rebuilt here from the code whenever it is out of date, so the
        # local page is always current; the published page needs a republish.
        sys.path.insert(0, str(ROOT / "tools"))
        import codegraph
        graph = ROOT / "docs" / "feature-map" / "graph.html"
        if graph.exists() and f'"fingerprint": "{codegraph.fingerprint()}"' not in graph.read_text(encoding="utf-8"):
            import contextlib, io
            with contextlib.redirect_stdout(io.StringIO()):   # the hook's stdout must be only the JSON
                codegraph.main(["codegraph"])
            reasons.append(
                "the code changed since the live code graph was published; it has just been rebuilt - republish "
                "C:/Users/acer/projects/biap/docs/feature-map/graph.html to https://claude.ai/artifact/GDcfdXrHSrxmjy7AGp1pQb"
                " (Artifact publish with url) and, if map.yaml changed, run `python tools/featuremap.py html` and "
                "republish docs/feature-map/explorer.html to https://claude.ai/artifact/DGAcXfQj6t41qx57DyXzUi.")
        if reasons:
            print(json.dumps({"decision": "block", "reason": "BIAP: " + " Also, ".join(reasons)}))
        return 0

    if cmd == "html":
        # The visual page: docs/feature-map/explorer.html, built from the map. Republish it
        # after every map change so the page and the map never disagree.
        import datetime
        tpl = (MAP.parent / "explorer.template.html").read_text(encoding="utf-8")
        data = json.dumps({"nodes": nodes, "edges": edges(nodes)}, ensure_ascii=False).replace("</", "<" + chr(92) + "/")
        page = tpl.replace("/*MAP_JSON*/", data).replace("/*GENERATED*/", datetime.date.today().isoformat())
        (MAP.parent / "explorer.html").write_text(page, encoding="utf-8")
        print(f"Wrote docs/feature-map/explorer.html ({len(nodes)} nodes).")
        return 0

    if cmd == "json":
        print(json.dumps({"nodes": nodes, "edges": edges(nodes)}, ensure_ascii=False))
        return 0

    print(__doc__)
    return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))
