#!/usr/bin/env python3
"""rewish_reader.py — the typed-change reader's reference: the deterministic local first pass over a typed wish.

Reads ONE typed wish against his things and the starters on his watch, and says:

    intent  edit | copy | command | new
    label   the id of his thing it means, "starter:<id>", or None
    ops     for an edit, the Builder's operators (docs/MODIFY_LANGUAGE.md §1), read with the Builder's OWN words
            (build/builder-tree.json: every entry's `words`, the same the Apprentice reads) — never a second vocabulary
    verb    for a command: undo | go | stop
    band    SURE (act on it), CLOSE (offer it), NOTHING (the wish goes on as typed: the Magician, or the new-make matcher)

The referent rule (no model):
  - a NAME: one of his things whose name (or id) the wish says; two match -> CLOSE; a starter by its label likewise;
  - "it" / "him" / "that" / "those" / "one more" with nothing named: the thing his LAST wish made or changed;
  - anything else: no referent.
An edit is SURE only when the referent is certain AND every content word is read as an operator; one word it cannot
read (a hat, "talk", "shoot lasers") makes it NOTHING — the whole wish goes to the Magician, never half of it.

Pure Python, no network. The Java reader (wishbuilder/RewishReader) is held equal to this one: RewishReaderSyncTest
reads its answers on every case of the maintainers' re-wish corpus (src/test/resources/rewish/sync.json).
"""
import json
import os
import sys
import re

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TREE = os.path.join(REPO, "build", "builder-tree.json")
TREE_RECORDED = os.path.join(REPO, "corpus", "apprentice", "builder-tree.json.gz")   # the tree the Apprentice last recorded


def _tree(path):
    """The Builder's tree: an export (build/builder-tree.json, `apprentice-refresh.sh` step `tree`), else the recorded one."""
    if path == TREE and not os.path.exists(path):
        import gzip
        return json.load(gzip.open(TREE_RECORDED, "rt"))
    return json.load(open(path))

STOP = set("""a an the and but with to so in on at for into is was are be can could should would will please pls plz
of my mine me i im you your his her its this that these those it him he she they them make made give get got have
has do does did want wanna let lets just really very too also now some more much way can't cant should shud
like be become turn turns be able""".split())
POINT = {"it", "him", "her", "that", "those", "them", "this", "these", "he", "she", "they"}
AGAIN = {"another", "again", "agen", "agian", "agin", "anuther", "anothr", "same", "copy", "twin", "second",
         "one", "more", "remake", "redo"}
CHANGE_CUES = {"make", "turn", "give", "change", "let", "can", "should", "needs", "need", "want", "put", "add"}
NEW_CUES = {"new", "like", "build", "summon", "spawn", "create"}
DESCRIBES = {"that", "which", "who", "whose", "where"}   # start a description of the thing before them
# a pronoun followed by one of these is the subject of a description ("the best pickaxe IT CAN break bedrock")
MODALS = {"can", "could", "will", "would", "should", "shall", "might", "must", "does", "is", "has", "gets", "goes"}
# a word that makes a thing he names a NEW one ("the best pickaxe"), never his
NEW_ADJ = {"best", "bestest", "greatest", "strongest", "coolest", "awesomest", "ultimate", "new", "different", "other",
           "epic", "legendary", "perfect", "most"}
UNDO = [("undo",), ("take", "it", "back"), ("take", "that", "back"), ("go", "back"), ("undo", "that"),
        ("never", "mind")]
BACK = [("take", "me", "back"), ("bring", "me", "back"), ("send", "me", "back")]
BACK_REST = {"to", "where", "i", "was", "were", "before", "please", "again", "there"}
GO = [("take", "me", "to"), ("where", "is"), ("wheres",), ("show", "me"), ("go", "to"), ("bring", "me", "to"),
      ("teleport", "me", "to"), ("tp", "me", "to"), ("find",)]
STOP_V = [("stop",), ("make", "it", "stop"), ("turn", "off"), ("end",)]

SIZE_UP = {"bigger", "biger", "larger", "taller", "huger", "giant", "huge", "gigantic", "enormous", "massive",
           "ginormous", "big"}
