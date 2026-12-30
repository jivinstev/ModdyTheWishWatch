#!/usr/bin/env python3
"""apprentice-sensitivity.py — does ONE added phrase change the Apprentice's answer correctly?

The back-test asks whether whole wishes land. This asks the narrower question the owner put: he wishes "a unicorn"
and it is found; he adds "with wings". How often is the wings pick ADDED, and the unicorn KEPT?

A case is a BASE wish the matcher already reads exactly (checked when the corpus is built, so a miss here is the
modifier's and not the base's), plus ONE modifier that names ONE more Builder pick. The expected answer is known by
construction (the base's picks plus that pick), so nothing here is judged by a model.

Two tiers, because they fail for different reasons:
  own    the modifier is said with a word the Builder already lists for that pick  -> does the ENGINE compose it?
  para   the modifier was written by a model that never saw the vocabulary         -> does it know the WORDS?

    apprentice-sensitivity.py paraphrase [--model M]   # once, cents: corpus/apprentice/sensitivity/paraphrases.json
    apprentice-sensitivity.py paraphrase --fresh --model M2   # a second, BLIND set by another model: never mined
    apprentice-sensitivity.py build                    # deterministic: corpus/apprentice/sensitivity/cases.jsonl
    apprentice-sensitivity.py run [--json OUT] [--misses N] [--slot S] [--tier T]
    apprentice-sensitivity.py varied                   # cents: VARIED test clauses for picks that have none (never trained on)
    apprentice-sensitivity.py check [--java JAVA.json] [--set-floor]   # the gate: Java == reference, own-words floor
    apprentice-sensitivity.py record                   # after a tree change: re-measure and record the floors

Needs build/builder-tree.json (./gradlew test --tests '*BuilderTreeTest'). The matcher is the Python reference,
which the gate holds equal to the Java one that ships.
"""
import argparse
import collections
import hashlib
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import apprentice_lib as A  # noqa: E402
import apprentice_match as M  # noqa: E402

HOME = os.path.join(A.HOME, "sensitivity")
PARA = os.path.join(HOME, "paraphrases.json")
# A second set, by a different model, written AFTER the words were tuned and never mined: the blind number.
FRESH = os.path.join(HOME, "paraphrases-fresh.json")
# A third set, independent of both (another model, a messy child's voice). NEVER mined. The one to trust:
# the first set's four clauses came from one model pass and share words, so learning from two flatters the other two.
VARIED = os.path.join(HOME, "varied.json")
CASES = os.path.join(HOME, "cases.jsonl")

# The slots a wish is BUILT on (a base names these), and how a base says them. Every other slot is a modifier.
ANCHOR = {("item", "made_up"): ("shape", "power"), ("event", "made_up"): ("motion",), ("rule", "rule"): ("when", "does"),
          ("machine", "composed"): ("look", "snack_powers"), ("magic_block", "made_up"): ("power", "trigger")}
# How a modifier of each slot is said with one of the pick's own words. {b} the base wish, {w} the word.
OWN = {
    "parts": ["{b} with {w}", "{b} and {w}", "{b} that has {w}"],
    "powers": ["{b} that {w}", "{b} and it {w}", "{b} {w}"],
    "abilities": ["{b} that {w}", "{b} and it {w}", "{b} with {w}"],
    "snack_powers": ["{b} and {w}", "{b} with {w}"],
    "temper": ["{b} that is {w}", "a {w} {b}", "{b} {w}"],
    "scheme": ["{b} in {w}", "{w} {b}", "{b} but make it {w}"],
    "size": ["{w} {b}", "{b} but {w}", "{b} make it {w}"],
    "count": ["{w} {b}", "{b} {w} of them"],
    "strength": ["{w} {b}", "{b} make it {w}"],
    "fill": ["{b} {w}", "{b} that gives {w}"],
    "ingredient": ["{b} from {w}", "{b} that needs {w}", "{b} made with {w}"],
    "what": ["{b} of {w}", "{b} {w}"],
    "who": ["{b} for {w}", "{b} {w}"],
    "foe": ["{b} that {w}", "{b} and it {w}"],   # #445: its words carry the fight verb ("fights zombies")
    "material": ["{b} made of {w}", "{w} {b}", "{b} that is {w}"],
    "outside": ["{b} with {w}", "{b} and {w}", "{b} that has {w}"],
    "roof": ["{b} with {w}", "{b} and {w}", "{b} that has {w}"],
    "windows": ["{b} with {w}", "{b} and {w}", "{b} that has {w}"],
    "floors": ["{b} with {w}", "{w} {b}"],
    "background": ["{b} on {w}", "{b} with {w}", "{b} and {w} behind it"],
    "frame": ["{w} {b}", "{b} as a {w}"],
    "amount": ["{w} {b}", "{b} {w} of them"],   # 2182: how many supplies ("sixteen torches")
    "mobsize": ["{w} {b}", "a {w} {b}", "{b} but {w}"],   # 2258: a real creature's named size ("a giant skeleton")
    "acts": ["{b} that is {w}", "a {b} that is {w}", "{b} {w}"],   # 2402: how a real creature acts ("a wolf that is my friend")
    "turn_from": ["{b} from {w}", "{b} {w}", "{b} that changes {w}"],   # 2216: what "Turn things into..." changes
    "turn_to": ["{b} into {w}", "{b} to {w}", "{b} so it becomes {w}"],   # 2216: ...and into what
    "path": ["{b} that {w}", "{b} and it {w}", "{b} {w}"],   # how a twister moves ("that follows me")
    "wreck": ["{b} that {w}", "{b} but {w}", "a {w} {b}"],   # what it spares ("that doesnt break my house")
    "speed": ["{b} that is {w}", "a {w} {b}", "{b} that {w}"],   # 2242 step 6: how fast a creature goes ("a fast cat")
    "detail": ["a {w} {b}", "{b} but {w}", "{b} make it {w}"],   # a creature made detailed ("a really detailed cat")
    "itemlook": ["{b} that looks like a {w}", "{b} shaped like a {w}", "{b} like a {w}"],   # 2250: a made-up item's look
    # : what an item or a magic block does, when a magic block does it, what a rule does
    "power": ["{b} that {w}", "{b} and it {w}", "{b} with {w}"],
    "trigger": ["{b} {w}", "{b} that works {w}"],
    "does": ["{b} {w}", "{b} and {w}"],
    # when a rule fires: first in its form, said in a clause all the same
    "when": ["{b} {w}", "{w} {b}", "{b} every time {w}"],
}


# A slot no base of its own form can take, with the reason and where it is tested instead. Only for a slot whose picks
# go with things its form's base list does not hold; each entry names the test that covers it.
NO_BASE = {
    ("creature", "animal", "foe"): "#452: whom a game mob fights; the animal form's own bases are farm animals, which "
                                   "cannot fight, so it is said with a creature found by name ('a wolf that fights "
                                   "zombies'): GameMobGuardAndFightsTest, ApprenticeReachTest",
}


