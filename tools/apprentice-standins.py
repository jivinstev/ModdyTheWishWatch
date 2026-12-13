#!/usr/bin/env python3
"""apprentice-standins.py — which of a Builder pick's words only reach a STAND-IN (collaborate mode).

    apprentice-standins.py classify [--jobs 6]   # classify every pick whose words changed since the file was written
    apprentice-standins.py check                 # free: every pick of the tree is classified; non-zero if not
    apprentice-standins.py show [--near]         # the file, readable

Why. The Builder lists words that reach a pick that is only CLOSE to what they name, on purpose: "tiger" makes the
Lion, "orca" the Big Blue Whale, "double jump" the super-jump boots, "follows me" a Friendly creature (which never
follows). For a Crafter that is right: the closest thing is the best he can have. For a Magician in the collaborate
mode (docs/APPRENTICE_REFRESH.md) it is the difference between "the Apprentice has it" and "the Apprentice has
something like it", and only the first may put the Apprentice's make ahead of the Magician.

The file, src/main/resources/apprentice/standins.json, is read by the Java matcher (wishbuilder/ApprenticeConfidence)
and its Python twin (tools/apprentice_match.py `confidence`):

    {"picks": {"<slot>|<entry id>": {"words": [every word classified], "near": [the stand-ins]}}}

**A word not in a pick's "words" is untrusted and counts as NEAR.** That is how the collaborate mode keeps up with the
tree: a pick added or reworded tomorrow is never treated as sure until this tool has classified it, which
tools/apprentice-refresh.sh does (a few cents a refresh). The pick's own label is always exact. Sizes, counts and the
other step slots ("huge", "three") are never stand-ins and are not in the file.

The classifier is an offline model (claude-sonnet-5-5, the judge's model), cached by the pick's words: a pick whose
words did not change is never asked again. A word is NEAR when a child who typed it would be getting something
different from what he named — a different animal, a weaker or other effect, a look that is not the one he said.
"""
import argparse
import concurrent.futures as cf
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import apprentice_lib as A  # noqa: E402
import apprentice_match as M  # noqa: E402

FILE = os.path.join(A.REPO, "src", "main", "resources", "apprentice", "standins.json")
MODEL = "claude-sonnet-5-5"
BATCH = 25

SYSTEM = """You help a Minecraft "wish builder" for children aged 6-10 tell an EXACT word from a STAND-IN.

The builder offers fixed picks (a creature body, a part, a power, a colour scheme, an item effect, a building...).
Each pick lists words children use for it. Some of those words name the pick itself; others name something
DIFFERENT that the pick only stands in for, because the builder has nothing closer.

For each word decide: if a child typed this word in a wish and got this pick, would they be getting what they named?
- EXACT: the word names this pick, a synonym, a plural, a nickname, a common spelling, or a word a child uses for
  exactly this thing. "kitty" for Cat. "lion tail" for A lion tail. "jump high" for super jump. "red" for a Red scheme.
- NEAR: the word names a different thing, a different animal or species, a different effect, a stronger or other
  ability, or something the pick does not do. "tiger" for Lion. "orca" for Big Blue Whale. "puffin" for Penguin.
  "double jump" for super jump (a jump higher, not a second jump in the air). "follows me" for a Friendly temper
  (Friendly never attacks and wanders nearby; it does NOT follow, fetch, carry or guard). "antlers" for horns.
  "race car" for a plain Car is EXACT only if the car really is that; "fire truck" for a Red Pickup Truck is NEAR.
- A broader word that covers this pick among others ("bird" for Penguin, "horns" for Antlers, "cat" for Lion) is
  NEAR: the child may have meant another member.
- A word that is the name of a different Minecraft mob, animal or item (phantom, skeleton, zombie, creeper, enderman,
  slime, wither, blaze, villager, diamond, emerald, iron block…) is NEAR for any pick that is not exactly that thing:
  a child who names a Minecraft thing means the real one.
- "pet" for a temper or a creature is NEAR: a child who asks for a pet often expects it to follow them, which a
  temper does not do.
A pick does only what its label says. Judge the word, not whether the pick is good.

Answer with JSON only: {"<pick key>": ["near word", ...], ...} listing ONLY the NEAR words for each pick (an empty
list when every word is exact). Copy each word exactly as given."""


