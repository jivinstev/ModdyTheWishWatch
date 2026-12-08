#!/usr/bin/env python3
"""modded_bank.py — how well the Builder's 🔍 Find and the Apprentice reach OTHER MODS' items, blocks and creatures.
    python3 tools/modded_bank.py fetch                 # the fleet's public jars, by sha1, into ~/.cache/moddy/fleet-public/
    python3 tools/modded_bank.py snapshot              # a content-index snapshot per jar -> build/modded-bank/
    python3 tools/modded_bank.py score [--json OUT] [--misses]
    python3 tools/modded_bank.py kinds [--misses]      # the go-to / what's-next bank
    python3 tools/modded_bank.py check                 # the floor (corpus/modded-bank/floor.json); exit 1 on a drop
    python3 tools/modded_bank.py show MOD              # what the snapshot holds for one mod (for writing wishes)
No game, no model, no tokens: this checkout's own Python twins, content_search.Index (the twin of
content/ContentIndex: what 🔍 Find answers) and apprentice_match.match (keywords only, the twin of
wishbuilder/Apprentice: the tiles a typed wish gets). The only thing it changes is WHAT IS INSTALLED: the committed
snapshot (vanilla + Moddy) plus one snapshot per fleet jar, as a player with those mods installed would have them.

THE FLEET (corpus/modded-bank/fleet.json): eight public content mods, each a public build fetched at run time from
its site's CDN and refused unless its sha1 is the manifest's. Nothing of a mod is committed: no jar, no lang file.
A SNAPSHOT is built from the jar's assets/<mod>/lang/en_us.json (so the loader and the Minecraft version do not
matter), in the content-index format ([id, kind, name], items then blocks then entities, as ContentIndexes.entries
walks the registries):
  * item.<mod>.<x>           -> ITEM (a spawn egg is left out, as ContentIndexes leaves it out);
  * block.<mod>.<x>          -> BLOCK, and an ITEM of the same name (its block item), unless it is a wall or potted
                                variant, which have no item;
  * entity.<mod>.<x>         -> MOB when a spawn egg names it (item.<mod>.<x>_spawn_egg, or an egg whose English name
                                is "<the entity's name> Spawn Egg"), or a subtitle gives it a hurt or death sound, or
                                live-overlay.json (measured against a live registry) calls it living; else ENTITY.
THE BANK (corpus/modded-bank/bank.jsonl): designed wishes, never a player's words. Each row: id, mod, cat, text (the
wish as typed), find (what he would type in 🔍 Find), page (creature | rule | event | item | supplies | turn), accept
(the ids that answer it; [] for a wish that is out of reach on purpose). Scored per row: find@1/5 (an accepted id in
Find's first 1/5 answers), any@1/5 (in the Apprentice's first 1/5 tiles, any page), page@1/5 (on the page the row
names), and for `out` rows clean@1 (the first tile names no fleet mod's thing).
THE KINDS BANK (kinds.jsonl): designed wishes for "go to" (page goto, accept place:<word> or dimension:<id>), "go to
my" (page mine) and "what's next" (page next, accept guide:next): hit@1/5 and clean@1.
CI runs `check` on every pull request (.github/workflows/ci.yml). A held-out half of each bank is kept elsewhere and
scored by hand; MODDED_BANK_DIR points this tool at another bank directory.
"""
import argparse
import gzip
import hashlib
import json
import os
import re
import subprocess
import sys
import zipfile

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BANK_DIR = os.environ.get("MODDED_BANK_DIR") or os.path.join(REPO, "corpus", "modded-bank")
FLEET = os.path.join(BANK_DIR, "fleet.json")
BANK = os.path.join(BANK_DIR, "bank.jsonl")
SEALED = os.path.join(BANK_DIR, "sealed.jsonl.gz")
KINDS = os.path.join(BANK_DIR, "kinds.jsonl")
KINDS_SEALED = os.path.join(BANK_DIR, "kinds-sealed.jsonl.gz")
# The new Builder kinds (A7): the page a row names -> the Builder kind whose tile answers it. A row's accept ids are
# that kind's FROM picks ("place:jungle"); "guide:next" accepts any tile of the guide kind.
KIND_PAGES = {"goto": "go_to", "next": "guide", "mine": "go_to"}
FLOOR = os.path.join(BANK_DIR, "floor.json")
OUT = os.path.join(REPO, "build", "modded-bank")
CACHE = os.path.expanduser(os.environ.get("MODDY_FLEET_CACHE", "~/.cache/moddy/fleet-public"))
PAGES = {   # page -> (Find's kinds, the tile prefixes and (kind, form, slot) that hold the thing there)
    "creature": (("MOB",), [("creature", "animal", "from", "mob:")]),
    "rule": (("MOB",), [("rule", "rule", "who", "mob:")]),
    "event": (("MOB",), [("event", "made_up", "what", "what:")]),
    "item": (("ITEM",), [("item", "made_up", "shape", "stock:")]),
    "supplies": (("ITEM",), [("supplies", "ready", "from", "item:")]),
    "turn": (("BLOCK",), [("item", "made_up", "turn_from", "turnfrom:found:"), ("item", "made_up", "turn_to", "turnto:found:")]),
}
PREFIXES = ("mob:", "what:", "item:", "stock:", "turnfrom:found:", "turnto:found:", "ingredient:")
# Living things the lang file cannot show, MEASURED against a live 26.2 registry (README, "Cross-check").
LIVE_OVERLAY = os.path.join(BANK_DIR, "live-overlay.json")
LIVING = set(json.load(open(LIVE_OVERLAY))["mob"]) if os.path.exists(LIVE_OVERLAY) else set()
NO_ITEM = re.compile(r"(^|_)(wall|potted)_|^potted_")