SIZE_DOWN = {"smaller", "smaler", "littler", "tinier", "tiny", "small", "little", "mini", "shorter"}
FASTER = {"faster", "quicker", "speedier", "fast", "quick", "speedy"}
SLOWER = {"slower", "slow"}
STRONGER = {"stronger", "strong", "powerful", "powerfuller", "stronger"}
WEAKER = {"weaker", "weak"}


def _apprentice():
    """The Apprentice's typo rules (tools/apprentice_match.py), loaded by exec'ing its source (CLAUDE.md: no stale
    cache) — the SAME rules, never a second set."""
    import types
    m = types.ModuleType("apprentice_match_for_rewish")
    m.__file__ = os.path.join(os.path.dirname(os.path.abspath(__file__)), "apprentice_match.py")
    sys.path.insert(0, os.path.dirname(m.__file__))       # what it imports (apprentice_lib, english) sits beside it
    exec(compile(open(m.__file__).read(), m.__file__, "exec"), m.__dict__)
    return m


_AM = None


def am():
    global _AM
    if _AM is None:
        _AM = _apprentice()
    return _AM


def _group(w):
    """Words that mean the same to the reader (a word and the misspellings its own lists already hold) are one."""
    for name, g in (("again", AGAIN), ("point", POINT), ("up", SIZE_UP), ("down", SIZE_DOWN), ("fast", FASTER),
                    ("slow", SLOWER), ("strong", STRONGER), ("weak", WEAKER)):
        if w in g:
            return name
    return w


def _unstretch(t):
    """'folllow' -> 'follow', 'biiig' -> 'biig': a letter held down three or more times is two (the Apprentice's rule)."""
    return re.sub(r"(.)\1{2,}", r"\1\1", t)


def respell(toks, words, prefer=frozenset()):
    """Each typed word that is neither one of `words` nor a real English word, put back to the ONE word of `words` the
    Apprentice's typo rules say it is (a swapped or doubled letter, spelt as heard, a vowel left out, a letter held
    down); else as typed. 'anoter' -> 'another', 'biggur' -> 'bigger', 'sparcky' -> 'sparky'."""
    m = am()
    out = []
    for t in toks:
        if t in words or t in STOP or t in m.english() or len(t) < 3 or t.isdigit():
            out.append(t)
            continue
        u = _unstretch(t)
        if u in words:
            out.append(u)
            continue
        found = {}
        for w in words:
            if len(w) < 3:
                continue
            hit = m._small_slip(u, w) or m._slip3(u, w)
            if not hit and len(u) >= 5 and len(w) >= 4:
                for a, b in ((m.sound(u), m.sound(w)), (m.sound(u, False), m.sound(w, False))):
                    if len(a) >= 3 and a == b:
                        hit = True
            if not hit and len(u) >= 5 and m.lead(u)[:1] == m.lead(w)[:1] and m.distance(m.lead(u), m.lead(w), 1) <= 1:
                hit = True
            if not hit and 6 <= len(u) < 8 and len(w) >= 5 and m._one_consonant_off(u, w) and u[:1] == w[:1] \
                    and m.distance(u, w, 2) <= 2:
                hit = True
            if hit:
                g = _group(w)
                # Within one meaning, the closest word, then the first in alphabetical order: never set order, which
                # Python randomises between runs ('littel' is 'little', not 'littler').
                key = (m.distance(u, w, 3), w)
                if g not in found or key < found[g][0]:
                    found[g] = (key, w)
        # a typo that fits two words ("bolck": block, black) is the one in his own things or the starters
        his = [w for _k, w in found.values() if w in prefer]
        out.append(next(iter(found.values()))[1] if len(found) == 1 else his[0] if len(his) == 1 else t)
    return out


def tokens(text):
    return re.findall(r"[a-z0-9']+", (text or "").lower().replace("’", "'"))


