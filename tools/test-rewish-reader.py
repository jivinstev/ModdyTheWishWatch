#!/usr/bin/env python3
"""test-rewish-reader.py — the typed-change reader's Python reference gives, on every case of the re-wish fixture
(src/test/resources/rewish/sync.json), exactly the answer recorded there: intent, thing, operators, command and band.

RewishReaderSyncTest (Gate A) holds the Java reader to the same file, so the two readers agree through it. A change to
either reader that is not made to both fails one of the two by name. Free: no model, no network, no Gradle.
"""
import importlib.util
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(HERE)
FIXTURE = os.path.join(REPO, "src", "test", "resources", "rewish", "sync.json")


def load_reader():
    spec = importlib.util.spec_from_file_location("rewish_reader", os.path.join(HERE, "rewish_reader.py"))
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)                   # exec the source: never a stale bytecode cache (CLAUDE.md)
    return m


def main():
    R = load_reader()
    cases = json.load(open(FIXTURE))
    wrong = []
    for c in cases:
        a = R.read(c["wish"], c["things"], [(s,) for s in c["starters"]], c["last"])
        for k in ("intent", "label", "ops", "verb", "band"):
            if a[k] != c[k]:
                wrong.append(f"{c['wish']!r}: {k} {a[k]!r}, the fixture says {c[k]!r}")
                break
    for w in wrong[:10]:
        print("DIFFER " + w)
    print(f"rewish reader: the Python reference agrees with the fixture on {len(cases) - len(wrong)}/{len(cases)} cases")
    if not cases:
        print("FAIL: the fixture is empty")
        return 1
    return 1 if wrong else 0


if __name__ == "__main__":
    sys.exit(main())
