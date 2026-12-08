#!/usr/bin/env python3
"""#3043 A7: apprentice_lib.visit_target, the twin of wishbuilder/ApprenticeVisit, on the shared cases."""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import apprentice_lib as A  # noqa: E402

cases = json.load(open(os.path.join(HERE, "..", "src", "test", "resources", "apprentice", "visit-asks.json")))
wrong = [f"asks: {w!r} -> {A.visit_target(w)!r}, not {x!r}" for w, x in cases["asks"].items() if A.visit_target(w) != x]
wrong += [f"not: {w!r} -> {A.visit_target(w)!r}" for w in cases["not"] if A.visit_target(w) is not None]
pl = cases.get("places", {"asks": {}, "not": []})
wrong += [f"places asks: {w!r} -> {A.visit_place_target(w)!r}, not {x!r}" for w, x in pl["asks"].items()
          if A.visit_place_target(w) != x]
wrong += [f"places not: {w!r} -> {A.visit_place_target(w)!r}" for w in pl["not"] if A.visit_place_target(w) is not None]
if wrong:
    print("test-apprentice-visit: FAIL\n  " + "\n  ".join(wrong))
    sys.exit(1)
print(f"test-apprentice-visit: OK ({len(cases['asks'])} asks, {len(cases['not'])} not, {len(pl['asks'])} place asks)")
