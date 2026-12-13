#!/usr/bin/env python3
"""apprentice-typos.py — does the Apprentice still offer the same make when the wish is mistyped? One number per
KIND of typo, each with its own floor (docs/APPRENTICE_REFRESH.md). Free and deterministic: no model, no game.

    apprentice-typos.py build                 # write corpus/apprentice/typos/cases.jsonl (derived from the sensitivity cases)
    apprentice-typos.py                       # the table: every kind, both halves
    apprentice-typos.py --misses KIND [N]     # the cases of one kind that lost their make
    apprentice-typos.py --sync JAVA.json      # the Java matcher's answers (ApprenticeCorpusTest) equal this reference's
    apprentice-typos.py --check               # against corpus/apprentice/typos/floor.json; non-zero on a drop
    apprentice-typos.py --set-floor           # record today's numbers (after a reviewed change)
    apprentice-typos.py --model DIR           # also the hybrid (keywords + the trained layer), read live from the model

The cases. Every own-words sensitivity case (a base the keywords read plus ONE phrase they read, with the exact make
it wants), its typos aimed at the base's and the phrase's words, since a typo in a word the answer does not hang on
measures nothing; and, when a private bank is plugged in ($APPRENTICE_WISHES, apprentice_lib.corpus), every wish in
it, its typos aimed at any content word. Each case gets
one variant per kind that fits it (apprentice_typos.variants).

What is counted, per kind:
  kept        the typo's top tile is the clean wish's top tile (over cases whose clean wish has a tile). THE number.
  right       sensitivity cases only: the typo's top tile is the make the case wants.
  sure-wrong  the top tile changed AND the page says it read every word ("in"): a wrong make offered as a sure one,
              which is worse than a flagged page. A counter-metric: a fix that buys `kept` with it is refused.

The floor rule: a kind's `kept`, or the whole suite's, down more than DROP points fails; so does `sure-wrong` up by
more than max(3, 10%). The matcher is deterministic, so there is no noise to allow for: the points are room for a
change that trades one kind against another, and the PR says so.
"""
import argparse
import collections
import hashlib
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import apprentice_lib as A  # noqa: E402
import apprentice_match as M  # noqa: E402
import apprentice_typos as T  # noqa: E402

HOME = os.path.join(A.DATA, "typos")      # with a private bank plugged in, its suite (the public cases plus its wishes)
CASES = os.path.join(HOME, "cases.jsonl")
FLOOR = os.path.join(HOME, "floor.json")
SENS = os.path.join(A.HOME, "sensitivity", "cases.jsonl")
DROP = 2.0


def sources():
    """Every case the suite is built from, in order: (src, id, clean text, want or None, the words its typos aim at)."""
    out = []
    with open(SENS) as f:
        for line in f:
            c = json.loads(line)
            if c["tier"] != "own":
                continue
            out.append(("sens", c["id"], c["text"], c["want"], set(M.words_of(c["base"] + " " + c["said"]))))
    for w in A.corpus():
        out.append(("corpus", w["id"], w["text"], None, None))
    return out


def fresh_row(src, cid, text, want, pool):
    row = {"id": cid, "src": src, "clean": text, "half": A.half(cid), "typos": T.variants(text, pool)}
    if want is not None:
        row["want"] = want
    return row


def merge_rows(srcs, previous):
    """The rows for these sources, KEEPING the previous rows. A source
    whose (src, clean text) already had a row keeps that row exactly, id and half included; only a source new to this
    tree gets a freshly generated row. Returns (rows, stats): stats counts kept, new and dropped (a previous row whose
    source is gone). A new row whose id a kept row already holds gets the id with its text's hash after it, so every
    id stays unique (the Java side keys its answers by id)."""
    pending = collections.defaultdict(collections.deque)
    for r in previous:
        pending[(r["src"], r["clean"])].append(r)
    rows, fresh = [], []
    for src, cid, text, want, pool in srcs:
        q = pending.get((src, text))
        if q:
            rows.append(q.popleft())
        else:
            rows.append(None)
            fresh.append((len(rows) - 1, src, cid, text, want, pool))
    taken = {r["id"] for r in rows if r is not None}
    for i, src, cid, text, want, pool in fresh:
        if cid in taken:
            cid = cid + "~" + hashlib.sha1(text.encode()).hexdigest()[:8]
        taken.add(cid)
        rows[i] = fresh_row(src, cid, text, want, pool)
    dropped = sum(len(q) for q in pending.values())
    return rows, {"kept": len(rows) - len(fresh), "new": len(fresh), "dropped": dropped}


def previous_rows():
    if not os.path.exists(CASES):
        return []
    with open(CASES) as f:
        return [json.loads(line) for line in f if line.strip()]


def build_rows(previous=None):
    return merge_rows(sources(), previous_rows() if previous is None else previous)