def load_vocab(path=TREE):
    """phrase (tuple of words) -> list of (slot, value, weak) from the Builder's own entries."""
    t = _tree(path)
    slots = {"powers": "powers", "temper": "temper", "abilities": "abilities", "parts": "parts", "scheme": "scheme",
             "outside": "outside", "roof": "roof", "windows": "windows", "foe": "foe", "detail": "detail"}
    out = {}
    for k in t["kinds"]:
        for f in k["forms"]:
            for s in f["slots"]:
                if s["id"] not in slots:
                    continue
                for e in s.get("entries", []):
                    for w in e.get("words", []):
                        weak = w.endswith("~")
                        ph = tuple(tokens(w.rstrip("~")))
                        if ph:
                            item = (slots[s["id"]], e["id"], weak)
                            if item not in out.setdefault(ph, []):
                                out[ph].append(item)
    return out


def load_own_vocab(kind, path=TREE):
    """the vocabulary read for one of his things of a kind with slots of its own (an item, a machine, a magic block):
    vocab()'s entries that fit that kind plus the kind's own slots (OWN_SLOTS)."""
    out = {}
    for ph, items in vocab().items():
        fit = [x for x in items if kind in FITS.get(x[0], set())]
        if fit:
            out[ph] = list(fit)
    base = set(out)   # a word the reader already read for it (a colour) keeps that reading: its own slots only add
    t = _tree(path)
    for k in t["kinds"]:
        if k["id"] != kind:
            continue
        for f in k["forms"]:
            for s in f["slots"]:
                if s["id"] not in OWN_SLOTS[kind]:
                    continue
                for e in s.get("entries", []):
                    if e["id"] == TURN_INTO:
                        continue   # needs its From and To pages: never a typed change ("turn my crown into a top hat")
                    # a look's own name too ("donut"): a word another MAKE owns (the snack machine's) means this look
                    # when he is changing one of his items
                    extra = [e["label"]] if s["id"] == "itemlook" and e.get("label") else []
                    for w in list(e.get("words", [])) + extra:
                        weak = w.endswith("~")
                        ph = tuple(tokens(w.rstrip("~")))
                        if ph and ph not in base:
                            item = (s["id"], e["id"], weak)
                            if item not in out.setdefault(ph, []):
                                out[ph].append(item)
    return out


_OWN_VOCAB = {}


def own_vocab(kind):
    if kind not in _OWN_VOCAB:
        _OWN_VOCAB[kind] = load_own_vocab(kind)
    return _OWN_VOCAB[kind]


def item_vocab():
    return own_vocab("item")


_VOCAB = None


def vocab():
    global _VOCAB
    if _VOCAB is None:
        _VOCAB = load_vocab()
    return _VOCAB


# Which kinds each operator fits (the Builder offers it only there).
FITS = {"powers": {"creature"}, "temper": {"creature"}, "abilities": {"creature"}, "parts": {"creature"},
        "speed": {"creature"}, "size": {"creature", "building"}, "scheme": {"creature", "item", "building"},
        "outside": {"building"}, "strength": {"item", "creature", "machine", "magic_block"}, "itemlook": {"item"},
        "power": {"item", "magic_block"}, "roof": {"building"}, "windows": {"building"}, "floors": {"building"},
        "look": {"machine"}, "ingredient": {"machine"}, "snack_powers": {"machine"}, "fill": {"machine"},
        "material": {"magic_block"}, "shape": {"item"}, "foe": {"creature"}, "detail": {"creature"}}
FITS["scheme"] = FITS["scheme"] | {"magic_block"}
# the slots a kind has of its own, read ONLY when every thing the wish names is of that kind, from that kind's own
# entries ("power" is an item's in one and a magic block's in the other: each reads its own)
OWN_SLOTS = {"item": {"itemlook", "power", "shape"}, "machine": {"look", "ingredient", "snack_powers", "fill"},
             "magic_block": {"material", "power"}}