def uncovered(tree, rows):
    """What the corpus cannot test, by name: a slot a wish can add to that has NO way to be said in its own
    words (no OWN template), and a slot of a form with no case at all. Both were true of every building slot the
    day buildings got their own picks, and nothing said so."""
    have = collections.Counter((r["kind"], r["form"], r["slot"]) for r in rows)
    out = []
    for kind in tree.data["kinds"]:
        for form in kind["forms"]:
            slots = []
            for slot, _e in modifiers(form, kind["id"]):
                if slot["id"] not in slots:
                    slots.append(slot["id"])
            for sid in slots:
                where = f"{kind['id']}/{form['id']}/{sid}"
                if sid not in OWN:
                    out.append(f"{where}: no OWN template, so its own words are never tested  ->  add \"{sid}\" to OWN in tools/apprentice-sensitivity.py")
                elif not have[kind["id"], form["id"], sid] and (kind["id"], form["id"], sid) not in NO_BASE:
                    out.append(f"{where}: no sensitivity case at all  ->  ./tools/apprentice-refresh.sh --from corpus (or the slot has no base it fits: see `build`)")
    return out
PER_SLOT = 3          # bases each (kind, slot, entry) is tried on, per tier
BASES = 14            # plain bases per form
SEED = "apprentice-sensitivity-1"


def rnd(*parts):
    """A stable number from the parts: the corpus is the same on every machine."""
    return int(hashlib.sha256(("|".join(str(p) for p in (SEED,) + parts)).encode()).hexdigest()[:12], 16)


def tune_clauses(key):
    """Which two of a pick's four clauses are its tune half. Balanced over clause position on purpose: the model
    writes its plainest clause first ("with wings") and its most descriptive last, so "clauses 0 and 1" scored
    90.9% against 66.0% for "2 and 3" before a single word was learned (measured 2026-11-10)."""
    return (0, 2) if rnd("half", key) % 2 == 0 else (1, 3)


def word(entry, n=0):
    # A word that also picks elsewhere ("a magic furnace" is the furnace AND ores) says more than its own pick, so it is
    # never the one-pick modifier; it is used only by an entry that has no other.
    ws = [M.parse_word(w)[0] for w in entry.get("words", []) if ">" not in w] \
        or [M.parse_word(w)[0] for w in entry.get("words", [])]
    return ws[n % len(ws)] if ws else None


def exact(tree, text, pick):
    got = M.match(tree, text)
    return bool(got["offers"]) and A.pick_key(A.filled(tree, got["offers"][0])) == A.pick_key(A.filled(tree, pick))


KEYWORD_ONLY = A.keyword_only()


def anchors(kind, form):
    return ANCHOR.get((kind, form), ("from",))


# A base made only to give a slot room tests that slot alone: every other pick
# keeps exactly the cases it had, so a before/after on the picks tested before compares like with like.
ONLY_FOR = {}


def _for(kind_id, form_id, text, slot_id):
    only = ONLY_FOR.get((kind_id, form_id, text))
    return only is None or slot_id == only or (isinstance(only, list) and slot_id in only)


def base_picks(tree, kind, form):
    """Plain bases for one form: its anchor picks only, each said with its first word, kept only if read exactly."""
    slots = {s["id"]: s for s in form["slots"]}
    names = anchors(kind["id"], form["id"])
    out = []
    lead = slots[names[0]]["entries"]
    order = sorted(range(len(lead)), key=lambda i: rnd(kind["id"], form["id"], "base", lead[i]["id"]))
    for i in order:
        picks, words_ = {names[0]: [lead[i]["id"]]}, [word(lead[i])]
        ok = words_[0] is not None
        for other in names[1:]:
            fits = [e for e in slots[other]["entries"] if word(e)
                    and not A.problems(tree, {"kind": kind["id"], "form": form["id"], "picks": {**picks, other: [e["id"]]}})]
            if not fits:
                ok = False
                break
            e = fits[rnd(kind["id"], form["id"], lead[i]["id"], other) % len(fits)]
            picks[other] = [e["id"]]
            words_.append(word(e))
        if not ok:
            continue
        pick = {"kind": kind["id"], "form": form["id"], "picks": picks}
        kw = M.parse_word(kind["words"][0])[0] if kind.get("words") else ""
        for text in (" ".join(words_), (kw + " " + " ".join(words_)).strip(), " ".join(reversed(words_))):
            if not A.problems(tree, pick) and exact(tree, text, pick):
                out.append((text, pick))
                break
        if len(out) == BASES:
            break
    # : the anchors other than what the wish starts from are modifiers now ("a horn THAT CALLS
    # MY PETS", "a gold block WHEN I STEP ON IT"), so each needs bases WITHOUT it: every full base above, less one such
    # anchor, where the Builder makes it so (that slot takes its default) and the matcher reads it exactly.
    first = form["slots"][0]["id"] if form["slots"] else None
    kw = M.parse_word(kind["words"][0])[0] if kind.get("words") else ""
    for drop in [a for a in names if (a != first or a not in KEYWORD_ONLY) and not slots[a]["most"] > 1]:
        made = 0
        for text0, pick0 in list(out):
            if drop not in pick0["picks"]:
                continue
            picks = {k: v for k, v in pick0["picks"].items() if k != drop}
            if not picks:
                continue
            pick = {"kind": kind["id"], "form": form["id"], "picks": picks}
            if A.problems(tree, pick):
                continue
            said = [word(next(e for e in slots[k]["entries"] if e["id"] == v[0])) for k, v in picks.items()]
            if any(w is None for w in said):
                continue
            for text in (" ".join(said), f"{kw} {' '.join(said)}".strip(), f"{' '.join(said)} {kw}".strip(),
                         " ".join(reversed(said))):
                if exact(tree, text, pick):
                    out.append((text, pick))
                    ONLY_FOR[(kind["id"], form["id"], text)] = drop
                    made += 1
                    break
            if made == BASES:
                break
    # A form whose base is what it starts from alone ("a horn": an item's power is the clause): that slot's own entries.
    if first and first not in names:
        pass
    elif len(names) > 1:
        firsts = slots[names[0]]["entries"]
        made = 0
        for i in sorted(range(len(firsts)), key=lambda i: rnd(kind["id"], form["id"], "lone", firsts[i]["id"])):
            w0 = word(firsts[i])
            pick = {"kind": kind["id"], "form": form["id"], "picks": {names[0]: [firsts[i]["id"]]}}
            if w0 is None or A.problems(tree, pick) or any(p == pick for _t, p in out):
                continue
            for text in (w0, f"{w0} {kw}".strip(), f"{kw} {w0}".strip()):
                if exact(tree, text, pick):
                    out.append((text, pick))
                    ONLY_FOR[(kind["id"], form["id"], text)] = names[1:]
                    made += 1
                    break
            if made == BASES:
                break
    # A pick that opens pages of its own always has a base, or the
    # slots asked only for it would have no case: the first item it fits, said in its first words, read exactly.
    for a in names[1:]:
        for v in sorted(_opens_pages(form, a)):
            if any(p["picks"].get(a) == [v] for _t, p in out):
                continue
            for i in order:
                picks = {names[0]: [lead[i]["id"]], a: [v]}
                if any(o not in picks for o in names) or A.problems(tree, {"kind": kind["id"], "form": form["id"], "picks": picks}):
                    continue
                ent = next(e for e in slots[a]["entries"] if e["id"] == v)
                text = word(lead[i]) + " " + word(ent)
                pick = {"kind": kind["id"], "form": form["id"], "picks": picks}
                if exact(tree, text, pick):
                    out.append((text, pick))
                    break
    return out


