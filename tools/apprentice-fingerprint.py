#!/usr/bin/env python3
"""apprentice-fingerprint.py — which Builder tree was the Apprentice last refreshed against?

    apprentice-fingerprint.py diff      # what changed since the recorded tree (exit 1 if anything did)
    apprentice-fingerprint.py accept    # record the current tree. ONLY tools/apprentice-refresh.sh calls this, last.

`accept` records two files: the fingerprint, and the tree export itself (corpus/apprentice/builder-tree.json.gz), the
tree every committed number was measured on, which the tools read by default. So a measurement or a check needs no
build, and a maintainer's private check reads exactly the tree a core release was refreshed against.

The fingerprint itself is computed in ONE place, ApprenticeTreeFingerprintTest (Gate A), which writes the current
one to build/apprentice-tree-fingerprint.json on every run. This tool only compares and copies the two files, so
there is no second copy of the hashing to drift.
"""
import gzip
import json
import os
import shutil
import sys

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RECORDED = os.environ.get("APPRENTICE_FINGERPRINT_RECORDED") or os.path.join(REPO, "corpus", "apprentice", "tree-fingerprint.json")
CURRENT = os.environ.get("APPRENTICE_FINGERPRINT_CURRENT") or os.path.join(REPO, "build", "apprentice-tree-fingerprint.json")
EXPORT = os.path.join(REPO, "build", "builder-tree.json")
EXPORT_RECORDED = os.environ.get("APPRENTICE_TREE_RECORDED") or os.path.join(REPO, "corpus", "apprentice", "builder-tree.json.gz")
HOW = "./gradlew cleanTest test --tests '*BuilderTreeTest' --tests '*ApprenticeTreeFingerprintTest'"


def load(path):
    return json.load(open(path)) if os.path.exists(path) else {}


def diff(was, now):
    out = []
    for part in ("kinds", "slots", "picks"):
        a, b, noun = was.get(part, {}), now.get(part, {}), part[:-1]
        out += [f"added   {noun} {k}" for k in b if k not in a]
        out += [f"changed {noun} {k}" for k in b if k in a and a[k] != b[k]]
        out += [f"removed {noun} {k}" for k in a if k not in b]
    return out


def main():
    cmd = sys.argv[1] if len(sys.argv) > 1 else ""
    if cmd not in ("diff", "accept", "hash"):
        sys.exit(__doc__)
    now = load(CURRENT)
    if not now:
        sys.exit(f"{os.path.relpath(CURRENT, REPO)} is missing. It is written by Gate A:\n    {HOW}")
    if cmd == "hash":
        print(now["hash"][:12])
        return 0
    if cmd == "accept":
        os.makedirs(os.path.dirname(RECORDED), exist_ok=True)
        if not os.path.exists(EXPORT):
            sys.exit(f"{os.path.relpath(EXPORT, REPO)} is missing. It is written by Gate A:\n    {HOW}")
        shutil.copyfile(CURRENT, RECORDED)
        with open(EXPORT, "rb") as src, gzip.GzipFile(EXPORT_RECORDED, "wb", mtime=0) as dst:
            shutil.copyfileobj(src, dst)
        print(f"fingerprint recorded: {now['hash'][:12]} ({len(now['picks'])} picks in {len(now['slots'])} slots)")
        return 0
    d = diff(load(RECORDED), now)
    for line in d[:80]:
        print("  " + line)
    if len(d) > 80:
        print(f"  … and {len(d) - 80} more")
    print(f"{len(d)} difference(s) between the recorded tree and this one" if d else "the tree is the one the Apprentice was refreshed against")
    return 1 if d else 0


if __name__ == "__main__":
    sys.exit(main())