# a slot of one choice: a word for it SETS it (a power that is a list, the snack's, adds)
ONE_CHOICE = {"itemlook", "power", "shape", "look", "ingredient", "fill", "material"}
TURN_INTO = "itempower:turn_into"
# a drawn building's roof and windows: one of each, so a word for one SETS it
SET_SLOTS = {"roof", "windows", "foe", "detail"}   # #445: whom it fights is one; a detailed creature is one choice
# a drawn building's floors, said RELATIVE to what it has ("one more floor", "another storey"); a count ("3 floors")
# depends on how many it has now, which the words do not say, so it is never read (the wish goes on as typed)
FLOOR_WORDS = {"floor", "floors", "storey", "storeys", "story", "stories", "level", "levels"}
FLOOR_UP = {"more", "another", "extra", "add"}
FLOOR_DOWN = {"fewer", "less", "lower"}
# a machine's ingredient, said with a verb of its own ("use sugar", "it takes milk"): read with the ingredient
USE_WORDS = {"use", "uses", "using", "takes", "take"}


def kind_of(what):
    w = (what or "").lower().replace(" ", "_")
    return "creature" if w in ("creature", "species", "mob", "ride") else "building" if w in ("building", "build") \
        else w if w in ("machine", "magic_block") else "item"


def fits(ops, what):
    k = kind_of(what)
    return all(k in FITS.get(o["slot"], set()) for o in ops)


def op_of(slot, value):
    if slot == "scheme":
        return {"op": "set", "slot": "scheme", "value": value}
    if slot == "temper":
        return {"op": "set", "slot": "temper", "value": value}
    if slot in ONE_CHOICE or slot in SET_SLOTS:
        return {"op": "set", "slot": slot, "value": value}
    return {"op": "add", "slot": slot, "value": value}


def starts(toks, phrases):
    for p in phrases:
        if tuple(toks[:len(p)]) == p:
            return len(p)
    return 0


def find_names(toks, things):
    """His things the wish names: by any word of its name that is not a common word, or its id. -> ids, used, named idx.

    `used` is every word any thing matched; `named` is the words the WINNING things matched: only
    those are never read as a change; a word only a losing thing matched ("make goldie gold" beside his Gold Bowl) may
    still be one, and is never counted as unread when nothing reads it."""
    hits, used, used_by = {}, set(), {}
    text = " ".join(toks)
    for th in things:
        name = [w for w in tokens(th["name"]) if w not in STOP and len(w) > 2]
        full = " ".join(tokens(th["name"]))
        if full and re.search(r"\b" + re.escape(full) + r"\b", text):
            hits[th["id"]] = 3
            for i, w in enumerate(toks):
                if w in tokens(th["name"]):
                    used.add(i)
                    used_by.setdefault(th["id"], set()).add(i)
            continue
        idw = [w for w in re.split(r"[_\d]+", th["id"].lower()) if len(w) > 2 and w not in STOP]
        score = 0
        for i, w in enumerate(toks):
            if w in name or w in idw or (w.endswith("s") and w[:-1] in name):
                score += 1
                used.add(i)
                used_by.setdefault(th["id"], set()).add(i)
        if score:
            hits[th["id"]] = score
    # A whole name that sits only inside a LONGER whole name the wish says is not named: "the mossy hut" is his Mossy
    # Hut, never also a thing called Hut (a gate's, in a long Gate B run).
    full_of = {}
    for th in things:
        full = " ".join(tokens(th["name"]))
        if hits.get(th["id"], 0) == 3 and full and re.search(r"\b" + re.escape(full) + r"\b", text):
            full_of[th["id"]] = full
    for tid, full in full_of.items():
        rest = text
        for longer in full_of.values():
            if len(longer) > len(full) and re.search(r"\b" + re.escape(full) + r"\b", longer):
                rest = re.sub(r"\b" + re.escape(longer) + r"\b", " | ", rest)
        if not re.search(r"\b" + re.escape(full) + r"\b", rest):
            hits.pop(tid, None)
    if not hits:
        return [], used, set()
    best = max(hits.values())
    ids = [k for k, v in hits.items() if v == best]
    return ids, used, set().union(*(used_by.get(k, set()) for k in ids))