def _opens_pages(form, anchor):
    """The picks of an anchor slot that other slots are asked only for (every entry of such a slot goes only with it)."""
    out = set()
    for s in form["slots"]:
        onlys = [e.get("only", {}) for e in s["entries"]]
        if s["id"] == anchor or not onlys or not all(anchor in o for o in onlys):
            continue
        vals = {tuple(o[anchor]) for o in onlys}
        if len(vals) == 1 and len(next(iter(vals))) == 1:
            out.add(next(iter(vals))[0])
    return out


def modifiers(form, kind_id):
    """Every pick a later clause can ADD to a make: every slot but the one the wish STARTS
    from. That slot (a form's first, when it is one of its anchors: a body, an item, a material, a rule's "when", an
    event's motion) is the base a clause is added to, read by its own words. The other anchors are said in clauses ("a
    horn THAT CALLS MY PETS", "a block that HEALS YOU when you step on it", "zombies DROP DIAMONDS"), so they are
    modifiers too: until 2026-11-30 they were skipped, and the trained layer had no class for what an item, a magic
    block or a rule does."""
    first = form["slots"][0]["id"] if form["slots"] else None
    for s in form["slots"]:
        # what the wish starts from is its base, read by its own words: only where that slot is keyword-only by
        # decision (corpus/apprentice/layer/keyword-only.json). A rule's "when" or an event's motion comes first in its
        # form and is still said in a clause, so it is a modifier like any other.
        if s["id"] == first and s["id"] in KEYWORD_ONLY and not (s["most"] > 1):
            continue
        for e in s["entries"]:
            if s["steps"] and e["id"] == s.get("default"):
                continue
            yield s, e


def with_mod(tree, pick, slot, entry):
    """The base with one more pick, or None when the Builder would not allow it (no room, a clash, the body does it)."""
    have = pick["picks"].get(slot["id"], [])
    if entry["id"] in have or (have and slot["most"] == 1) or len(have) >= slot["most"]:
        return None
    new = {"kind": pick["kind"], "form": pick["form"], "picks": {**pick["picks"], slot["id"]: have + [entry["id"]]}}
    if A.problems(tree, new):
        return None
    if slot["id"] == "powers" and "from" in pick["picks"]:
        if entry["id"].split(":", 1)[1] in A.body_powers(tree, pick["kind"], pick["form"], pick["picks"]["from"][0]):
            return None                       # the body already does it: the Builder asks for no pick
    if A.pick_key(A.filled(tree, new)) == A.pick_key(A.filled(tree, pick)):
        return None
    return new


def cmd_paraphrase(args):
    tree = A.load_tree()
    wanted = {}
    for kind in tree.data["kinds"]:
        for form in kind["forms"]:
            for slot, e in modifiers(form, kind["id"]):
                if slot["id"] in ("fill",):
                    continue
                wanted.setdefault(slot["id"] + "=" + e["id"], {"slot": slot["label"], "pick": e["label"], "kinds": []})
                if kind["label"] not in wanted[slot["id"] + "=" + e["id"]]["kinds"]:
                    wanted[slot["id"] + "=" + e["id"]]["kinds"].append(kind["label"])
    target = FRESH if args.fresh else PARA
    have = json.load(open(target)) if os.path.exists(target) else {}
    todo = [k for k in wanted if k not in have.get("phrases", {})]
    print(f"{len(wanted)} modifier picks, {len(todo)} still to write")
    phrases = have.get("phrases", {})
    system = ("You write how children aged 6 to 10 add ONE detail to a Minecraft wish they are typing. You are given a "
              "list of details a wish builder offers. For each, write 4 different short clauses a child could append "
              "to a wish to ask for exactly that detail and nothing else. Vary the wording the way real children do: "
              "plain, a synonym, a description of what it looks like or does, casual. 2 to 6 words each, lower case, "
              "no punctuation. Each must make sense appended after a wish such as 'a dragon' (for example 'with "
              "wings', 'that can fly', 'but make it red'). Do not name any other detail. Answer with ONE JSON object: "
              "{\"<key>\": [\"clause\", \"clause\", \"clause\", \"clause\"], ...} using the keys exactly as given.")
    for i in range(0, len(todo), 40):
        batch = todo[i:i + 40]
        short = {f"k{n:03d}": k for n, k in enumerate(batch)}      # a model garbles a key with colons in it
        lines = [f"{sk}  ::  the builder's question: \"{wanted[k]['slot']}\"; the pick: \"{wanted[k]['pick']}\"; "
                 f"offered for: {', '.join(wanted[k]['kinds'])}" for sk, k in short.items()]
        text, _cost = A.ask(args.model, system, "\n".join(lines), timeout=600)
        got = A.json_block(text)
        for sk, k in short.items():
            v = [str(x).lower().strip() for x in (got.get(sk) or []) if str(x).strip()][:4]
            if v:
                phrases[k] = v
        os.makedirs(HOME, exist_ok=True)
        json.dump({"model": args.model, "about": "Modifier clauses written by a model that was shown each pick's label "
                   "and question only, never the Builder's word lists. The 'para' tier of apprentice-sensitivity.py.",
                   "phrases": dict(sorted(phrases.items()))}, open(target, "w"), indent=1, ensure_ascii=False)
        print(f"  {min(i + 40, len(todo))}/{len(todo)}")


VARIED_MODEL = "claude-opus-5-5"      # the model that writes TEST sets; it never writes training examples
VARIED_SYSTEM = (
    "You are imitating how real children aged 6 to 10 type into a Minecraft wish box: messy, casual, sometimes slang, "
    "run-on, odd word order, simple spelling slips are fine but keep words recognisable. You get a list of details a "
    "wish builder offers. For each, write 3 different clauses a kid might tack onto the end of a wish (like after "
    "'a dragon') to ask for exactly that detail and nothing else. Make them DIFFERENT from the obvious textbook "
    "phrasing: describe what it looks like or does, compare it to something, or use kid talk. 3 to 9 words each, "
    "lower case, no punctuation. Answer with ONE JSON object {\"<key>\": [\"..\",\"..\",\"..\"]} using the keys "
    "exactly as given.")


def varied_wanted(tree):
    """{key: (slot label, pick label, [kind labels])} for every pick the VARIED tier can test: a modifier of a form."""
    wanted = {}
    for kind in tree.data["kinds"]:
        for form in kind["forms"]:
            for slot, e in modifiers(form, kind["id"]):
                if slot["id"] in ("fill",):
                    continue
                row = wanted.setdefault(slot["id"] + "=" + e["id"], (slot["label"], e["label"], []))
                if kind["label"] not in row[2]:
                    row[2].append(kind["label"])
    return wanted


def training_clauses():
    """Every clause the trained layer may learn from. A TEST clause must never be one of them."""
    out = set()
    for name in ("pos.jsonl", "neg.jsonl"):
        p = os.path.join(A.HOME, "layer", name)
        if os.path.exists(p):
            out.update(json.loads(line)["t"] for line in open(p))
    return out


HELD = None


def _held_out():
    """apprentice-layer.py's held-out-noun pattern (corpus/holdout/), the one the training examples are filtered by."""
    import importlib.util
    spec = importlib.util.spec_from_file_location("apprentice_layer", os.path.join(A.REPO, "tools", "apprentice-layer.py"))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod.held_out()