# ── the fleet ────────────────────────────────────────────────────────────────────────────────────────────────────
def fleet():
    with open(FLEET) as f:
        return json.load(f)


def sha1(path):
    h = hashlib.sha1()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def jar_path(row, fl=None):
    """The jar from the cache, refused unless its sha1 is the manifest's."""
    cached = os.path.join(CACHE, row["sha1"] + ".jar")
    if os.path.exists(cached) and sha1(cached) == row["sha1"]:
        return cached
    return None


def fetch():
    import urllib.request
    fl = fleet()
    os.makedirs(CACHE, exist_ok=True)
    for row in fl["mods"]:
        if jar_path(row):
            continue
        dest = os.path.join(CACHE, row["sha1"] + ".jar")
        req = urllib.request.Request(row["url"], headers={"User-Agent": "moddy-modded-bank (CI test fetch)"})
        try:
            with urllib.request.urlopen(req, timeout=120) as r, open(dest + ".part", "wb") as f:
                f.write(r.read())
        except OSError as e:
            sys.exit(f"modded_bank: could not fetch {row['modid']} from {row['url']}: {e}")
        if sha1(dest + ".part") != row["sha1"]:
            os.remove(dest + ".part")
            sys.exit(f"modded_bank: {row['modid']} from {row['url']} is not sha1 {row['sha1']}")
        os.replace(dest + ".part", dest)
        print(f"fetched {row['modid']} ({row['site']})")
    print(f"fleet: {len(fl['mods'])} jars present, sha1 checked")


# ── snapshots ────────────────────────────────────────────────────────────────────────────────────────────────────
def mod_name(toml):
    m = re.search(r'displayName\s*=\s*"([^"]*)"', toml)
    return m.group(1) if m else ""