def introduced_by_a(toks, i):
    """Is token i inside a noun phrase that starts with "a"/"an" ("a flying pig")? Then it describes a NEW thing."""
    j = i - 1
    while j >= 0 and toks[j] not in STOP:
        j -= 1
    return j >= 0 and toks[j] in ("a", "an")


HIS = {"the", "my", "that", "this", "those", "these", "his", "her", "your", "its"}   # make the thing after them his


def described_as_new(toks, i):
    """Is token i a NEW thing's word? When a word of its phrase before it says so ("the BEST pickaxe"), or when nothing
    makes it his and a description follows it ("boots that make him faster", "make me boots that glow")."""
    j = i - 1
    while j >= 0 and toks[j] not in STOP:
        if toks[j] in NEW_ADJ:
            return True
        j -= 1
    return (j < 0 or toks[j] not in HIS) and i + 1 < len(toks) and toks[i + 1] in DESCRIBES


def after_noun(toks, i):
    """Does token i come straight after a word that is not a common word, a change or a copy (so after a noun)?"""
    return i > 0 and toks[i - 1] not in STOP and toks[i - 1] not in CHANGE_CUES and toks[i - 1] not in AGAIN


def describing(toks, i):
    """Is the pronoun at i part of a description of a NEW thing, so never pointing at his last one? When a description
    began before it ("a sword THAT sets it on fire"), or it is the subject of one straight after its thing ("the best
    pickaxe IT CAN break bedrock"). A pronoun before any of that still points: "make it blue"."""
    if any(toks[k] in DESCRIBES and after_noun(toks, k) for k in range(1, i)):
        return True
    return after_noun(toks, i) and i + 1 < len(toks) and toks[i + 1] in MODALS


def stem(w):
    for suf in ("ing", "es", "s", "ed"):
        if len(w) > 4 and w.endswith(suf):
            return w[:-len(suf)]
    return w


_TERMS = None


def starter_terms():
    """Each starter's own words, the game's rule for when typed words mean it (templates.json `all` / `any`)."""
    global _TERMS
    if _TERMS is None:
        t = json.load(open(os.path.join(REPO, "src", "main", "resources", "starter-library", "templates.json")))
        _TERMS = {x["id"]: ([stem(w) for w in x.get("all", [])], [stem(w) for w in x.get("any", [])]) for x in t["templates"]}
    return _TERMS


def find_starters(toks, starters):
    """The starter the wish names: every one of its `all` words, the most of its `any` words (the game's own rule)."""
    have = {stem(t) for t in toks if t not in STOP}
    hits = []
    for st in starters:
        sid = st[0]
        terms = starter_terms().get(sid)
        if not terms:
            continue
        need, extra = terms
        if need and all(w in have for w in need):
            hits.append(("starter:" + sid, len(need) * 2 + sum(1 for w in extra if w in have and w not in need)))
    if not hits:
        return []
    best = max(h[1] for h in hits)
    return [h[0] for h in hits if h[1] == best]


def shape_cued(toks, i):
    """An item's SHAPE is read only as what to turn it into: "into (a) axe", or "make|turn my sword a staff"."""
    j = i - 1
    if j >= 0 and toks[j] in ("a", "an"):
        j -= 1
        if toks[0] in ("make", "turn"):
            return True
    return j >= 0 and toks[j] == "into"


FIGHT_VERBS = {"fights", "fight", "attacks", "attack", "battles", "hunts", "kills"}   # Java: RewishReader.FIGHT_VERBS


def found_foe(toks, i, read):
    """#445: (end, "mob:<id>") when a fight verb at i is followed by an installed creature's exact name (a mod's boss
    too), never Moddy's own; else None. The page's own foes are read by their words. Java: RewishReader.foundFoe."""
    if toks[i] not in FIGHT_VERBS:
        return None
    at = i + 1
    while at < len(toks) and toks[at] in ("the", "a", "an"):
        at += 1
    for n in range(3, 0, -1):
        if at + n > len(toks) or any(j in read for j in range(at, at + n)):
            continue
        for h in am().content_index().named_hits(" ".join(toks[at:at + n]), ("MOB",), 6):
            if not h["id"].startswith("moddingfromamod:"):
                return at + n, "mob:" + h["id"]
    return None