def cmd_varied(args):
    """VARIED test clauses for the picks that have none (a pick added since the set was written). Written by the
    test-set model with the test-set prompt, which the training examples never use; a clause that is already a
    training example is left out, so the two stay apart. The picks that already have clauses are never rewritten:
    their numbers stay comparable from one tree to the next."""
    tree = A.load_tree()
    global HELD
    HELD = _held_out()
    wanted = varied_wanted(tree)
    have = json.load(open(VARIED)) if os.path.exists(VARIED) else {"phrases": {}}
    todo = [k for k in sorted(wanted) if k not in have["phrases"]]
    print(f"{len(wanted)} modifier picks, {len(todo)} with no VARIED test clauses" + (f": {todo[:12]}" if todo else ""))
    if not todo or args.dry:
        return 0
    taken, cost = training_clauses(), 0.0
    for i in range(0, len(todo), 50):
        batch = todo[i:i + 50]
        short = {f"k{n:03d}": k for n, k in enumerate(batch)}
        lines = [f"{sk} :: the builder asks \"{wanted[k][0]}\"; the pick is \"{wanted[k][1]}\"; offered for "
                 f"{', '.join(sorted(wanted[k][2]))}" for sk, k in short.items()]
        text, usd = A.ask(VARIED_MODEL, VARIED_SYSTEM, "\n".join(lines), timeout=600)
        cost += usd
        got = A.json_block(text)
        for sk, k in short.items():
            # never a held-out noun (HeldOutNounSweepTest): the nouns generality is tested with stay unseen here too
            v = [t for t in (str(x).lower().strip() for x in (got.get(sk) or []))
                 if t and t not in taken and not HELD.search(t)][:3]
            if v:
                have["phrases"][k] = v
        have["phrases"] = dict(sorted(have["phrases"].items()))
        json.dump(have, open(VARIED, "w"), indent=1, ensure_ascii=False)
        print(f"  {min(i + 50, len(todo))}/{len(todo)}")
    missing = [k for k in todo if k not in have["phrases"]]
    print(f"wrote VARIED clauses for {len(todo) - len(missing)} pick(s), ${cost:.2f}" + (f"; STILL NONE for {missing}" if missing else ""))
    return 1 if missing else 0


def colour_lead_want(tree, kind_id, pick, slot, e, said):
    """The owner's colour rule, as the case expects it: a BUILDING given one plain colour, with no word for "all over"
    ("white", "red coloured"), takes that colour's three-tone lead ("a red house" is Lava, led by red); "all red",
    "solid red" is the plain colour. So such a case wants the lead, not the plain pick. None when the rule does not
    apply. (The rule's table is the tree's: colours.lead and colours.allOver, Schemes.LEAD in Java.)"""
    c = tree.data.get("colours") or {}
    lead = (c.get("lead") or {}).get(e["id"])
    if kind_id != "building" or slot["id"] != "scheme" or not lead:
        return None
    if set(M.words_of(said)) & set(c.get("allOver") or []):
        return None
    to = next((x for x in slot["entries"] if x["id"] == lead), None)
    return with_mod(tree, pick, slot, to) if to else None


def cmd_build(args):
    tree = A.load_tree()
    para = json.load(open(PARA))["phrases"] if os.path.exists(PARA) else {}
    fresh = json.load(open(FRESH))["phrases"] if os.path.exists(FRESH) else {}
    varied = json.load(open(VARIED))["phrases"] if os.path.exists(VARIED) else {}
    rows, dropped = [], collections.Counter()
    for kind in tree.data["kinds"]:
        for form in kind["forms"]:
            plain = base_picks(tree, kind, form)
            mods = list(modifiers(form, kind["id"]))
            # MULTI-PART bases: a plain base plus one or two modifiers said in their own words, kept only if the
            # matcher reads the whole of it exactly. These are the "starter wishes that already trigger several things".
            multi = []
            for depth in (1, 2):
                src = plain if depth == 1 else [m for m in multi if m[2] == 1]
                for bi, (text, pick, *_) in enumerate(src):
                    if (kind["id"], form["id"], text) in ONLY_FOR:
                        continue
                    order = sorted(range(len(mods)), key=lambda i: rnd(kind["id"], form["id"], "multi", depth, bi, i))
                    made = 0
                    for i in order[:25]:
                        slot, e = mods[i]
                        if not word(e) or slot["id"] not in OWN:
                            continue
                        new = with_mod(tree, pick, slot, e)
                        if new is None:
                            continue
                        t = OWN[slot["id"]][rnd("mt", bi, i) % len(OWN[slot["id"]])].format(b=text, w=word(e, rnd("mw", bi, i)))
                        if exact(tree, t, new):
                            multi.append((t, new, depth))
                            made += 1
                            if made == (2 if depth == 1 else 1):
                                break
            bases = [(t, p, 0) for t, p in plain] + multi
            for slot, e in mods:
                key = slot["id"] + "=" + e["id"]
                fits = [(t, p, d) for t, p, d in bases
                        if _for(kind["id"], form["id"], t, slot["id"]) and with_mod(tree, p, slot, e) is not None]
                if not fits:
                    dropped["no base has room for " + slot["id"]] += 1
                    continue
                for tier in ("own", "para", "fresh", "varied"):
                    if tier == "own" and (not word(e) or slot["id"] not in OWN):
                        continue
                    if tier == "para" and key not in para:
                        continue
                    if tier == "fresh" and key not in fresh:
                        continue
                    if tier == "varied" and key not in varied:
                        continue
                    for depth in (0, 1, 2):
                        level = [b for b in fits if b[2] == depth]
                        order = sorted(range(len(level)), key=lambda i: rnd(kind["id"], form["id"], key, tier, depth, level[i][0]))
                        for n, i in enumerate(order[:PER_SLOT if depth == 0 else 2]):
                            t, p, d = level[i]
                            if tier == "own":
                                tmpl = OWN[slot["id"]][rnd("t", key, t) % len(OWN[slot["id"]])]
                                text = tmpl.format(b=t, w=word(e, rnd("w", key, t)))
                                said = word(e, rnd("w", key, t))
                            elif tier in ("fresh", "varied"):
                                which = -1
                                src_ = fresh if tier == "fresh" else varied
                                said = src_[key][rnd(tier[0], key, t) % len(src_[key])]
                                text = t + " " + said
                            else:
                                which = rnd("p", key, t) % len(para[key])
                                said = para[key][which]
                                text = t + " " + said
                            # Two of a pick's four clauses are its TUNE half (words may be learned from their
                            # misses); the other two are HELD OUT and are never read when choosing words.
                            half = "" if tier == "own" else tier if tier in ("fresh", "varied") else (
                                "tune" if which in tune_clauses(key) else "held")
                            rows.append({"id": f"s{len(rows):05d}", "tier": "para" if tier in ("fresh", "varied") else tier, "half": half, "kind": kind["id"], "form": form["id"],
                                         "slot": slot["id"], "entry": e["id"], "label": e["label"], "base": t,
                                         "base_parts": d, "said": said, "text": text, "base_pick": p,
                                         "want": colour_lead_want(tree, kind["id"], p, slot, e, said)
                                         or with_mod(tree, p, slot, e)})
    os.makedirs(HOME, exist_ok=True)
    with open(CASES, "w") as f:
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=False, sort_keys=True) + "\n")
    c = collections.Counter((r["tier"], r["base_parts"]) for r in rows)
    print(f"{len(rows)} cases -> {CASES}")
    for k in sorted(c):
        print(f"  {k[0]:5} base with {k[1]} modifier(s) already: {c[k]}")
    for k, v in dropped.items():
        print(f"  left out: {k} x{v}")
    bad = uncovered(tree, rows)
    for line in bad:
        print("UNTESTED " + line)
    return 1 if bad else 0