def snapshot_of(jar, modid):
    """(modid, display name, [[id, kind, name], ...]) from one jar's English lang file, whatever its loader."""
    z = zipfile.ZipFile(jar)
    names = z.namelist()
    toml = next((z.read(n).decode("utf-8", "replace") for n in ("META-INF/neoforge.mods.toml", "META-INF/mods.toml")
                 if n in names), "")
    if not toml and "fabric.mod.json" in names:
        toml = 'displayName = "' + json.loads(z.read("fabric.mod.json")).get("name", "") + '"\n'
    try:
        lang = json.loads(z.read(f"assets/{modid}/lang/en_us.json").decode("utf-8"))
    except KeyError:
        lang = {}
    def keys(prefix):
        out = {}
        for k, v in lang.items():
            parts = k.split(".")
            if len(parts) == 3 and parts[0] == prefix and parts[1] == modid and isinstance(v, str) and v.strip():
                out[parts[2]] = v.strip()
        return out
    items, blocks, ents = keys("item"), keys("block"), keys("entity")
    eggs = {k[:-len("_spawn_egg")] for k in items if k.endswith("_spawn_egg")}
    # A living thing with no egg (a boss, mostly) still has a hurt or death sound: subtitles.<..>.<path>[._]hurt|death|die
    voiced = set()
    for k in lang:
        m = re.match(r"subtitles\.(?:[a-z0-9_]+\.)*?([a-z0-9_]+?)[._](?:hurt|death|die)$", k)
        if m:
            voiced.add(m.group(1))
    egg_names = {" ".join(v.lower().split())[:-len(" spawn egg")] for k, v in items.items() if k.endswith("_spawn_egg") and v.lower().endswith(" spawn egg")}
    entries = []
    for k, v in items.items():
        if not k.endswith("_spawn_egg"):
            entries.append([f"{modid}:{k}", "ITEM", v])
    for k, v in blocks.items():
        if not NO_ITEM.search(k) and k not in items:
            entries.append([f"{modid}:{k}", "ITEM", v])
    for k, v in blocks.items():
        entries.append([f"{modid}:{k}", "BLOCK", v])
    for k, v in ents.items():
        living = k in eggs or " ".join(v.lower().split()) in egg_names or k in voiced or (modid + ":" + k) in LIVING
        entries.append([f"{modid}:{k}", "MOB" if living else "ENTITY", v])
    return modid, mod_name(toml) or modid, entries


CORE_DIR = None   # --core: score a core checkout (a pull request's) instead of the pinned one


def use_core():
    """This checkout's own Python twins (tools/), or --core's."""
    tools = os.path.join(os.path.abspath(CORE_DIR), "tools") if CORE_DIR else os.path.dirname(os.path.abspath(__file__))
    if not os.path.exists(os.path.join(tools, "apprentice_match.py")):
        sys.exit(f"modded_bank: no Apprentice tools in {tools}")
    while tools in sys.path:
        sys.path.remove(tools)
    sys.path.insert(0, tools)


def core_snapshot():
    use_core()
    import content_search
    with open(content_search.SNAPSHOT) as f:
        return json.load(f)["entries"]


def snapshot(quiet=False):
    fl = fleet()
    os.makedirs(os.path.join(OUT, "snapshots"), exist_ok=True)
    combined, mods = list(core_snapshot()), {}
    for row in fl["mods"]:
        jar = jar_path(row)
        if not jar:
            sys.exit(f"modded_bank: {row['modid']} is not here at sha1 {row['sha1']}: python3 tools/modded_bank.py fetch")
        modid, name, entries = snapshot_of(jar, row["modid"])
        mods[modid] = {"name": name, "url": row["url"], "entries": len(entries)}
        with open(os.path.join(OUT, "snapshots", modid + ".json"), "w") as f:
            json.dump({"_comment": f"{row['url']} (sha1 {row['sha1']}), built by tools/modded_bank.py from its lang file",
                       "mod": modid, "name": name, "entries": entries}, f, indent=0)
        combined += entries
    with open(os.path.join(OUT, "content-index.json"), "w") as f:
        json.dump({"_comment": "core snapshot + the fleet (tools/modded_bank.py)", "entries": combined}, f)
    with open(os.path.join(OUT, "mods.json"), "w") as f:
        json.dump(mods, f, indent=1)
    if not quiet:
        for m, d in mods.items():
            print(f"  {m:30} {d['entries']:5} entries  {d['name']}")
        print(f"combined: {len(combined)} entries -> {os.path.relpath(os.path.join(OUT, 'content-index.json'), REPO)}")
    return combined, mods


# ── the bank ─────────────────────────────────────────────────────────────────────────────────────────────────────
def bank(split="dev"):
    rows = []
    if split in ("dev", "all") and os.path.exists(BANK):
        with open(BANK) as f:
            rows += [json.loads(l) for l in f if l.strip()]
    if split in ("sealed", "all") and os.path.exists(SEALED):
        with gzip.open(SEALED, "rt") as f:
            rows += [json.loads(l) for l in f if l.strip()]
    return rows