def read_ops(toks, used, named, v=None):
    """Every operator the Builder's words read in the wish, and the content words nothing read. A word of the thing it
    names (`named`, the winners' words) is never read; one only a losing thing matched may be, and is never unread."""
    ops, read = [], set(named)
    v = vocab() if v is None else v
    i = 0
    while i < len(toks):
        if i in read:
            i += 1
            continue
        hit = None
        for n in range(4, 0, -1):
            ph = tuple(toks[i:i + n])
            if len(ph) == n and ph in v:
                strong = [x for x in v[ph] if not x[2]]
                cands = strong or v[ph]
                if len(cands) == 1 or len({(c[0], c[1]) for c in cands}) == 1:
                    hit = (n, cands[0])
                    break
        w = toks[i]
        if hit and hit[1][0] == "shape" and not shape_cued(toks, i):
            hit = None                           # "those boots that make me jump": a noun, never what to turn it into
        if not hit:
            foe = found_foe(toks, i, read)       # #445: "fight the wither storm": any installed creature after a fight verb
            if foe:
                ops.append({"op": "set", "slot": "foe", "value": foe[1]})
                read.update(range(i, foe[0]))
                i = foe[0]
                continue
        if hit:
            n, (slot, value, _) = hit
            ops.append(op_of(slot, value))
            read.update(range(i, i + n))
            i += n
            continue
        if w in FLOOR_WORDS and i > 0 and (toks[i - 1] in FLOOR_UP or toks[i - 1] in FLOOR_DOWN) and i - 1 not in read:
            ops.append({"op": "step", "slot": "floors", "by": 1 if toks[i - 1] in FLOOR_UP else -1})
            read.update((i - 1, i))
            if i > 1 and toks[i - 2] in ("one", "1", "a") and i - 2 not in read:
                read.add(i - 2)                  # "one more floor"
            i += 1
            continue
        if w == "roof" and any(o["slot"] == "roof" for o in ops):
            read.add(i)                          # "a dome roof": the roof was named, "roof" says nothing more
            i += 1
            continue
        if (w in SIZE_UP or w in SIZE_DOWN) and describes_next(toks, i):
            read.add(i)                          # "the big house", "a tiny crown": it says which, or how big that is
            i += 1
            continue
        if w in SIZE_UP or w in SIZE_DOWN:
            ops.append({"op": "step", "slot": "size", "by": 1 if w in SIZE_UP else -1})
        elif w in FASTER or w in SLOWER:
            ops.append({"op": "step", "slot": "speed", "by": 1 if w in FASTER else -1})
        elif w in STRONGER or w in WEAKER:
            ops.append({"op": "step", "slot": "strength", "by": 1 if w in STRONGER else -1})
        else:
            i += 1
            continue
        read.add(i)
        i += 1
    if any(o["slot"] == "ingredient" for o in ops):
        read.update(j for j, t in enumerate(toks) if t in USE_WORDS)   # "use sugar": what goes in it was named
    unread = [toks[j] for j in range(len(toks)) if j not in read and j not in used and toks[j] not in STOP and toks[j] not in POINT
              and toks[j] not in CHANGE_CUES and toks[j] not in {"and", "also", "too", "please", "him", "her"}]
    seen, uniq = set(), []
    for o in ops:
        k = json.dumps(o, sort_keys=True)
        if k not in seen:
            seen.add(k)
            uniq.append(o)
    return uniq, unread


# Words a size word can come before and still be the change itself ("bigger and red", "huge size", "small again").
SIZE_TAIL = {"or", "than", "as", "again", "enough", "size", "sized", "then", "still"}


def describes_next(toks, i):
    """is the size word at i describing the word after it ("the big house", "a tiny crown", "a little bit bigger")
    rather than asking for a size change ("make it big", "bigger and red")? A size word directly before another
    word that is not a function word, a pointer, a size or speed word, or a tail like "again" describes that word."""
    if i + 1 >= len(toks):
        return False
    n = toks[i + 1]
    return not (n in STOP or n in POINT or n in SIZE_TAIL or n in SIZE_UP or n in SIZE_DOWN or n in FASTER
                or n in SLOWER or n in STRONGER or n in WEAKER)