def outcome(tree, row, reader=None, threshold=None, answer=None):
    """What happened to one case. The first that applies:
       exact      the top tile IS the base plus the modifier
       added      the top tile has the modifier and every base pick (it differs elsewhere)
       in_top5    a lower tile has both
       lost_base  the top tile has the modifier but dropped or changed a base pick
       wrong_pick the top tile kept the base and picked a DIFFERENT entry in the modifier's slot
       ignored    the top tile is the base alone: the modifier did nothing
       other      anything else (another kind, no tiles)"""
    got = answer if answer is not None else M.match(tree, row["text"], reader, threshold)
    want = A.filled(tree, row["want"])["picks"]
    base = A.filled(tree, row["base_pick"])["picks"]
    slot, entry = row["slot"], row["entry"]
    row_most = next(s_["most"] for s_ in tree.form(row["kind"], row["form"])["slots"] if s_["id"] == slot)

    def has_mod(p):
        return p["kind"] == row["kind"] and entry in A.filled(tree, p)["picks"].get(slot, [])

    def keeps(p):
        f = A.filled(tree, p)["picks"]
        if p["kind"] != row["kind"] or p["form"] != row["form"]:
            return False
        for s_, v in base.items():
            if s_ == slot:
                if row_most > 1 and not set(v) <= set(f.get(s_, [])):
                    return False          # a slot that takes several: what the base had there is still there
            elif f.get(s_, []) != v:
                return False
        return all(not v or s_ in base or s_ == slot for s_, v in f.items())

    offers = got["offers"]
    flagged = got["reach"] != "in"
    if not offers:
        return "other", flagged
    top = offers[0]
    if A.pick_key(A.filled(tree, top)) == A.pick_key(A.filled(tree, row["want"])):
        return "exact", flagged
    if has_mod(top) and keeps(top):
        return "added", flagged
    if any(has_mod(p) and keeps(p) for p in offers[1:]):
        return "in_top5", flagged
    if has_mod(top):
        return "lost_base", flagged
    if keeps(top):
        f = A.filled(tree, top)["picks"].get(slot, [])
        return ("wrong_pick" if f != base.get(slot, []) else "ignored"), flagged
    return "other", flagged


def cmd_run(args):
    tree = A.load_tree()
    rows = [json.loads(line) for line in open(CASES)]
    if args.slot:
        rows = [r for r in rows if r["slot"] == args.slot]
    if args.tier:
        rows = [r for r in rows if r["tier"] == args.tier]
    res = []
    for r in rows:
        o, flagged = outcome(tree, r)
        res.append({**{k: r.get(k, "") for k in ("id", "tier", "half", "kind", "form", "slot", "entry", "label", "base_parts", "said", "text")},
                    "outcome": o, "flagged": flagged})
    good = ("exact", "added")

    def table(title, keyf, rows_):
        groups = collections.defaultdict(list)
        for x in rows_:
            groups[keyf(x)].append(x)
        print(f"\n{title}")
        print(f"  {'':34} {'n':>5} {'top tile right':>15} {'in the five':>12} {'ignored':>8} {'wrong pick':>11} {'lost base':>10} {'silent miss':>12}")
        for k in sorted(groups, key=lambda k: (str(k[0]) if isinstance(k, tuple) else str(k), str(k))):
            g = groups[k]
            n = len(g)
            c = collections.Counter(x["outcome"] for x in g)
            right = c["exact"] + c["added"]
            silent = sum(1 for x in g if x["outcome"] not in good and not x["flagged"])
            name = " / ".join(str(p) for p in k) if isinstance(k, tuple) else str(k)
            print(f"  {name:34} {n:5} {100 * right / n:14.1f}% {100 * (right + c['in_top5']) / n:11.1f}% "
                  f"{100 * c['ignored'] / n:7.1f}% {100 * c['wrong_pick'] / n:10.1f}% {100 * c['lost_base'] / n:9.1f}% {100 * silent / n:11.1f}%")

    def tier(x):
        return x["tier"] if x["tier"] == "own" else "para " + (x["half"] or "?")

    table("By tier", lambda x: x["tier"], res)
    table("Paraphrase tiers (words are learned from TUNE only; VARIED is the one to trust: independent and never mined)", tier, res)
    table("Parts and sizes, where a miss is often a sibling of the right pick: read 'in the five'", lambda x: (tier(x), x["slot"]),
          [x for x in res if x["slot"] in ("parts", "size")])
    table("By half and slot", lambda x: (tier(x), x["slot"]), [x for x in res if x["tier"] == "para"])
    table("By tier and how many modifiers the base already had", lambda x: (x["tier"], x["base_parts"]), res)
    table("By tier and slot", lambda x: (x["tier"], x["slot"]), res)
    table("By tier and kind", lambda x: (x["tier"], x["kind"]), res)
    # The picks the paraphrase tier never lands: words the Builder is missing.
    per = collections.defaultdict(list)
    for x in res:
        if x["tier"] == "para":
            per[(x["slot"], x["label"])].append(x["outcome"] in good)
    never = sorted(k for k, v in per.items() if not any(v))
    print(f"\nPicks no paraphrase landed ({len(never)} of {len(per)}): " + "; ".join(f"{s}: {lbl}" for s, lbl in never))
    if args.misses:
        print("\nMisses:")
        shown = 0
        for x in res:
            if x["outcome"] not in good and shown < args.misses:
                print(f"  [{x['tier']}/{x['slot']}] {x['text']!r} wanted +{x['label']} -> {x['outcome']}{'' if x['flagged'] else ' (SILENT)'}")
                shown += 1
    if args.json:
        json.dump(res, open(args.json, "w"), indent=0, ensure_ascii=False)


FLOOR = os.path.join(HOME, "floor.json")
ALLOW = 0.01          # a floor fails one point under where it was set: the corpus is exact, so this is slack for
#                       a rebuilt corpus (other bases), not for noise
STALE = 0.05          # more than this share of cases naming a pick the Builder no longer offers: rebuild the corpus


def rates(tree, rows, reader=None, threshold=None):
    """{tier: (right, in_five, n)} over the cases whose expected pick the Builder still offers, and how many do not.
    With a `reader`, the hybrid's rates."""
    out, stale = collections.defaultdict(lambda: [0, 0, 0]), 0
    for r in rows:
        try:
            if A.problems(tree, r["want"]) or A.problems(tree, r["base_pick"]):
                stale += 1
                continue
            o, _ = outcome(tree, r, reader, threshold)
        except (StopIteration, TypeError):
            stale += 1
            continue
        except KeyError as e:
            if "fixture" in str(e):
                raise
            stale += 1
            continue
        if r["tier"] == "own" and r["entry"] == "power:rideable":
            continue                              # answered, correctly, as a RIDE: not this check's question
        t = r["tier"] if r["tier"] == "own" else "para " + (r.get("half") or "?")
        out[t][2] += 1
        out[t][0] += o in ("exact", "added")
        out[t][1] += o in ("exact", "added", "in_top5")
    return out, stale