def kinds_bank(split="dev"):
    rows = []
    if split in ("dev", "all") and os.path.exists(KINDS):
        with open(KINDS) as f:
            rows += [json.loads(l) for l in f if l.strip()]
    if split in ("sealed", "all") and os.path.exists(KINDS_SEALED):
        with gzip.open(KINDS_SEALED, "rt") as f:
            rows += [json.loads(l) for l in f if l.strip()]
    return rows


def on_kind(pick, page, accept):
    if pick.get("kind") != KIND_PAGES[page]:
        return False
    if "guide:next" in accept:
        return True
    return any(v in accept for v in pick.get("picks", {}).get("from", []))


def score_kinds(split, out=None, misses=False, quiet=False):
    """A7: do typed words reach the new kinds? hit@1 / hit@5 (the accepted pick of the row's kind among the first 1 / 5
    tiles) and, for a row that must NOT be that kind, clean@1 (the first tile is another kind, or none)."""
    combined, _mods = snapshot(quiet=True)
    _ix, A, M = install(combined)
    tree = A.load_tree()
    rows = kinds_bank(split)
    if not rows:
        sys.exit(f"modded_bank: no {split} rows in the kinds bank")
    results = []
    for r in rows:
        offers = M.match(tree, r["text"])["offers"]
        res = {"id": r["id"], "cat": r["cat"], "page": r["page"], "tiles": [json.dumps(o, sort_keys=True) for o in offers[:3]]}
        accept = set(r["accept"])
        if r["page"] == "mine":
            # "go to my ..." is no tile either: the words name one of his own things (apprentice_lib.visit_target)
            said = getattr(A, "visit_target", lambda _t: None)(r["text"])
            if accept:
                res["hit@1"] = res["hit@5"] = said in accept
            else:
                res["clean@1"] = not said
        elif r["page"] == "next":
            # the guide is no tile: the whole wish is read as the question, before any page (ApprenticeGuide.asks)
            asked = bool(getattr(A, "asks_next", lambda _t: False)(r["text"]))
            if accept:
                res["hit@1"] = res["hit@5"] = asked
            else:
                res["clean@1"] = not asked
        elif accept:
            res["hit@1"] = bool(offers) and on_kind(offers[0], r["page"], accept)
            res["hit@5"] = any(on_kind(o, r["page"], accept) for o in offers[:5])
        else:
            res["clean@1"] = not offers or offers[0].get("kind") != KIND_PAGES[r["page"]]
        results.append(res)
    report = {"core": core_commit(), "split": split, "rows": len(results), "by_cat": {}}
    for cat in sorted({r["cat"] for r in results}) + ["TOTAL"]:
        rs = [r for r in results if cat in ("TOTAL", r["cat"])]
        reach = [r for r in rs if "hit@1" in r]
        outs = [r for r in rs if "clean@1" in r]
        row = {"n": len(rs), "hit@1": sum(r["hit@1"] for r in reach), "hit@5": sum(r["hit@5"] for r in reach),
               "n_reach": len(reach), "clean@1": sum(r["clean@1"] for r in outs), "n_out": len(outs)}
        report["by_cat"][cat] = row
        if not quiet:
            print(f"  {cat:16} {row['n']:3}  hit@1 {row['hit@1']}/{row['n_reach']}  hit@5 {row['hit@5']}/{row['n_reach']}"
                  + (f"  clean@1 {row['clean@1']}/{row['n_out']}" if outs else ""))
    if misses:
        if split != "dev":
            sys.exit("modded_bank: --misses reads the dev split only (the sealed half's misses are never read)")
        for r in results:
            if r.get("hit@1") is False or r.get("clean@1") is False:
                print(f"MISS {r['id']:8} {r['cat']:15} tiles {r['tiles'][:2]}")
    if out:
        os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
        with open(out, "w") as f:
            json.dump(report, f, indent=1, sort_keys=True)
    return report


def install(combined):
    """Point the core's twins at the fleet: content_search, apprentice_lib and apprentice_match all read it."""
    use_core()
    import apprentice_lib as A
    import apprentice_match as M
    import content_search
    ix = content_search.Index([tuple(e) for e in combined])
    M._CONTENT_IX = ix
    A._CONTENT = {}
    for i, k, n in combined:
        A._CONTENT.setdefault((k, i), n)
    return ix, A, M