def named_as_itself(toks, thing, names):
    """is his item named as ITSELF: pointed at, or by its whole name, or by its head noun (the last word of its
    name: "my wand" for Speedy Wand)? Never by a word that decorates it ("my dragon" is not his Dragon Shield)."""
    if thing["id"] not in names:
        return True   # pointed at ("make it a crown"): what he last made
    name = tokens(thing["name"])
    text = " ".join(toks)
    if name and re.search(r"\b" + re.escape(" ".join(name)) + r"\b", text):
        return True
    return bool(name) and (name[-1] in toks or name[-1] + "s" in toks)


def own_words(things, starters):
    """the words of his own things' names and the starters: a typo between two words prefers these."""
    ws = set()
    for t in things:
        ws |= set(tokens(t["name"]))
        ws |= {w for w in re.split(r"[_\d]+", t["id"].lower()) if len(w) > 2}
    for st in starters:
        need, extra = starter_terms().get(st[0], ([], []))
        ws |= set(need) | set(extra)
    return ws


def known_words(things, starters):
    """Every word the reader can read: its own lists, the Builder's words, his things' names, the starters' terms."""
    ws = set(POINT | AGAIN | CHANGE_CUES | NEW_CUES | SIZE_UP | SIZE_DOWN | FASTER | SLOWER | STRONGER | WEAKER)
    ws |= {"undo", "stop", "where", "take", "show", "back", "teleport", "find", "bring", "end"}
    for ph in vocab():
        ws |= set(ph)
    for t in things:
        ws |= set(tokens(t["name"]))
        ws |= {w for w in re.split(r"[_\d]+", t["id"].lower()) if len(w) > 2}
    for st in starters:
        need, extra = starter_terms().get(st[0], ([], []))
        ws |= set(need) | set(extra)
    return ws


