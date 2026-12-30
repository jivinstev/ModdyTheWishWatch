"""tools/j4perf/cmp.py A.jsonl B.jsonl [REF.jsonl] : per-view J4 cost from lab.sh score (map reads at 720p, millions;
tree nodes and triangle tests as B/A) and quality (holes, colour error), B against A. It reports and always exits 0."""
import json, sys


def load(p):
    rows = [json.loads(l) for l in open(p)]
    return rows[0], {r["view"]: r for r in rows[1:]}


ha, a = load(sys.argv[1])
hb, b = load(sys.argv[2])
hr, r = load(sys.argv[3]) if len(sys.argv) > 3 else ({}, {})
print("A", ha, "\nB", hb, ("\nREF " + str(hr)) if hr else "")
print(f"{'view':22}{'ref':>8}{'A':>8}{'B':>8}{'B/A':>7}{'nodesB/A':>10}{'trisB/A':>9}  holes A/B   colour err A/B")
for v in a:
    fa, fb = a[v]["fetches_720p"] / 1e6, b[v]["fetches_720p"] / 1e6
    fr = r.get(v, {}).get("fetches_720p", 0) / 1e6
    nr = b[v]["nodes_720p"] / max(1, a[v]["nodes_720p"])
    tr = b[v]["tri_tests_720p"] / max(1, a[v]["tri_tests_720p"])
    print(f"{v:22}{fr:8.0f}{fa:8.0f}{fb:8.0f}{fb / fa:7.2f}{nr:10.2f}{tr:9.2f}  {a[v]['holes_pct']:4.1f}/{b[v]['holes_pct']:4.1f}"
          f"   {a[v]['colour_err']:4.0f}/{b[v]['colour_err']:4.0f}")