def ids_of(pick):
    """Every installed-thing id a tile names, with the (kind, form, slot) it sits in."""
    out = []
    for slot, vals in pick.get("picks", {}).items():
        for v in vals:
            v = str(v)
            for p in PREFIXES:
                if v.startswith(p) and ":" in v[len(p):]:
                    out.append((v[len(p):], (pick["kind"], pick["form"], slot), p))
    return out


def on_page(pick, page, accept):
    for cid, where, prefix in ids_of(pick):
        if cid in accept and any(where == (k, f, s) and prefix == p for k, f, s, p in PAGES[page][1]):
            return True
    return False


def score_rows(rows, ix, A, M, tree, fleet_ns):
    results = []
    for r in rows:
        accept = set(r["accept"])
        kinds = PAGES[r["page"]][0]
        found = [h["id"] for h in ix.search(r["find"], kinds, 9)] if r.get("find") else []
        page = M.match(tree, r["text"])
        offers = page["offers"]
        named = [[cid for cid, _w, _p in ids_of(o)] for o in offers]
        res = {"id": r["id"], "mod": r["mod"], "cat": r["cat"], "split": r["split"], "page": r["page"],
               "find_top": found[:5], "tiles": [M.A.pick_key(o) if hasattr(M, "A") else json.dumps(o, sort_keys=True) for o in offers[:5]]}
        if accept:
            res["find@1"] = bool(found[:1]) and found[0] in accept
            res["find@5"] = any(x in accept for x in found[:5])
            res["any@1"] = bool(named[:1]) and any(c in accept for c in named[0])
            res["any@5"] = any(c in accept for n in named[:5] for c in n)
            res["page@1"] = bool(offers) and on_page(offers[0], r["page"], accept)
            res["page@5"] = any(on_page(o, r["page"], accept) for o in offers[:5])
            if r["cat"] == "collision":
                res["all@5"] = accept <= {c for n in named[:5] for c in n}
        else:
            res["clean@1"] = not any(c.split(":", 1)[0] in fleet_ns for c in (named[0] if named else []))
        results.append(res)
    return results


METRICS = ("find@1", "find@5", "any@1", "any@5", "page@1", "page@5")


def table(results, key):
    groups = {}
    for r in results:
        groups.setdefault(r[key], []).append(r)
    lines = [f"  {key:16} {'n':>3} " + " ".join(f"{m:>7}" for m in METRICS) + "  out:clean@1"]
    summary = {}
    for g in sorted(groups):
        rs = groups[g]
        scored = [r for r in rs if "find@1" in r]
        outs = [r for r in rs if "clean@1" in r]
        row = {"n": len(rs), "n_reach": len(scored)}
        for m in METRICS:
            row[m] = sum(1 for r in scored if r[m])
        row["clean@1"] = sum(1 for r in outs if r["clean@1"])
        row["n_out"] = len(outs)
        summary[g] = row
        lines.append(f"  {g:16} {len(rs):3} " + " ".join(
            f"{row[m]:3}/{len(scored):<3}" for m in METRICS) + (f"  {row['clean@1']}/{len(outs)}" if outs else ""))
    return lines, summary


def score(split, out=None, misses=False, quiet=False):
    combined, mods = snapshot(quiet=True)
    ix, A, M = install(combined)
    tree = A.load_tree()
    fleet_ns = {m for m, d in mods.items()}
    rows = bank(split)
    if not rows:
        sys.exit(f"modded_bank: no {split} rows in the bank")
    results = score_rows(rows, ix, A, M, tree, fleet_ns)
    report = {"core": core_commit(), "split": split, "rows": len(results)}
    for key in ("mod", "cat", "page"):
        lines, summary = table(results, key)
        report["by_" + key] = summary
        if not quiet:
            print("\n".join(lines))
            print()
    total = table([dict(r, all="all") for r in results], "all")[1]["all"]
    report["total"] = total
    if not quiet:
        print("  TOTAL " + " ".join(f"{m} {total[m]}/{total['n_reach']}" for m in METRICS)
              + f"  clean@1 {total['clean@1']}/{total['n_out']}")
    if misses:
        if split != "dev":
            sys.exit("modded_bank: --misses reads the dev split only (the sealed half's misses are never read)")
        for r in results:
            if "find@1" in r and not (r["find@1"] and r["page@1"]):
                print(f"MISS {r['id']:10} {r['cat']:10} find {r['find_top'][:3]}  tiles {r['tiles'][:2]}")
            if "clean@1" in r and not r["clean@1"]:
                print(f"DIRTY {r['id']:10} tiles {r['tiles'][:2]}")
    if out:
        os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
        with open(out, "w") as f:
            json.dump(report, f, indent=1, sort_keys=True)
    return report