def read(wish, things, starters, last):
    toks = respell(tokens(wish), known_words(things, starters), own_words(things, starters))
    out = {"intent": "new", "label": None, "ops": [], "verb": "", "band": "NOTHING", "unread": [], "candidates": []}
    if not toks:
        return out
    names, used, named = find_names(toks, things)
    if names and all(introduced_by_a(toks, i) or described_as_new(toks, i) for i in named):
        # "a flying pig" is a new pig, never his Piggy. Asked of the words the WINNING things matched (the winners' rule):
        # a word only a losing thing matched ("ride" in another thing's *_ride_* id) never makes the winner his.
        names, used, named = [], set(), set()
    if names and toks[0] in ("a", "an"):
        # A wish that STARTS "a …" describes something new: one of his things counts only by its whole name
        # ("a hat for Sparky"), never by a word its id or name shares ("a green dino i can ride" is not his *_ride_*).
        full = [th["id"] for th in things if tokens(th["name"])
                and re.search(r"\b" + re.escape(" ".join(tokens(th["name"]))) + r"\b", " ".join(toks))]
        names = [n for n in names if n in full]
        if not names:
            used, named = set(), set()
    st = find_starters(toks, starters)
    # "that"/"those"/"this" right after a NOUN starts a description ("the boots that make me jump"): not pointing.
    pointing = any(t in POINT and not (t in {"that", "those", "this", "these"} and after_noun(toks, i))
                   and not describing(toks, i)
                   for i, t in enumerate(toks))
    referent = names if names else ([last] if pointing and last else [])

    # ── a command: undo / back / go / stop, at the START of the wish ──
    if starts(toks, UNDO):
        rest = toks[starts(toks, UNDO):]
        if not rest or all(t in POINT | STOP | {"wish", "last"} for t in rest):
            return {**out, "intent": "command", "verb": "undo", "band": "SURE"}
    if starts(toks, BACK) and all(t in BACK_REST for t in toks[starts(toks, BACK):]):
        return {**out, "intent": "command", "verb": "back", "band": "SURE"}
    if starts(toks, GO):
        rest = toks[starts(toks, GO):]
        if rest and rest[0] not in {"make", "build", "get"} and names:
            return {**out, "intent": "command", "verb": "go", "label": names[0] if len(names) == 1 else None,
                    "band": "SURE" if len(names) == 1 else "CLOSE", "candidates": list(names)}
    if toks[0] == "stop" or toks[:3] == ["make", "it", "stop"]:
        rest = [t for t in toks[1:] if t not in STOP and t not in POINT and t != "stop"]
        if len(rest) <= 2:
            return {**out, "intent": "command", "verb": "stop", "band": "SURE" if not rest else "CLOSE"}

    # ── "like my X": a NEW one like it, never his X changed ──
    if "like" in toks and (names or pointing):
        return {**out, "intent": "new", "label": names[0] if len(names) == 1 else None}

    # ── a copy: "another X", "X again", "one more" ──
    again = [t for t in toks if t in AGAIN]
    if again and not (set(toks) & (SIZE_UP | SIZE_DOWN)):
        ops, unread = read_ops(toks, used, named)
        rest = [t for t in unread if t not in AGAIN]
        if not ops and st and not names:
            # A starter: its own words are what named it, so they are read.
            terms = set()
            for sid in st:
                need, extra = starter_terms().get(sid[len("starter:"):], ([], []))
                terms.update(need)
                terms.update(extra)
            left = [t for t in rest if stem(t) not in terms]
            if len(left) <= 1:
                return {**out, "intent": "copy", "label": st[0] if len(st) == 1 else None,
                        "band": "SURE" if len(st) == 1 and not left else "CLOSE", "candidates": list(st)}
        target = names if names else ([last] if last and (pointing or not rest) else [])
        if not ops and len(rest) <= 1:
            if len(target) == 1:
                return {**out, "intent": "copy", "label": target[0], "band": "SURE" if not rest else "CLOSE",
                        "candidates": list(target)}
            if len(target) > 1:
                return {**out, "intent": "copy", "label": None, "band": "CLOSE", "candidates": list(target)}
            return {**out, "intent": "copy", "band": "NOTHING"}

    # ── an edit: a referent and a change ──
    if referent or (pointing and not last):
        ops, unread = read_ops(toks, used, named)
        by_id = {t["id"]: t for t in things}
        kinds = {kind_of(by_id[x]["what"]) for x in referent if x in by_id}
        own = next(iter(kinds)) if len(kinds) == 1 and next(iter(kinds)) in OWN_SLOTS else None
        if own and all(x in by_id and named_as_itself(toks, by_id[x], names) for x in referent):
            # his ITEM, MACHINE or MAGIC BLOCK: its own slots are read too (an item's look and power, a machine's snack,
            # a block's material and power), and only what fits it; typos respelt against those words as well
            known = known_words(things, starters)
            for ph in own_vocab(own):
                known |= set(ph)
            itoks = respell(tokens(wish), known, own_words(things, starters))
            if len(itoks) == len(toks):
                ops, unread = read_ops(itoks, used, named, own_vocab(own))
        new_words = [t for t in toks if t in NEW_CUES]
        if not ops and not unread:
            return out
        if new_words and not referent:
            return out
        if not referent:
            return {**out, "intent": "edit", "ops": ops, "band": "NOTHING", "unread": unread}
        by = {t["id"]: t for t in things}
        fitting = [x for x in referent if x in by and fits(ops, by[x]["what"])]
        if ops and referent and not fitting:
            # what it asks does not fit the thing (a castle cannot glow, bombs cannot hop): the Magician's
            return {**out, "intent": "edit", "label": referent[0] if len(referent) == 1 else None, "band": "NOTHING",
                    "unread": unread}
        referent = fitting or referent
        label = referent[0] if len(referent) == 1 else None
        band = "SURE" if label and ops and not unread else ("CLOSE" if ops and not unread else "NOTHING")
        return {**out, "intent": "edit", "label": label, "ops": ops if not unread else [], "band": band,
                "unread": unread, "candidates": list(referent) if band != "NOTHING" else []}
    return out