def rows_text(rows):
    return "".join(json.dumps(r, ensure_ascii=False, sort_keys=True) + "\n" for r in rows)


def cases_text():
    """What `build` writes now: the current file's rows kept, new sources added, gone ones dropped. Equal to the file
    when it is up to date."""
    return rows_text(build_rows()[0])


def load_cases():
    if not os.path.exists(CASES):
        raise SystemExit(f"{os.path.relpath(CASES, A.REPO)} is missing: python3 tools/apprentice-typos.py build")
    with open(CASES) as f:
        return [json.loads(line) for line in f if line.strip()]


def answer(tree, text, reader=None, threshold=None):
    got = M.match(tree, text, reader, threshold)
    return {"offers": got["offers"], "reach": got["reach"], "unmatched": got["unmatched"]}


def top_key(tree, got):
    return A.pick_key(A.filled(tree, got["offers"][0])) if got["offers"] else None


# The tune dialog's values: a slip that changes only one of these offers the RIGHT THING with a
# setting he sees and can change before Make ("4 x" lost from "tornado four of them"). It is counted apart from a slip
# that offers the wrong thing, and has its own ceiling.
SETTINGS = {"size", "count", "scheme", "strength", "fill", "floors", "frame", "amount", "path", "wreck"}


def thing_key(tree, got):
    """The top tile's make with its tune-dialog values left out: what is made, not how it is set."""
    if not got["offers"]:
        return None
    full = A.filled(tree, got["offers"][0])
    return A.pick_key({**full, "picks": {k: v for k, v in full["picks"].items() if k not in SETTINGS}})


def score(tree, cases, ans):
    """ans(case_id, variant, text) -> answer. Returns {half: {kind: counts}}."""
    out = {h: collections.defaultdict(lambda: collections.Counter()) for h in ("all", "tune", "report")}
    for c in cases:
        clean = ans(c["id"], "clean", c["clean"])
        ck = top_key(tree, clean)
        cthing = thing_key(tree, clean)
        want = A.pick_key(A.filled(tree, c["want"])) if c.get("want") else None
        for kind, text in c["typos"].items():
            got = ans(c["id"], kind, text)
            tk = top_key(tree, got)
            sure = tk != ck and tk is not None and got["reach"] == "in"
            setting_only = sure and thing_key(tree, got) == cthing
            for h in ("all", c["half"]):
                n = out[h][kind]
                if ck is not None:
                    n["cases"] += 1
                    n["kept"] += tk == ck
                    n["sure_wrong"] += sure and not setting_only   # the wrong THING, offered as sure
                    n["sure_setting"] += setting_only              # the right thing, a tune-dialog value off
                if want is not None:
                    n["sens"] += 1
                    n["right"] += tk == want
                    n["clean_right"] += ck == want
    result = {}
    for h, kinds in out.items():
        result[h] = {k: dict(v) for k, v in sorted(kinds.items())}
        total = collections.Counter()
        for v in kinds.values():
            total.update(v)
        result[h]["ALL"] = dict(total)
    return result


def show(result, title):
    print(f"\n{title}")
    print(f"  {'kind':13} {'cases':>6}  {'kept':>6}  {'sure-wrong':>10}  {'setting':>7}  {'right (sens)':>16}   tune / report kept")
    order = [k for k in T.KINDS if k in result["all"]] + ["ALL"]
    for k in order:
        n = result["all"][k]
        kept = n.get("kept", 0) / max(1, n.get("cases", 0))
        right = f"{n.get('right', 0) / max(1, n.get('sens', 0)):6.1%} (of {n.get('clean_right', 0) / max(1, n.get('sens', 0)):.0%})"
        halves = " / ".join(f"{result[h].get(k, {}).get('kept', 0) / max(1, result[h].get(k, {}).get('cases', 0)):.1%}"
                            for h in ("tune", "report"))
        print(f"  {k:13} {n.get('cases', 0):6}  {kept:6.1%}  {n.get('sure_wrong', 0):10}  {n.get('sure_setting', 0):7}  {right:>16}   {halves}")