DROP = 0.02           # a tree change may lower a TOP-TILE floor by this much in one PR and no more
TOP_TILE = ("own.top1", "hybrid varied.top1", "hybrid own.top1")
FLOOR_COMMENT = ("tools/apprentice-sensitivity.py. The OWN-words tier: a base wish plus one modifier said with a word "
                 "the Builder lists for that pick. top5 is the gated number (a family word such as 'wings' rightly "
                 "offers each kind of wing, so the wanted one may be a lower tile); top1 is gated too, a point looser. "
                 "The paraphrase tiers are not gated. `record` (tools/apprentice-refresh.sh) moves a floor to "
                 "the measured number after a tree change; a top-tile floor may not fall more than 2 points in one PR, "
                 "and a ceiling is never raised, without the owner's go (check --set-floor --owner-go WHY).")


def measure(tree, rows, args):
    """(now, para, hybrid, failures, own cases): today's numbers, the Java matcher held to the reference on the way."""
    failed = 0
    if getattr(args, "java", None):
        java = json.load(open(args.java))
        differ = 0
        for r in rows:
            mine = M.match(tree, r["text"])
            theirs = java.get(r["id"])
            if theirs is None or mine["offers"] != theirs["offers"] or mine["reach"] != theirs["reach"]:
                differ += 1
                if differ <= 5:
                    print(f"DIFFER {r['id']} {r['text']!r}\n  python: {mine['offers'][:2]} {mine['reach']}\n  java:   {theirs}")
        print(f"sensitivity sync: the Java matcher and the reference agree on {len(rows) - differ}/{len(rows)} cases")
        failed += bool(differ)
    bad = uncovered(tree, rows)
    for line in bad:
        print("UNTESTED " + line)
    failed += bool(bad)
    got, stale = rates(tree, rows)
    for t in sorted(got):
        right, five, n = got[t]
        print(f"  {t:10} n={n:4}  top tile right {100 * right / n:5.1f}%   in the five {100 * five / n:5.1f}%")
    if stale:
        print(f"  {stale} case(s) name a pick the Builder no longer offers (left out)")
    if stale > STALE * len(rows):
        print("sensitivity: the corpus is stale. Rebuild it: ./tools/apprentice-refresh.sh")
        failed += 1
    right, five, n = got["own"]
    now = {"own.top1": right / n, "own.top5": five / n}
    hyb = None
    if os.path.exists(M.FIXTURE):
        hyb, bad = hybrid_check(tree, rows, args)
        failed += bad
    else:
        print("  hybrid (the trained layer): NOT CHECKED, no fixture (python3 tools/apprentice-layer.py fixture)")
        failed += 1
    para = {t: got[t][0] / got[t][2] for t in got if t != "own"}
    return now, para, hyb or {}, failed, n


def tested_before():
    """(VARIED keys, pick paths, where) as they were on main at this branch's merge base, or (None, None, …).
    The floor rule compares LIKE WITH LIKE: a pick that had no test clauses before, or did not exist, makes the
    test harder without anything having regressed."""
    keys = picks = None
    v, where = at_base(os.path.relpath(VARIED, A.REPO))
    if v:
        keys = set(v.get("phrases", {}))
    f, _ = at_base(os.path.join("corpus", "apprentice", "tree-fingerprint.json"))
    if f:
        picks = set(f.get("picks", {}))
    return keys, picks, where


def same_picks(tree, rows, args):
    """{top-tile key: its rate over the cases that were testable before this PR}, for the keys that can be told."""
    keys, picks, _where = tested_before()
    out = {}

    def old_pick(r):
        return picks is None or f"{r['kind']}/{r['form']}/{r['slot']}/{r['entry']}" in picks

    own = [r for r in rows if r["tier"] == "own" and old_pick(r)]
    varied = [r for r in rows if r.get("half") == "varied" and keys is not None and r["slot"] + "=" + r["entry"] in keys and old_pick(r)]
    if own and picks is not None:
        got, _ = rates(tree, own)
        if got["own"][2]:
            out["own.top1"] = got["own"][0] / got["own"][2]
    if os.path.exists(M.FIXTURE) and (varied or (own and picks is not None)):
        hyb, _ = hybrid_check(tree, varied + (own if picks is not None else []), args, quiet=True)
        if "varied.top1" in hyb:
            out["hybrid varied.top1"] = hyb["varied.top1"]
        if "own.top1" in hyb:
            out["hybrid own.top1"] = hyb["own.top1"]
    return out


def flat(floor):
    """A floor file as {"own.top1": x, "hybrid varied.top1": y, …}."""
    out = {k: v for k, v in floor.items() if k.startswith("own.")}
    out.update({"hybrid " + k: v for k, v in floor.get("hybrid", {}).items()})
    return out


def kind_of(key):
    """How a floor key is held: 'least' (a floor), 'zero', or 'most' (a ceiling on a way of doing harm)."""
    k = key.replace("hybrid ", "")
    if not key.startswith("hybrid ") or k in HYBRID_AT_LEAST:
        return "least"
    return "zero" if k in HYBRID_ZERO else "most"


def floor_decision(base, now, go=None, same=None):
    """THE FLOOR RULE after a tree change. `base` is the floor this PR started from and
    `now` today's numbers, both flat. Returns (new floors, blocks, lines).

      a floor (top tile, in the five)   moves to the measured number, up or down: a bigger tree is a harder test
      a TOP-TILE floor                  may not fall more than DROP in one PR: that is a regression to fix or to
                                        take to the owner, not a number to write down
      a ceiling (a way of doing harm)   is never raised: over it is a block; under it, it stays where it was
      own.changed                       must be 0

    `go` is the owner's recorded go, {key: the value he accepted}: a block on that key at that value is lifted.
    `same` is {top-tile key: its rate over the picks that were ALREADY TESTED before this PR}. The 2-point rule is
    judged on that number where there is one: a new pick's cases, or test clauses a pick never had, make the test
    harder without anything having regressed, and the floor still records the whole measured number."""
    go, same = go or {}, same or {}
    new, blocks, lines = {}, [], []
    for k in sorted(now):
        v, was, how = round(now[k], 4), base.get(k), kind_of(k)
        if how == "zero":
            new[k] = 0.0
            if v != 0 and not (go.get(k) is not None and v <= go[k]):
                blocks.append((k, f"{k} must be 0 and is {100 * v:.2f}%"))
            elif v != 0:
                new[k] = v      # accepted by name, at most the value the go names
            continue
        if was is None:
            new[k] = v
            lines.append(f"  {k}: no floor before, now {100 * v:.1f}%: recorded")
            continue
        if how == "most":
            new[k] = was
            over = v > was + ALLOW
            lines.append(f"  {k}: ceiling {100 * was:.1f}%, now {100 * v:.1f}%: {'ABOVE (never raised here)' if over else 'ok, ceiling kept'}")
            if over and go.get(k) != v:
                blocks.append((k, f"{k} is {100 * v:.1f}%, over its ceiling of {100 * was:.1f}%"))
            elif over:
                new[k] = v
            continue
        new[k] = v
        fell = was - v
        like = round(same[k], 4) if k in same else None
        judged = was - like if like is not None else fell
        note = f" (on the picks tested before: {100 * like:.1f}%)" if like is not None and abs(like - v) >= 0.0005 else ""
        if k in TOP_TILE and judged > DROP and go.get(k) != v:
            blocks.append((k, f"{k} fell {100 * judged:.1f} points ({100 * was:.1f}% to {100 * (like if like is not None else v):.1f}%"
                              + (" on the picks tested before" if like is not None else "") + f"), more than {100 * DROP:.0f} in one PR"))
            lines.append(f"  {k}: {100 * was:.1f}% -> {100 * v:.1f}%{note}: BLOCKED")
        else:
            lines.append(f"  {k}: {100 * was:.1f}% -> {100 * v:.1f}%{note}: recorded" + ("" if abs(fell) >= 0.0005 else " (unchanged)"))
    return new, blocks, lines


