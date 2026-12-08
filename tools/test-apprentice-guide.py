#!/usr/bin/env python3
"""#3043 A7(b): apprentice_lib.asks_next, the twin of wishbuilder/ApprenticeGuide, on the shared cases."""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import apprentice_lib as A  # noqa: E402

cases = json.load(open(os.path.join(HERE, "..", "src", "test", "resources", "apprentice", "guide-asks.json")))
wrong = [f"asks: {w!r}" for w in cases["asks"] if not A.asks_next(w)]
wrong += [f"not: {w!r}" for w in cases["not"] if A.asks_next(w)]
if wrong:
    print("test-apprentice-guide: FAIL\n  " + "\n  ".join(wrong))
    sys.exit(1)
print(f"test-apprentice-guide: OK ({len(cases['asks'])} asks, {len(cases['not'])} not)")