def core_commit():
    root = os.path.abspath(CORE_DIR) if CORE_DIR else REPO
    r = subprocess.run(["git", "-C", root, "rev-parse", "HEAD"], capture_output=True, text=True)
    return {"commit": r.stdout.strip() or None, "src": root}


def check():
    """Every committed floor number (by mod and by category, dev and sealed totals) must hold."""
    with open(FLOOR) as f:
        floor = json.load(f)
    bad = []
    for split in ("dev", "sealed"):
        if split not in floor:
            continue
        rep = score(split, quiet=True)
        for section in ("by_mod", "by_cat"):
            for g, want in floor[split].get(section, {}).items():
                have = rep[section].get(g)
                for m, v in want.items():
                    got = (have or {}).get(m, 0)
                    if got < v:
                        bad.append(f"{split} {section[3:]} {g} {m}: {got} < floor {v}")
        for m, v in floor[split].get("total", {}).items():
            if rep["total"].get(m, 0) < v:
                bad.append(f"{split} TOTAL {m}: {rep['total'].get(m, 0)} < floor {v}")
        t = rep["total"]
        print(f"modded-bank {split}: " + " ".join(f"{m} {t[m]}/{t['n_reach']}" for m in METRICS)
              + f" clean@1 {t['clean@1']}/{t['n_out']}")
    for split, key in (("dev", "kinds_dev"), ("sealed", "kinds_sealed")):   # A7: the new kinds
        if key not in floor:
            continue
        rep = score_kinds(split, quiet=True)
        for g, want in floor[key].items():
            have = rep["by_cat"].get(g, {})
            for m, v in want.items():
                if have.get(m, 0) < v:
                    bad.append(f"kinds {split} {g} {m}: {have.get(m, 0)} < floor {v}")
        t = rep["by_cat"]["TOTAL"]
        print(f"modded-bank kinds {split}: hit@1 {t['hit@1']}/{t['n_reach']} hit@5 {t['hit@5']}/{t['n_reach']}"
              f" clean@1 {t['clean@1']}/{t['n_out']}")
    for b in bad:
        print("DROPPED " + b)
    if bad:
        print("modded_bank: a floor dropped. Read `python3 tools/modded_bank.py score --misses` (dev only).")
        sys.exit(1)
    print("modded_bank: every floor holds")


def show(mod):
    combined, mods = snapshot(quiet=True)
    for i, k, n in combined:
        if i.startswith(mod + ":") and k in ("MOB", "ENTITY", "ITEM") and not (k == "ITEM" and len(sys.argv) < 4):
            print(f"{k:6} {i:55} {n}")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("cmd", choices=["fetch", "snapshot", "score", "kinds", "check", "show"])
    ap.add_argument("arg", nargs="*")
    ap.add_argument("--split", default="dev", choices=["dev", "sealed", "all"])
    ap.add_argument("--json")
    ap.add_argument("--misses", action="store_true")
    ap.add_argument("--core", help="another core checkout to score instead of this one")
    a = ap.parse_args()
    global CORE_DIR
    CORE_DIR = a.core
    if a.cmd == "fetch":
        fetch()
    elif a.cmd == "snapshot":
        snapshot()
    elif a.cmd == "score":
        score(a.split, a.json, a.misses)
    elif a.cmd == "kinds":
        score_kinds(a.split, a.json, a.misses)
    elif a.cmd == "check":
        check()
    else:
        show(a.arg[0])


if __name__ == "__main__":
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    main()