def at_base(rel):
    """(a committed JSON file as it was on main at this branch's merge base, where) or (None, why not)."""
    import subprocess
    for ref in ("origin/main", "main"):
        try:
            mb = subprocess.run(["git", "merge-base", "HEAD", ref], cwd=A.REPO, capture_output=True, text=True, timeout=20)
            if mb.returncode == 0 and mb.stdout.strip():
                show = subprocess.run(["git", "show", f"{mb.stdout.strip()}:{rel}"], cwd=A.REPO, capture_output=True, text=True, timeout=20)
                return (json.loads(show.stdout) if show.returncode == 0 else None), f"main at {mb.stdout.strip()[:9]}"
        except (OSError, subprocess.SubprocessError, ValueError):
            pass
    return None, "git had no merge base"


def base_floor():
    """(the floor this PR started from, where it was read). From git: the floor file at the merge base with
    origin/main, so two refreshes in one PR cannot each take 2 points. No git answer -> the file on disk."""
    got, where = at_base(os.path.relpath(FLOOR, A.REPO))
    if got is not None:
        return got, where
    return (json.load(open(FLOOR)), "the file on disk (" + where + ")") if os.path.exists(FLOOR) else ({}, "nothing")


def recorded_go(base):
    """The maintainers' go that applies to this PR: the one at the merge base, plus any recorded in this PR with
    `check --set-floor --owner-go` (the file on disk). A later record keeps honouring it."""
    go = dict(base.get("ownerGo") or {})
    if os.path.exists(FLOOR):
        go.update(json.load(open(FLOOR)).get("ownerGo") or {})
    return go


def write_floor(new, para, n, go, same=None, where=None):
    out = {"_comment": FLOOR_COMMENT, "cases": n, **{k: v for k, v in new.items() if not k.startswith("hybrid ")},
           "para": {t: round(v, 4) for t, v in sorted(para.items())},
           "hybrid": {k[len("hybrid "):]: v for k, v in new.items() if k.startswith("hybrid ")}}
    if go:
        out["ownerGo"] = go
    if same:
        # What the 2-point rule was judged on: the top-tile rates over the picks that were already tested at `where`.
        out["samePicks"] = {"against": where, **{k: round(v, 4) for k, v in sorted(same.items())}}
    json.dump(out, open(FLOOR, "w"), indent=1)
    print(f"floor written: {os.path.relpath(FLOOR, A.REPO)}")


def cmd_record(args):
    """After a tree change (tools/apprentice-refresh.sh): re-measure, print before and after, and move the floors
    by the floor rule. A block writes nothing and exits 1."""
    tree = A.load_tree()
    rows = [json.loads(line) for line in open(CASES)]
    now, para, hyb, failed, n = measure(tree, rows, args)
    if failed:
        print("record: not recorded, the measurement itself failed (above)")
        return 1
    base, where = base_floor()
    today = {**now, **{"hybrid " + k: v for k, v in hyb.items()}}
    same = same_picks(tree, rows, args)
    go = recorded_go(base)
    new, blocks, lines = floor_decision(flat(base), today, go, same)
    print(f"floors, before (from {where}) and after:")
    print("\n".join(lines))
    for t in sorted(para):
        was = base.get("para", {}).get(t)
        print(f"  {t} (printed, not gated): " + (f"{100 * was:.1f}% -> " if was is not None else "") + f"{100 * para[t]:.1f}%")
    if blocks:
        print("record: BLOCKED, nothing written. Fix it, or take it to the owner (then: check --set-floor --owner-go WHY):")
        for _k, b in blocks:
            print("  BLOCK " + b)
        return 1
    write_floor(new, para, n, go, same, where)
    return 0


def cmd_check(args):
    """The gate: the Java matcher equals the reference on every case, and the OWN-words tier holds
    its floor. The paraphrase halves are printed, never gated: words are still being learned from one of them."""
    tree = A.load_tree()
    rows = [json.loads(line) for line in open(CASES)]
    now, para, hyb, failed, n = measure(tree, rows, args)
    if args.set_floor:
        base, _where = base_floor()
        today = {**now, **{"hybrid " + k: v for k, v in hyb.items()}}
        same = same_picks(tree, rows, args)
        _new, blocks, _lines = floor_decision(flat(base), today, None, same)
        go = dict(base.get("ownerGo") or {})
        if blocks and not args.owner_go:
            print("set-floor: REFUSED. This would move a floor further than a session may:")
            for _k, b in blocks:
                print("  BLOCK " + b)
            print("  With the owner's go: check --set-floor --owner-go 'who, when, why'")
            return 1
        if blocks:
            go.update({k: round(today[k], 4) for k, _b in blocks})
            go["why"] = args.owner_go
        # The go lifts ONLY the keys it names; every other floor moves by the rule and every other ceiling is kept,
        # exactly as `record` would write them. Like-for-like, so a check later compares the picks tested before.
        new, _blocks, _lines = floor_decision(flat(base), today, go, same)
        write_floor(new, para, n, go, same, _where)
        return 0
    if not os.path.exists(FLOOR):
        print("sensitivity: no floor yet (check --set-floor)")
        return 1
    floor = json.load(open(FLOOR))
    # A floor file edited or re-set past the rule fails here too, whoever wrote it.
    base, where = base_floor()
    recorded = {k: v for k, v in (floor.get("samePicks") or {}).items() if k != "against"}
    _new, blocks, _lines = floor_decision(flat(base), {k: v for k, v in flat(floor).items() if kind_of(k) == "least"},
                                          floor.get("ownerGo"), recorded if flat(floor) != flat(base) else None)
    for _k, b in blocks:
        print(f"  FLOOR MOVED TOO FAR (against {where}): {b}. Fix it, or the owner's go: check --set-floor --owner-go WHY")
    failed += bool(blocks)
    raised = [k for k, v in flat(floor).items() if kind_of(k) == "most" and k in flat(base) and v > flat(base)[k]
              and (floor.get("ownerGo") or {}).get(k) != v]
    for k in raised:
        print(f"  CEILING RAISED (against {where}): {k} {100 * flat(base)[k]:.1f}% -> {100 * flat(floor)[k]:.1f}%. A ceiling is never raised without the owner's go")
    failed += bool(raised)
    for k in ("own.top5", "own.top1"):
        ok = now[k] >= floor[k] - ALLOW
        print(f"  {k}: floor {100 * floor[k]:.1f}% (a drop past {100 * (floor[k] - ALLOW):.1f}% fails), now {100 * now[k]:.1f}%: {'ok' if ok else 'BELOW'}")
        failed += not ok
    for k, v in hyb.items():
        if k not in floor.get("hybrid", {}):
            print(f"  hybrid {k}: no floor yet (./tools/apprentice-refresh.sh)")
            failed += 1
            continue
        f = floor["hybrid"][k]
        if k in HYBRID_AT_LEAST:
            ok = v >= f - ALLOW
            print(f"  hybrid {k}: floor {100 * f:.1f}% (a drop past {100 * (f - ALLOW):.1f}% fails), now {100 * v:.1f}%: {'ok' if ok else 'BELOW'}")
        elif k in HYBRID_ZERO:
            go = (floor.get("ownerGo") or {}).get("hybrid " + k)   # : the owner accepted this many, by name
            ok = v == 0 or go is not None and round(v, 4) <= go
            print(f"  hybrid {k}: must be 0, now {100 * v:.2f}%: {'ok' if ok else 'NOT ZERO'}")
        else:
            ok = v <= f + ALLOW
            print(f"  hybrid {k}: ceiling {100 * f:.1f}% (a rise past {100 * (f + ALLOW):.1f}% fails), now {100 * v:.1f}%: {'ok' if ok else 'ABOVE'}")
        failed += not ok
    return 1 if failed else 0


