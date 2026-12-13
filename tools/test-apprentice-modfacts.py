#!/usr/bin/env python3
"""#399, #400: a mod's display name narrows a wish, and boss / hostile / friendly / pet narrow its creatures, from the
content index's creature facts. The Python twin on the shared cases (src/test/resources/apprentice/mod-facts-asks.json);
ApprenticeModFactsTest holds Java to the same pages. --write records this twin's pages (a deliberate change only)."""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import apprentice_lib as A  # noqa: E402
import apprentice_match as M  # noqa: E402
import content_search  # noqa: E402

PATH = os.path.join(HERE, "..", "src", "test", "resources", "apprentice", "mod-facts-asks.json")
cases = json.load(open(PATH))
base = content_search.load()
ix = content_search.Index(base.entries + [tuple(e) for e in cases["entries"]],
                          {**base.mobs, **{k: tuple(v) for k, v in cases["mobs"].items()}},
                          {**base.mods, **cases["mods"]})
M._CONTENT_IX = ix
tree = A.load_tree()


def page(text):
    out = []
    for p in M.match(tree, text)["offers"]:
        out.append(f"{p['kind']}/{p['form']}:" + ";".join(f"{s}={','.join(p['picks'][s])}" for s in sorted(p["picks"])))
    return out


got = {t: page(t) for t in cases["pages"]}
if "--write" in sys.argv:
    cases["pages"] = got
    with open(PATH, "w") as f:
        json.dump(cases, f, indent=2)
        f.write("\n")
    print(f"test-apprentice-modfacts: wrote {len(got)} pages")
    sys.exit(0)
wrong = [f"{t!r}: {got[t]} not {x}" for t, x in cases["pages"].items() if got[t] != x]
if wrong:
    print("test-apprentice-modfacts: FAIL\n  " + "\n  ".join(wrong))
    sys.exit(1)
print(f"test-apprentice-modfacts: OK ({len(got)} pages)")