def check(now, floor=None):
    if floor is None:
        if not os.path.exists(FLOOR):
            print(f"no floor yet ({os.path.relpath(FLOOR, A.REPO)})")
            return 1
        floor = json.load(open(FLOOR))["all"]
    failed = 0
    for k in [k for k in T.KINDS + ("ALL",) if k in set(floor) | set(now)]:
        f, n = floor.get(k), now.get(k)
        if f is None or n is None:
            print(f"  {k}: in {'today' if n else 'the floor'} only: the suite changed, rebuild and --set-floor")
            failed = 1
            continue
        fr, nr = 100 * f["kept"] / max(1, f["cases"]), 100 * n["kept"] / max(1, n["cases"])
        verdict = "ok"
        if nr < fr - DROP:
            verdict, failed = "DROPPED", 1
        sw = n.get("sure_wrong", 0) > f.get("sure_wrong", 0) + max(3, round(0.1 * f.get("sure_wrong", 0)))
        if sw:
            verdict, failed = f"sure-wrong rose {f.get('sure_wrong', 0)} -> {n.get('sure_wrong', 0)}", 1
        # Its own ceiling, by the same rule; a floor from before the split has none, and is not failed on it.
        if "sure_setting" in f and n.get("sure_setting", 0) > f["sure_setting"] + max(3, round(0.1 * f["sure_setting"])):
            verdict, failed = f"sure-setting rose {f['sure_setting']} -> {n.get('sure_setting', 0)}", 1
        print(f"  typos {k}: kept floor {fr:.1f}% (a drop past {fr - DROP:.1f}% fails), now {nr:.1f}%: {verdict}")
    return failed


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("cmd", nargs="?", choices=["build"])
    ap.add_argument("--misses", nargs="+", metavar=("KIND", "N"))
    ap.add_argument("--sync", metavar="JAVA.json")
    ap.add_argument("--check", action="store_true")
    ap.add_argument("--set-floor", action="store_true")
    ap.add_argument("--model", metavar="DIR")
    args = ap.parse_args()

    if args.cmd == "build":
        os.makedirs(HOME, exist_ok=True)
        rows, st = build_rows()
        with open(CASES, "w") as f:
            f.write(rows_text(rows))
        cases = load_cases()
        print(f"{len(cases)} cases, {sum(len(c['typos']) for c in cases)} typos -> {os.path.relpath(CASES, A.REPO)}"
              f"  (kept {st['kept']}, new {st['new']}, dropped {st['dropped']} whose source is gone)")
        return
    tree = A.load_tree()
    cases = load_cases()

    if args.sync:
        with open(args.sync) as f:
            java = json.load(f)
        differ = total = 0
        for c in cases:
            for variant, text in [("clean", c["clean"])] + sorted(c["typos"].items()):
                total += 1
                mine, theirs = answer(tree, text), java.get(f"{c['id']}|{variant}")
                if theirs != mine:
                    differ += 1
                    if differ <= 5:
                        print(f"DIFFER {c['id']} ({variant}) {text!r}\n  python: {mine}\n  java:   {theirs}")
        print(f"typos sync: the Java matcher and the reference agree on {total - differ}/{total} wishes")
        sys.exit(1 if differ else 0)

    memo = {}

    def ans(_cid, _variant, text):
        if text not in memo:
            memo[text] = answer(tree, text)
        return memo[text]

    result = score(tree, cases, ans)
    show(result, "keywords (the matcher that ships everywhere):")

    if args.model:
        import importlib.util
        spec = importlib.util.spec_from_file_location("apprentice_layer", os.path.join(A.REPO, "tools", "apprentice-layer.py"))
        L = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(L)
        layer, enc = L.Layer(), L.Encoder(args.model)
        read = L.reader_for(layer, enc)
        hmemo = {}

        def hans(_cid, _variant, text):
            if text not in hmemo:
                hmemo[text] = answer(tree, text, read, layer.meta["threshold"])
            return hmemo[text]
        show(score(tree, cases, hans), "keywords + the trained layer (where a house has the model):")

    if args.misses:
        kind, n = args.misses[0], int(args.misses[1]) if len(args.misses) > 1 else 30
        shown = 0
        for c in cases:
            text = c["typos"].get(kind)
            if not text:
                continue
            clean, got = ans(c["id"], "clean", c["clean"]), ans(c["id"], kind, text)
            if clean["offers"] and top_key(tree, got) != top_key(tree, clean):
                shown += 1
                print(f"\n{c['id']}: {c['clean']!r}\n   typo  {text!r}  unmatched={got['unmatched']} reach={got['reach']}")
                print(f"   clean {A.tile(tree, clean['offers'][0])}")
                print(f"   typo  {A.tile(tree, got['offers'][0]) if got['offers'] else '(nothing)'}")
                if shown >= n:
                    break

    if args.set_floor:
        # A ceiling raised with a maintainer's go keeps its recorded reason: --set-floor moves the numbers, never the why.
        was = json.load(open(FLOOR)) if os.path.exists(FLOOR) else {}
        out = {"_comment": "The typo suite's floor (tools/apprentice-typos.py --set-floor), keywords only. "
                           "Set after a reviewed change; docs/APPRENTICE_REFRESH.md.",
               "tree": tree.digest(), "all": result["all"]}
        if was.get("ownerGo"):
            out["ownerGo"] = was["ownerGo"]
        with open(FLOOR, "w") as f:
            json.dump(out, f, indent=1, sort_keys=True)
            f.write("\n")
        print(f"floor written -> {os.path.relpath(FLOOR, A.REPO)}")
    if args.check:
        sys.exit(check(result["all"]))


if __name__ == "__main__":
    main()