# ── the hybrid: keywords + the trained layer ──────────────────────────────────────────────────────────
#
# Run from the layer's RECORDED answers (corpus/apprentice/layer/fixture.json.gz), so the gate needs no model.
# Gated: the VARIED tier (independent, never mined for words, never trained on) must hold what the layer bought;
# the own-words tier must be untouched; and the layer's three ways of doing harm stay under their ceilings.
HYBRID_AT_LEAST = ("varied.top1", "varied.top5", "own.top1", "own.top5")
HYBRID_ZERO = ("own.changed",)
#   varied.wrong_added  the top tile carries a pick the layer supplied and the tile is not the wanted make
#   varied.base_lost    the keywords' top tile kept every base pick and the hybrid's does not
#   varied.made_worse   the keywords had it (top tile right) and the hybrid does not
#   own.changed         an own-words case whose tiles or flag the layer changed at all


def hybrid_check(tree, rows, args, quiet=False):
    """({key: rate}, failures). `quiet`: the rates only, for a subset of the rows (no Java comparison, no table)."""
    reader, tau = M.fixture_reader()
    failed = 0
    java = json.load(open(args.java_hybrid)) if getattr(args, "java_hybrid", None) and not quiet else None
    differ = 0
    c = collections.Counter()
    tiers = collections.defaultdict(lambda: [0, 0, 0])
    for r in rows:
        kw = M.match(tree, r["text"])
        hy = M.match(tree, r["text"], reader, tau)
        if java is not None:
            theirs = java.get(r["id"])
            if theirs is None or any(hy[k] != theirs.get(k) for k in ("offers", "reach", "unmatched", "layer")):
                differ += 1
                if differ <= 5:
                    print(f"DIFFER (hybrid) {r['id']} {r['text']!r}\n  python: {hy['offers'][:2]} {hy['reach']} {hy['layer'][:2]}\n  java:   {theirs}")
        try:
            if A.problems(tree, r["want"]) or A.problems(tree, r["base_pick"]):
                continue
            ko, _ = outcome(tree, r, answer=kw)
            ho, _ = outcome(tree, r, answer=hy)
        except (KeyError, StopIteration, TypeError):
            continue
        if r["tier"] == "own" and r["entry"] == "power:rideable":
            continue
        t = r["tier"] if r["tier"] == "own" else r.get("half") or "?"
        tiers[t][2] += 1
        tiers[t][0] += ho in ("exact", "added")
        tiers[t][1] += ho in ("exact", "added", "in_top5")
        changed = hy["offers"] != kw["offers"] or hy["reach"] != kw["reach"]
        c[t, "changed"] += changed
        c[t, "wrong_added"] += bool(hy["layer"] and hy["layer"][0]) and ho not in ("exact", "added")
        c[t, "base_lost"] += ko not in ("lost_base", "other") and ho in ("lost_base", "other")
        c[t, "made_worse"] += ko in ("exact", "added") and ho not in ("exact", "added")
    if java is not None:
        print(f"sensitivity sync (hybrid): the Java matcher and the reference agree on {len(rows) - differ}/{len(rows)} cases")
        failed += bool(differ)
    elif not quiet:
        print("sensitivity sync (hybrid): NOT CHECKED (no --java-hybrid)")
    if not quiet:
        print("  with the trained layer (from its recorded answers):")
    for t in sorted(tiers) if not quiet else []:
        right, five, n = tiers[t]
        print(f"  {t:10} n={n:4}  top tile right {100 * right / n:5.1f}%   in the five {100 * five / n:5.1f}%   "
              f"changed {100 * c[t, 'changed'] / n:4.1f}%  wrong pick added {100 * c[t, 'wrong_added'] / n:4.1f}%  "
              f"base lost {100 * c[t, 'base_lost'] / n:4.1f}%  made worse {100 * c[t, 'made_worse'] / n:4.1f}%"
              + ("" if t in ("own", "varied") else "   (printed, not gated)"))
    out = {}
    for t in ("varied", "own"):
        if tiers[t][2]:
            n = tiers[t][2]
            out[f"{t}.top1"], out[f"{t}.top5"] = tiers[t][0] / n, tiers[t][1] / n
    if tiers["varied"][2]:
        n = tiers["varied"][2]
        for k in ("wrong_added", "base_lost", "made_worse"):
            out[f"varied.{k}"] = c["varied", k] / n
    if tiers["own"][2]:
        out["own.changed"] = c["own", "changed"] / tiers["own"][2]
    return out, failed


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("paraphrase")
    p.add_argument("--model", default="claude-sonnet-5-5")
    p.add_argument("--fresh", action="store_true", help="write the BLIND set (paraphrases-fresh.json): never mine it for words")
    sub.add_parser("build")
    r = sub.add_parser("run")
    r.add_argument("--json")
    r.add_argument("--misses", type=int, default=0)
    r.add_argument("--slot")
    r.add_argument("--tier")
    c = sub.add_parser("check")
    c.add_argument("--java", metavar="JAVA.json", help="build/apprentice-java-sensitivity.json (ApprenticeCorpusTest)")
    c.add_argument("--java-hybrid", metavar="JAVA.json", help="build/apprentice-java-sensitivity-hybrid.json: the Java "
                   "matcher's answers with the layer's recorded readings")
    c.add_argument("--set-floor", action="store_true")
    c.add_argument("--owner-go", metavar="WHY", help="with --set-floor: the owner accepted a move the floor rule blocks "
                                                     "(who, when, why); recorded in the floor file")
    v = sub.add_parser("varied")
    v.add_argument("--dry", action="store_true", help="say which picks have no VARIED clauses, write nothing")
    sub.add_parser("record")
    args = ap.parse_args()
    sys.exit({"paraphrase": cmd_paraphrase, "build": cmd_build, "run": cmd_run, "check": cmd_check,
              "varied": cmd_varied, "record": cmd_record}[args.cmd](args) or 0)


if __name__ == "__main__":
    main()