def picks_of(tree):
    """Every classifiable pick: {key: {"label", "kind", "slot", "words"}}. Step slots are left out (never stand-ins)."""
    out = {}
    for k in tree.data["kinds"]:
        for f in k["forms"]:
            for s in f["slots"]:
                if s["steps"]:
                    continue
                for e in s["entries"]:
                    key = f"{s['id']}|{e['id']}"
                    words = sorted({M.parse_word(w)[0] for w in e["words"] if M.parse_word(w)[0]})
                    have = out.setdefault(key, {"label": e["label"], "kinds": [], "slot": s["id"], "words": []})
                    have["kinds"].append(k["label"] if "label" in k else k["id"])
                    have["words"] = sorted(set(have["words"]) | set(words))
    return out


def load():
    if not os.path.exists(FILE):
        return {"picks": {}}
    with open(FILE) as f:
        return json.load(f)


def save(data):
    data["_comment"] = ("Which of a Builder pick's words only reach a stand-in (docs/APPRENTICE_REFRESH.md, collaborate mode). "
                        "GENERATED by tools/apprentice-standins.py classify; never edit by hand. A word missing from a "
                        "pick's 'words' is untrusted and counts as near.")
    data["model"] = MODEL
    data["picks"] = dict(sorted(data["picks"].items()))
    os.makedirs(os.path.dirname(FILE), exist_ok=True)
    with open(FILE, "w") as f:
        json.dump(data, f, indent=1, sort_keys=True, ensure_ascii=False)
        f.write("\n")


def stale(tree, data):
    have = data["picks"]
    return {k: p for k, p in picks_of(tree).items()
            if k not in have or sorted(have[k]["words"]) != p["words"]}


def classify_batch(batch):
    lines = []
    for key, p in batch:
        lines.append(json.dumps({"key": key, "label": p["label"], "slot": p["slot"], "for": sorted(set(p["kinds"])),
                                 "words": p["words"]}, ensure_ascii=False))
    prompt = "Picks, one JSON object a line:\n" + "\n".join(lines)
    last = None
    for _ in range(3):
        try:
            text, usd = A.ask(MODEL, SYSTEM, prompt, timeout=600)
            got = A.json_block(text)
            out = {}
            for key, p in batch:
                near = [w for w in got.get(key, []) if w in p["words"]]
                out[key] = {"words": p["words"], "near": sorted(set(near))}
            return out, usd
        except Exception as e:      # a bad answer is retried, never written as "all exact"
            last = e
    raise last


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("cmd", choices=["classify", "check", "show"])
    ap.add_argument("--jobs", type=int, default=6)
    ap.add_argument("--near", action="store_true")
    ap.add_argument("--all", action="store_true", help="classify every pick again (after the prompt changes)")
    args = ap.parse_args()
    tree = A.load_tree()
    data = load()
    if args.cmd == "check":
        todo = stale(tree, data)
        if todo:
            print(f"{len(todo)} picks are not classified (their words count as stand-ins until they are): "
                  f"{', '.join(sorted(todo)[:8])}{' …' if len(todo) > 8 else ''}\n"
                  f"  python3 tools/apprentice-standins.py classify")
            sys.exit(1)
        print(f"standins: all {len(data['picks'])} picks classified")
        return
    if args.cmd == "show":
        for k, p in sorted(data["picks"].items()):
            if p["near"] or not args.near:
                print(f"{k:50} near={p['near']}")
        return
    todo = sorted((picks_of(tree) if args.all else stale(tree, data)).items())
    batches = [todo[i:i + BATCH] for i in range(0, len(todo), BATCH)]
    print(f"{len(todo)} picks to classify in {len(batches)} calls")
    spent = 0.0
    with cf.ThreadPoolExecutor(args.jobs) as ex:
        for got, usd in ex.map(classify_batch, batches):
            data["picks"].update(got)
            spent += usd
    # Picks the tree no longer has are dropped, so the file is exactly today's tree.
    live = picks_of(tree)
    data["picks"] = {k: v for k, v in data["picks"].items() if k in live}
    save(data)
    near = sum(len(p["near"]) for p in data["picks"].values())
    words = sum(len(p["words"]) for p in data["picks"].values())
    print(f"classified; {near} of {words} words are stand-ins; ${spent:.2f} -> {os.path.relpath(FILE, A.REPO)}")


if __name__ == "__main__":
    main()
