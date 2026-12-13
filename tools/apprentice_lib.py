"""apprentice_lib.py — what every Apprentice tool shares: the Builder tree, the wish corpus, a "pick"
(one filled-in Builder make) and how to say it in words, and the calls to an offline model.

A PICK is what the matcher emits and the judge reads:

    {"kind": "ride", "form": "ready", "picks": {"from": ["bodies/t_rex"], "scheme": ["forest"], "size": ["2"]}}

Every id is a tile the Builder's own menus show, read from the tree export. `./gradlew test --tests
'*BuilderTreeTest'` GENERATES it from the menus (wishbuilder/BuilderTree) as `build/builder-tree.json`, and the
refresh records it, with the tree's fingerprint, as `corpus/apprentice/builder-tree.json.gz`: the tree every committed
number was measured on, which a tool reads by default. A slot the pick leaves out takes the tree's default.

PUBLIC SETS AND PRIVATE ONES (docs/APPRENTICE_REFRESH.md). Everything under corpus/apprentice/ here is model-written.
A maintainer who also holds wishes that may not be published (play-test wishes, sealed test sets) plugs them in with
two variables, and the same tools measure them: $APPRENTICE_WISHES names a Python file whose corpus() returns that
bank, and $APPRENTICE_DATA a directory for what depends on it (the layer's recorded answers, the typo suite, sealed
sets, held-out nouns). Neither is needed here.

Nothing here judges whether a pick meets a wish. That is a judge's job (a model, offline), and it must never
be done with keywords: keywords are the matcher's own signal, so the two would agree exactly where both are wrong.
"""
import hashlib
import json
import os
import re
import subprocess
import tempfile

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
HOME = os.path.join(REPO, "corpus", "apprentice")
BUILT_TREE = os.path.join(REPO, "build", "builder-tree.json")      # what BuilderTreeTest writes
TREE_PATH = os.environ.get("APPRENTICE_TREE") or os.path.join(HOME, "builder-tree.json.gz")   # what was measured on
DATA = os.environ.get("APPRENTICE_DATA") or HOME
HOLDOUT = os.path.join(os.path.dirname(DATA), "holdout")           # held-out nouns, where a maintainer keeps them


# ---------------------------------------------------------------------------------------------- the tree

# : a FOUND entry. Besides the picks the menus list, the real-animal form takes any installed
# creature ("mob:<id>") and Supplies any installed item ("item:<id>"), as content/ContentIndex finds them (the same
# search the Magician's find_content uses). The entry is made up from the index: its label is the thing's English name.
# The Java twin is BuilderTree.found.
FOUND = {("creature", "animal", "from"): ("mob:", "MOB"), ("supplies", "ready", "from"): ("item:", "ITEM"),
         ("rule", "rule", "who"): ("mob:", "MOB")}     # #377: a rule may be about any installed creature
FIGHTS, FOE_SLOT = "ability:fights", "foe"   # #445: BuilderFights.ABILITY and .SLOT
FARM_ANIMALS = ("cow", "pig", "sheep", "chicken", "rabbit")   # Java: BuilderFlow.FARM_ANIMALS


def can_fight(mob_id):
    """#452: can a game mob of this pick ("mob:minecraft:wolf") fight, off the game? Any but a farm animal (Java:
    BuilderFlow.canFight; the game also asks the mob's own attributes)."""
    path = mob_id.split(":")[-1] if mob_id else ""
    return path not in FARM_ANIMALS
OWN = "moddingfromamod:"                 # never Moddy's own things (his watch, a wish carrier): those are made, not found
_CONTENT = None


def content_entries():
    """{(kind, id): name} for every installed thing in the committed snapshot (corpus/apprentice/content-index.json)."""
    global _CONTENT
    if _CONTENT is None:
        path = os.path.join(HOME, "content-index.json")
        _CONTENT = {}
        if os.path.exists(path):
            with open(path) as f:
                for i, k, n in json.load(f)["entries"]:
                    _CONTENT.setdefault((k, i), n)
    return _CONTENT


# §4: Turn-into's From and To take an installed BLOCK found by name ("turnfrom:found:<id>", "turnto:found:<id>"),
# never a refused one (BuilderFind.refused) nor a material whose block and item differ (TurnInto.MATERIALS: the To page
# names those). The Java twins are BuilderTree.foundTurn, BuilderTurnInto.facts and Apprentice.foundMaterial.
TURN_FOUND = {"turn_from": "turnfrom:found:", "turn_to": "turnto:found:"}
# #3043 A7(b): "what do I do now?" typed into the wish box, answered from his goal list. The twin of
# wishbuilder/ApprenticeGuide (same spellings, same pattern; both held to src/test/resources/apprentice/guide-asks.json).
GUIDE_SPELT = {"wat": "what", "wut": "what", "wht": "what", "whta": "what", "waht": "what", "whatt": "what",
               "whats": "what is", "wats": "what is", "wuts": "what is", "im": "i am", "nxt": "next", "nex": "next",
               "nexxt": "next", "nxet": "next", "stuk": "stuck", "stcuk": "stuck", "shud": "should", "shoud": "should",
               "shold": "should", "sposed": "supposed", "suposed": "supposed", "supossed": "supposed", "sopposed": "supposed",
               "supposd": "supposed", "du": "do", "dew": "do", "noe": "now", "nw": "now", "i'm": "i am", "what's": "what is"}
_G_FILL = "(?:moddy|please|pls|plz|ok|okay|so|um|umm|hey|help|help me|now|then|here|again)"
_G_WHEN = "(?: now| next| then| here| after this| after that)?"
_G_CORE = ("(?:what (?:do|should|can|shall|must) i do" + _G_WHEN
           + "|what (?:do|should) i do (?:now|next) moddy"
           + "|what (?:is|comes) next"
           + "|what now|what next"
           + "|what (?:am|was) i supposed to do" + _G_WHEN
           + "|what (?:do|should) i (?:have|need|got) to do" + _G_WHEN
           + "|what is my (?:next )?goal"
           + "|where (?:do|should) i go" + _G_WHEN
           + "|i am stuck(?: what (?:do|should) i do" + _G_WHEN + ")?)")
_G_ASKS = re.compile("(?:" + _G_FILL + " )*" + _G_CORE + "(?: " + _G_FILL + ")*")


def guide_canon(words):
    out = []
    for t in re.split(r"[^a-z']+", (words or "").lower().replace("\u2019", "'")):
        t = t.strip("'")
        if t:
            out.append(GUIDE_SPELT.get(t, t.replace("'", "")))
    return " ".join(out)


def asks_next(words):
    """True when the WHOLE wish asks what to do next (ApprenticeGuide.asks)."""
    c = guide_canon(words)
    return bool(c) and _G_ASKS.fullmatch(c) is not None


# #3043 A7: "take me to my castle", the thing he names. The twin of wishbuilder/ApprenticeVisit (same spellings, same
# pattern; both held to src/test/resources/apprentice/visit-asks.json).
VISIT_SPELT = {"tak": "take", "taek": "take", "tkae": "take", "brng": "bring", "telaport": "teleport", "teliport": "teleport",
               "teleprt": "teleport", "telport": "teleport", "wanna": "want to", "plz": "please", "pls": "please",
               "mi": "me", "bak": "back", "mah": "my"}
_V_FILL = "(?:moddy|please|ok|okay|so|um|hey|now|again|right now|quick|quickly)"
_V_ASKS = re.compile("(?:" + _V_FILL + " )*"
                     "(?:(?:can you|could you|will you|i want to|i would like to|let me|i need to) )?"
                     "(?:(?:take|bring|send|teleport|tp|warp|zap|get) (?:me )?|(?:go|travel|fly|warp|teleport|tp|get|head) )"
                     "(?:back |home |right |straight )?(?:to |into |inside |over to )?my (.+?)(?: " + _V_FILL + ")*")


def visit_canon(words):
    out = []
    for t in re.split(r"[^a-z0-9']+", (words or "").lower().replace("\u2019", "'")):
        t = t.replace("'", "")
        if t:
            out.append(VISIT_SPELT.get(t, t))
    return " ".join(out)


_V_PLACE = re.compile("(?:" + _V_FILL + " )*"
                      "(?:(?:can you|could you|will you|i want to|i would like to|let me|i need to) )?"
                      "(?:(?:take|bring|send|teleport|tp|warp|zap|get) (?:me )?|(?:go|travel|fly|warp|teleport|tp|get|head) )"
                      "(?:right |straight )?(?:to |into |inside |over to )(?:a |an |the |some )?(.+?)(?: " + _V_FILL + ")*")


def visit_place_target(words):
    """#401: the place the WHOLE wish asks to go to when it is not his ("sky temple"), or None
    (ApprenticeVisit.placeTarget)."""
    if visit_target(words) is not None:
        return None
    m = _V_PLACE.fullmatch(visit_canon(words))
    if not m:
        return None
    x = m.group(1).strip()
    return None if not x or x.startswith("my ") or len(x.split(" ")) > 4 else x


def visit_target(words):
    """The thing the WHOLE wish asks to go to ("castle"), or None (ApprenticeVisit.target)."""
    m = _V_ASKS.fullmatch(visit_canon(words))
    if not m:
        return None
    x = re.sub(r"^(?:own |very own )", "", m.group(1)).strip()
    return None if not x or len(x.split(" ")) > 4 else x


REFUSED_WORDS = {"portal", "spawner", "bedrock", "chest", "barrel", "hopper", "dispenser", "dropper", "shulker", "command",
                 "structure", "jigsaw", "barrier", "debug", "spawn", "vault", "beacon"}   # 2401: not "egg"; not "void"
REFUSED_IDS = {"water", "lava", "fire", "soul_fire", "bubble_column", "end_portal_frame", "reinforced_deepslate",
               "furnace", "blast_furnace", "smoker", "brewing_stand", "crafter", "lectern", "chiseled_bookshelf",
               "decorated_pot", "light", "knowledge_book", "test_block", "test_instance_block", "moving_piston",
               "piston_head", "frosted_ice", "budding_amethyst", "trial_key", "ominous_trial_key", "player_head",
               "petrified_oak_slab",
               # 2304: with no contents these are "Uncraftable Potion" / "Uncraftable Tipped Arrow"; a potion is the drink
               "potion", "splash_potion", "lingering_potion", "tipped_arrow", "dragon_egg"}
MATERIAL_IDS = {"minecraft:" + x for pair in (
    ("gold_block", "gold_ingot"), ("iron_block", "iron_ingot"), ("diamond_block", "diamond"),
    ("emerald_block", "emerald"), ("copper_block", "copper_ingot"), ("coal_block", "coal"),
    ("netherite_block", "netherite_ingot"), ("lapis_block", "lapis_lazuli"), ("redstone_block", "redstone"),
    ("quartz_block", "quartz"), ("amethyst_block", "amethyst_shard"), ("slime_block", "slime_ball"),
    ("snow_block", "snowball"), ("glowstone", "glowstone_dust"), ("bone_block", "bone"),
    ("dried_kelp_block", "dried_kelp"), ("raw_iron_block", "raw_iron"), ("raw_gold_block", "raw_gold"),
    ("raw_copper_block", "raw_copper"), ("hay_block", "wheat"), ("melon", "melon_slice")) for x in pair}
_SMELTING = None


def refused(cid):
    """BuilderFind.refused: what a search never offers."""
    if not cid or cid.startswith(OWN) or ":" not in cid:
        return True
    path = cid.split(":", 1)[1].lower()
    return path in REFUSED_IDS or any(w in REFUSED_WORDS for w in re.split(r"[^a-z0-9]+", path))


def turn_block(cid):
    """May the Apprentice find this id as a Turn-into material: an installed block, not refused, not a material."""
    return not refused(cid) and ("BLOCK", cid) in content_entries() and cid not in MATERIAL_IDS


def _smelting():
    global _SMELTING
    if _SMELTING is None:
        with open(os.path.join(REPO, "src", "main", "resources", "items", "smelting.json")) as f:
            _SMELTING = json.load(f)
    return _SMELTING


def _turn_found_entry(slot, eid):
    cid = eid[len(TURN_FOUND[slot]):]
    if refused(cid):
        return None
    c = content_entries()
    block, item = ("BLOCK", cid) in c, ("ITEM", cid) in c
    if not (block or item):
        return None
    name = c.get(("ITEM", cid)) or c.get(("BLOCK", cid))
    only = {"power": ["itempower:turn_into"]}
    if slot == "turn_from":
        sb = block and cid in _smelting()["blocks"]
        si = item and cid in _smelting()["items"]
        facts = {"block": "1" if block else "0", "item": "1" if item else "0", "smeltBlock": "1" if sb else "0",
                 "smeltItem": "1" if si else "0", "smelts": "1" if sb or si else "0",
                 "furnaceDefault": "1" if sb or si else "0", "members": "1", "sole": cid}
    else:
        facts = {"cue": "into", "furnace": "0", "block": cid if block else "", "item": cid if item else ""}
    return {"id": eid, "label": name, "words": [], "only": only, "facts": facts}


_DROPS = None


def drop_motions(tree=None):
    """: the motions that drop creatures (BuilderEvents.dropMotions): the motions a farm-animal 'what' fits."""
    global _DROPS
    if _DROPS is None:
        t = tree or load_tree()
        e = next((x for x in t.slot("event", "made_up", "what")["entries"] if x["id"] == "what:minecraft:chicken"), None)
        _DROPS = list((e or {}).get("only", {}).get("motion", []))
    return _DROPS



def _mob_whens():
    """The triggers a rule's mob follows (the WHO page's own tiles say: "when:mob_spawns", "when:mob_dies")."""
    out = []
    for e in load_tree().slot("rule", "rule", "who")["entries"]:
        out += [w for w in (e.get("only") or {}).get("when", []) if w not in out]
    return out


def found_entry(kind, form, slot, eid):
    if kind == "event" and slot == "what" and eid and eid.startswith("what:"):   # : "it rains slimes"
        cid = eid[len("what:"):]
        if cid.startswith(OWN) or ":" not in cid:
            return None
        name = content_entries().get(("MOB", cid))
        if name is None:                 # #379: a boss too (the event brings one: SpawnBudget)
            return None
        import english
        many = english.plural(name, True)
        return {"id": eid, "label": many, "words": [many.lower(), name.lower()], "only": {"motion": drop_motions()}}
    if slot in TURN_FOUND:
        return _turn_found_entry(slot, eid) if eid and eid.startswith(TURN_FOUND[slot]) else None
    if slot == FOE_SLOT and form in ("ready", "animal") and eid and eid.startswith("mob:"):   # #445/#452: any creature
        cid = eid[len("mob:"):]
        name = None if cid.startswith(OWN) else content_entries().get(("MOB", cid))
        return None if name is None else {"id": eid, "label": name, "words": [], "only": {}, "facts": {}}
    rule = FOUND.get((kind, form, slot))
    if not rule or not eid or not eid.startswith(rule[0]):
        return None
    cid = eid[len(rule[0]):]
    if cid.startswith(OWN):
        return None
    name = content_entries().get((rule[1], cid))
    if name is None:
        return None
    if (kind, form, slot) == ("rule", "rule", "who"):     # #377: as the listed mobs are, after a mob trigger only
        return {"id": eid, "label": name, "words": [], "only": {"when": _mob_whens()}}
    import english                       # : "3 real foxes" (Java: Found.facts through English.plural)
    facts = {"found": "1", "one": name.lower(), "many": english.plural(name, rule[1] == "MOB").lower(), "usual": "1",
             "most": "64"}
    return {"id": eid, "label": name, "words": [], "facts": facts}


class Tree:
    def __init__(self, data):
        self.data = data
        self.kinds = {k["id"]: k for k in data["kinds"]}

    def form(self, kind, form):
        for f in self.kinds[kind]["forms"]:
            if f["id"] == form:
                return f
        return None

    def slot(self, kind, form, slot):
        f = self.form(kind, form)
        for s in (f["slots"] if f else []):
            if s["id"] == slot:
                return s
        return None

    def entry(self, kind, form, slot, eid):
        s = self.slot(kind, form, slot)
        for e in (s["entries"] if s else []):
            if e["id"] == eid:
                return e
        return found_entry(kind, form, slot, eid)

    def digest(self):
        """A short hash of everything a pick can name: a gold label is about THIS tree's entries."""
        ids = []
        for k in self.data["kinds"]:
            for f in k["forms"]:
                for s in f["slots"]:
                    for e in s["entries"]:
                        ids.append("/".join((k["id"], f["id"], s["id"], e["id"], e["label"])))
        return hashlib.sha1("\n".join(ids).encode()).hexdigest()[:12]


def count_most(tree, pick):
    """: the most creatures this make may bring, by the world's spawn rules (BuilderCounts.most, default world)."""
    c = tree.data.get("counts") or {}
    if pick["kind"] != "creature":
        return int(c.get("other", 5))
    f = (pick["picks"].get("from") or [""])[0]
    if not f.startswith("mob:"):
        return int(c.get("sculpted", 50))
    path = f.split(":")[-1]
    ns = f.split(":")[1] if f.count(":") >= 2 else "minecraft"
    cls = "vanilla"
    if ns == "minecraft":
        for k, ids in (c.get("members") or {}).items():
            if path in ids:
                cls = k
    return max(1, min(int(c.get("top", 100)), int((c.get("perWish") or {}).get(cls, 100))))


def load_tree(path=TREE_PATH):
    """The tree the committed numbers were measured on (corpus/apprentice/builder-tree.json.gz), or `path`."""
    if not os.path.exists(path):
        raise SystemExit(f"{os.path.relpath(path, REPO)} is missing. The refresh records it from the Builder's menus:\n"
                         "    ./tools/apprentice-refresh.sh")
    import gzip
    with (gzip.open(path, "rt") if path.endswith(".gz") else open(path)) as f:
        return Tree(json.load(f))


def keyword_only():
    """{slot id: {"why", "revisit"?}}: the slots the trained layer does not read (corpus/apprentice/layer/keyword-only.json).
    The ONE list: the layer trainer and the sensitivity suite read it, and ApprenticeSlotCoverageTest fails a slot that
    is neither trained nor in it."""
    with open(os.path.join(HOME, "layer", "keyword-only.json")) as f:
        return json.load(f)["slots"]


# ---------------------------------------------------------------------------------------------- the corpus

def half(wish_id):
    """Which half a wish is in: `tune` is what the matcher and its words may be fitted to, `report` is only ever
    read for the number. Fixed by the id, so a wish never changes sides."""
    return "tune" if int(hashlib.sha1(wish_id.encode()).hexdigest(), 16) % 2 == 0 else "report"


def corpus():
    """The plugged-in wish bank ($APPRENTICE_WISHES: a Python file whose corpus() returns
    [{"id", "text", "source", "class", "half"}]), or none. The public sets need none: their wishes are the sensitivity
    cases, built from the tree."""
    path = os.environ.get("APPRENTICE_WISHES")
    if not path:
        return []
    import importlib.util
    spec = importlib.util.spec_from_file_location("apprentice_wishes", path)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod.corpus()


# A child's misspellings, deterministic: the same wish always gets the same variant. Each rule is a way a
# seven-year-old really spells (a dropped double, a swapped pair, a vowel left out, a sound spelt as it is heard).
_SOUNDS = [("ph", "f"), ("ck", "k"), ("qu", "kw"), ("ight", "ite"), ("ea", "ee"), ("ou", "ow"), ("tion", "shun"),
           ("ce", "se"), ("ie", "y"), ("oo", "u"), ("er", "ur"), ("le", "el")]


def _misspell_word(w, n):
    rules = []
    for i in range(len(w) - 1):
        if w[i] == w[i + 1]:
            rules.append(w[:i] + w[i + 1:])                      # dragon / giraffe -> girafe
    for a, b in _SOUNDS:
        if a in w:
            rules.append(w.replace(a, b, 1))                      # phoenix -> foenix
    for i in range(1, len(w) - 2):
        rules.append(w[:i] + w[i + 1] + w[i] + w[i + 2:])         # castle -> casatle
    for i in range(1, len(w) - 1):
        if w[i] in "aeiou":
            rules.append(w[:i] + w[i + 1:])                       # dragon -> dragn
    for i in range(1, len(w)):
        if w[i] not in "aeiou" and w[i - 1] in "aeiou":
            rules.append(w[:i] + w[i] + w[i:])                    # robot -> robbot
    rules = [r for r in dict.fromkeys(rules) if r != w]
    return rules[n % len(rules)] if rules else w


def misspell(wish_id, text):
    """The misspelt twin of a wish: its one or two longest words respelt. Punctuation and case are kept as typed."""
    words = re.findall(r"[A-Za-z]+", text)
    long_ones = sorted({w for w in words if len(w) >= 5}, key=lambda w: (-len(w), w))
    if not long_ones:
        return text
    seed = int(hashlib.sha1(("misspell:" + wish_id).encode()).hexdigest(), 16)
    out = text
    for j, w in enumerate(long_ones[: 1 + seed % 2]):
        bad = _misspell_word(w.lower(), seed >> (8 * (j + 1)))
        out = re.sub(r"\b" + re.escape(w) + r"\b", bad, out, count=1)
    return out


# ---------------------------------------------------------------------------------------------- a pick

def pick_key(pick):
    """One pick, one string: the cache and the gold set are keyed by it. Defaults are written out first, so a pick
    that names its default and one that leaves it out are the same pick."""
    slots = ";".join(f"{s}={','.join(sorted(v))}" for s, v in sorted(pick["picks"].items()) if v)
    return f"{pick['kind']}/{pick['form']}:{slots}"


def filled(tree, pick):
    """The pick with every slot it left out set to the tree's default (what pressing past the page gives)."""
    form = tree.form(pick["kind"], pick["form"])
    out = {}
    for s in form["slots"]:
        chosen = list(pick["picks"].get(s["id"], []))
        if not chosen:
            d = s["default"]
            if d and d != "as_is":
                chosen = [d]
            elif not d and s["required"]:
                # What a later slot already names counts too.
                chosen = [first_fitting(tree, pick, s, {**{k: v for k, v in pick["picks"].items() if v}, **out})]
        if s["id"] == "who" and not _mob_trigger(tree, pick, out):
            chosen = []
        if (s["id"] == "abilities" and pick["picks"].get(FOE_SLOT) and FIGHTS not in chosen
                and any(e["id"] == FIGHTS for e in s["entries"])):
            chosen = chosen + [FIGHTS]           # #445: a foe named ("fights zombies") is its "Fights..." move's
        if s["id"] == FOE_SLOT and any(x["id"] == "abilities" for x in form["slots"]) \
                and FIGHTS not in out.get("abilities", []):
            chosen = []                          # #445: whom it fights is asked only after its "Fights..." move
            #                                      (#452: a game mob's form has no moves slot: its foe IS the move)
        out[s["id"]] = [c for c in chosen if c]
    # A snack machine's ingredient, unnamed, is its food's own.
    if pick["form"] == "composed" and not pick["picks"].get("ingredient"):
        look = tree.entry(pick["kind"], "composed", "look", out["look"][0])
        out["ingredient"] = [look["facts"]["ingredient"]]
    return {"kind": pick["kind"], "form": pick["form"], "picks": out}


def _mob_trigger(tree, pick, out):
    who = tree.slot(pick["kind"], pick["form"], "who")
    when = (out.get("when") or [""])[0]
    return bool(who) and when in who["entries"][0]["only"]["when"]


def _goes_with(e, so_far):
    return all(not so_far.get(other) or so_far[other][0] in allowed for other, allowed in e.get("only", {}).items())


def first_fitting(tree, pick, slot, so_far):
    # Apprentice.FIRST_FOR: an entry that is the FIRST choice of what a slot it depends on already holds wins
    # (a twister's unnamed material is wind, never the wave's water that happens to come first in the list).
    for e in slot["entries"]:
        first_for = e.get("facts", {}).get("first_for")
        if first_for and any(so_far.get(other) and so_far[other][0] in first_for.split(",") for other in e.get("only", {})):
            return e["id"]
    for e in slot["entries"]:
        fits = _goes_with(e, so_far)
        # 2216: an entry that is the default only when every pick of another slot has a fact ("What a furnace makes",
        # when every From has a furnace result); otherwise the next that fits.
        when = e.get("facts", {}).get("defaultWhen")
        if fits and when is not None:
            other_slot, fact = when.split(":", 1)
            other = tree.slot(pick["kind"], pick["form"], other_slot)
            vals = so_far.get(other_slot) or []
            ent = {x["id"]: x for x in other["entries"]} if other else {}
            fits = bool(other) and bool(vals) and all(v in ent and ent[v].get("facts", {}).get(fact) == "1" for v in vals)
        if fits:
            return e["id"]
    return ""


TURN_MOST_MEMBERS = 16      # BuilderTurnInto.MOST_MEMBERS (make_item's PickList.MAX)


def _effective(trigger, block_side, item_side):
    """datapack/TurnInto.effective: the mode an item of this trigger really runs in, or None."""
    if trigger == "machine":
        return "inventory" if item_side else None
    if trigger in ("held", "on_use_done"):
        if block_side and item_side:
            return "aim"
        return "inventory" if item_side else "blocks" if block_side else None
    return "blocks" if block_side else None


def turn_problem(tree, pick, full):
    """2216: why 'Turn things into...' cannot be made from these picks, or None (Apprentice.turnProblem's twin)."""
    fs = tree.slot(pick["kind"], pick["form"], "turn_from")
    ts = tree.slot(pick["kind"], pick["form"], "turn_to")
    sh = tree.slot(pick["kind"], pick["form"], "shape")
    frm, to, shape = full.get("turn_from") or [], full.get("turn_to") or [], full.get("shape") or []
    if not (fs and sh and frm and shape):
        return None
    fe = {x["id"]: x for x in fs["entries"]}
    for i in frm:                                  # §4: a block found by name
        if i not in fe and i.startswith(TURN_FOUND["turn_from"]):
            e = _turn_found_entry("turn_from", i)
            if e is not None:
                fe[i] = e
    se0 = next((x for x in sh["entries"] if x["id"] == shape[0]), None)
    trig0 = (se0 or {}).get("facts", {}).get("trigger", "")
    if se0 is not None and trig0 not in ("held", "on_use_done", "machine"):
        # : an item that works on what it hits changes blocks only (BuilderTurnInto.offered): no raw food on an axe
        for i in frm:
            f = fe.get(i, {}).get("facts")
            if f is not None and f.get("block") != "1":
                return f"turn_from: '{i}' is not a block, and a {trig0} item changes blocks only"
    if not (ts and to):
        return None
    te = next((x for x in ts["entries"] if x["id"] == to[0]), None) or found_entry(pick["kind"], pick["form"], "turn_to", to[0])
    se = next((x for x in sh["entries"] if x["id"] == shape[0]), None)
    if te is None or se is None:
        return None
    tf = te.get("facts", {})
    trigger = se.get("facts", {}).get("trigger", "")
    members, block, item, smelt_block, smelt_item = 0, False, False, False, False
    for i in frm:
        f = fe.get(i, {}).get("facts")
        if f is None:
            continue
        members += int(f.get("members", "1"))
        block |= f.get("block") == "1"
        item |= f.get("item") == "1"
        smelt_block |= f.get("smeltBlock") == "1"
        smelt_item |= f.get("smeltItem") == "1"
    if members > TURN_MOST_MEMBERS:
        return f"turn_from: {members} things at once, at most {TURN_MOST_MEMBERS}"
    furnace = tf.get("furnace") == "1"
    block_side = smelt_block if furnace else block and bool(tf.get("block", ""))
    item_side = smelt_item if furnace else item and bool(tf.get("item", ""))
    if _effective(trigger, block_side, item_side) is None:
        return f"turn_to: '{to[0]}' cannot be made from these on a {trigger} item"
    sole = fe.get(frm[0], {}).get("facts", {}).get("sole", "") if len(frm) == 1 else ""
    if sole and sole == tf.get("block", ""):
        return f"turn_to: '{to[0]}' is what it is already"
    return None


def problems(tree, pick):
    """Why the Builder could not make this pick by hand; empty when it could. The Java port re-checks every pick
    by pressing it through the real menus and lowering it, which is the check that counts; this one is the cheap
    twin the Python back-test runs on every emitted pick."""
    out = []
    form = tree.form(pick.get("kind"), pick.get("form")) if pick.get("kind") in tree.kinds else None
    if form is None:
        return [f"no {pick.get('kind')}/{pick.get('form')} in the tree"]
    full = filled(tree, pick)["picks"]
    # #452: a game mob is set on a foe, or made a guard, only where it can fight (Java: Apprentice.problems, with
    # BuilderFlow.canFight's off-game rule: any mob but a farm animal)
    picks = pick.get("picks", {})
    if pick.get("form") == "animal" and (picks.get(FOE_SLOT) or picks.get("acts", [""])[0] == "guard") \
            and not can_fight((picks.get("from") or [""])[0]):
        out.append(f"{FOE_SLOT}: a {(picks.get('from') or [''])[0].split(':', 1)[-1]} cannot fight")
    known = {s["id"] for s in form["slots"]}
    for sid in pick["picks"]:
        if sid not in known:
            out.append(f"{sid}: this form has no such slot")
    for s in form["slots"]:
        chosen = full.get(s["id"], [])
        if len(chosen) > s["most"]:
            out.append(f"{s['id']}: {len(chosen)} picked, at most {s['most']}")
        # 2216: a slot whose entries all go only with some other pick is asked only for those: required there only.
        if s["required"] and not chosen and any(_goes_with(e, full) for e in s["entries"]):
            out.append(f"{s['id']}: required")
        for c in chosen:
            e = next((x for x in s["entries"] if x["id"] == c), None) or found_entry(pick["kind"], pick["form"], s["id"], c)
            if e is None:
                out.append(f"{s['id']}: '{c}' is not offered")
                continue
            for other, allowed in e.get("only", {}).items():
                if full.get(other) and full[other][0] not in allowed:
                    out.append(f"{s['id']}: '{c}' does not go with {other}={full[other][0]}")
        for a, b in s.get("clashes", []):
            if a in chosen and b in chosen:
                out.append(f"{s['id']}: {a} and {b} cannot go together")
    if "parts" in full and full["parts"] and full.get("from"):
        body = tree.entry(pick["kind"], pick["form"], "from", full["from"][0])
        facts = (body or {}).get("facts", {})
        if "partBudget" in facts:
            cost = sum(int(facts.get("cost:" + p, 0)) for p in full["parts"])
            if cost > int(facts["partBudget"]):
                out.append(f"parts: {cost} boxes on a body that takes {facts['partBudget']}")
    turn = turn_problem(tree, pick, full)
    if turn:
        out.append(turn)
    # : no count of powers or special moves (Apprentice.problems' twin): the tool limits only — one move of each
    # effect (the abilities slot's clashes, above) and a snack's make_item limits (its slot's `most` and clashes).
    return out


_SLOT_WORDS = {"from": "Starts from", "parts": "Added parts", "powers": "Powers", "temper": "Behaviour",
               "abilities": "Special moves", "size": "Size", "mobsize": "Size", "count": "How many", "scheme": "Colours",
               "shape": "What it is", "power": "What it does", "strength": "How strong", "look": "The snack it makes",
               "snack_powers": "Eating the snack gives", "ingredient": "What goes in", "fill": "Snacks per fill",
               "motion": "What happens", "what": "Made of", "when": "When", "who": "Which mob", "foe": "Fights", "does": "Then",
               "material": "Made of", "trigger": "Works", "outside": "Outside it",
               "roof": "Roof", "windows": "Windows", "floors": "Floors",
               "background": "Behind it", "frame": "How big", "amount": "How many",
               "turn_from": "Turns", "turn_to": "Into"}
_SIZES = {"1": "small (1 of 4)", "2": "normal (2 of 4)", "3": "big (3 of 4)", "4": "giant (4 of 4)"}
_STRENGTH = {"1": "weak (1 of 3)", "2": "medium (2 of 3)", "3": "strong (3 of 3)"}


def describe(tree, pick):
    """The pick as the lines a person reads: every choice the Builder would make, defaults included."""
    full = filled(tree, pick)
    kind = tree.kinds[pick["kind"]]
    made = {"made_up": " (made up from parts)", "composed": " (a snack machine he composes)"}.get(pick["form"], "")
    lines = [f"Kind: {kind['label']}{made}"]
    for s in tree.form(pick["kind"], pick["form"])["slots"]:
        chosen = full["picks"].get(s["id"], [])
        if s["id"] == "scheme":
            label = "as the ready-made is" if not chosen else tree.entry(pick["kind"], pick["form"], "scheme", chosen[0])["label"]
        elif s["id"] == "size":
            label = _SIZES.get(chosen[0], chosen[0]) if chosen else ""
        elif s["id"] == "mobsize":   # 2258: a named size (Teeny 0.25 … Colossal 8); unnamed is its own size
            e = tree.entry(pick["kind"], pick["form"], "mobsize", chosen[0]) if chosen else None
            label = f"{e['label']} (×{e['facts'].get('scale', '?')})" if e else "as it comes"
        elif s["id"] == "strength":
            label = _STRENGTH.get(chosen[0], chosen[0]) if chosen else ""
        elif s["id"] == "amount":   # 2182: unnamed, a supply's own amount (16 logs, one crafting table)
            label = chosen[0] if chosen else "its usual amount"
        elif s["steps"]:
            label = chosen[0] if chosen else ""
        else:
            label = ", ".join(tree.entry(pick["kind"], pick["form"], s["id"], c)["label"] for c in chosen)
        if s["id"] == "who" and not chosen:
            continue
        lines.append(f"{_SLOT_WORDS.get(s['id'], s['id'])}: {label or 'none'}")
        if s["id"] == "from" and chosen:
            already = body_does(tree, pick["kind"], pick["form"], chosen[0])
            if already:
                lines.append("It already: " + ", ".join(already))
    return "\n".join(lines)


_BODY_DOES = {"flies": "flies", "rideable": "can be ridden", "glowing": "glows", "fireproof": "is fireproof",
              "persistent": "stays forever", "leaps": "pounces", "hops": "hops", "naps": "naps"}


def body_does(tree, kind, form, from_id):
    """What a body or starter does before any pick is added (a rocket flies, a dragon flies and is fireproof): its tree
    fact `has`, written from wishbuilder/BuilderNatural for every creature body  (it was Builder bodies only)."""
    e = tree.entry(kind, form, "from", from_id)
    has = (e or {}).get("facts", {}).get("has", "").split(",")
    return [_BODY_DOES[h] for h in has if h in _BODY_DOES and not (kind == "ride" and h == "rideable")]


def body_powers(tree, kind, form, from_id):
    e = tree.entry(kind, form, "from", from_id)
    return set((e or {}).get("facts", {}).get("has", "").split(","))


def tile(tree, pick):
    """One line for a tile, as the in-game pick page would word it. The Java port owns the real wording
    (wishbuilder/ApprenticeWords); this is the back-test's readable twin."""
    full = filled(tree, pick)["picks"]
    k, f = pick["kind"], pick["form"]
    lab = lambda slot: [tree.entry(k, f, slot, c)["label"] for c in full.get(slot, [])]
    low = lambda s: s[0].lower() + s[1:] if s else s
    size = {"1": "small ", "3": "big ", "4": "giant "}.get((full.get("size") or ["2"])[0], "")
    if full.get("mobsize") and full["mobsize"][0] != "4" and f != "animal":   # 2258: a body's named size
        size = (tree.entry(k, f, "mobsize", full["mobsize"][0]) or {"label": ""})["label"].lower() + " "
    scheme = (lab("scheme")[0] + " ") if full.get("scheme") else ""
    n = (full.get("count") or ["1"])[0]
    many = "" if n == "1" else f"{n} × "
    if f == "animal":   # 2185: "2 real cows" (ApprenticeWords owns the real wording)
        e = tree.entry(k, f, "from", (full.get("from") or [""])[0]) or {}
        word = e.get("facts", {}).get("one" if n == "1" else "many", "animal")
        acts = (full.get("acts") or [""])[0]   # 2402: "5 real wolves (friendly)"
        acts = " (" + (tree.entry(k, f, "acts", acts) or {"label": acts})["label"].split(" (")[0].lower() + ")" if acts else ""
        return (f"a real {word}" if n == "1" else f"{n} real {word}") + acts
    if k in ("creature", "ride"):
        bits = [low(x) for x in lab("parts")] + [low(x) for x in lab("powers")] + [low(x) for x in lab("abilities")]
        temper = low(lab("temper")[0]) if lab("temper") else ""
        s = f"{many}{size}{scheme}{lab('from')[0]}"
        if k == "ride":
            s += " to ride"
        if bits:
            s += ": " + ", ".join(bits)
        return s + (f" ({temper})" if temper and temper != "friendly" else "")
    if k == "go_to":   # "Go to a jungle" (ApprenticeWords)
        return f"Go to {low(lab('from')[0])}"
    if k == "supplies":   # 2182: "16 oak logs" (ApprenticeWords/BuilderSupplies.words own the real wording)
        e = tree.entry(k, f, "from", (full.get("from") or [""])[0]) or {}
        facts = e.get("facts", {})
        most = int(facts.get("most", "1"))
        n = min(int((full.get("amount") or [facts.get("usual", "1")])[0]), most)
        return f"{n} × {e.get('label', '')}"
    if f == "ready":
        out = [o for o in (full.get("outside") or []) if o != "outside:nothing"]   # 1995: what goes outside, several
        said = [low(x) for x, o in zip(lab("outside"), full.get("outside") or []) if o != "outside:nothing"]
        extra = (" with " + (said[0] if len(said) == 1 else ", ".join(said[:-1]) + " and " + said[-1])) if out else ""
        bg = full.get("background") or []   # 1996: what is behind a picture
        extra += f" on {low(lab('background')[0])}" if bg and bg[0] != "background:drawn" else ""
        return f"{many}{size}{scheme}{lab('from')[0]}{extra}"
    if k == "item":
        # 2250: a LOOK is what the item is ("Crown: super speed"), never the stock item it goes on ("A helmet")
        what = lab("itemlook")[0] if full.get("itemlook") else lab("shape")[0]
        if full.get("itemlook"):   # 2404: and how it is used, as its own stock item says ("Crown (wear it)")
            le = tree.entry(k, f, "itemlook", full["itemlook"][0]) or {}
            sh = ((le.get("only") or {}).get("shape") or full.get("shape") or [""])[0]
            use = re.search(r"\(([^)]*)\)$", (tree.entry(k, f, "shape", sh) or {"label": ""})["label"])
            what += f" ({use.group(1)})" if use else ""
        return f"{many}{scheme}{what}: {low(lab('power')[0])}"
    if k == "building":   # 1995: built from parts
        fl = (full.get("floors") or ["1"])[0]
        return (f"{many}{scheme}{lab('from')[0]}: {low(lab('roof')[0])}, {low(lab('windows')[0])}"
                + ("" if fl == "1" else f", {fl} floors"))
    if k == "magic_block":
        return f"{many}{scheme}{lab('material')[0]} block: {low(lab('power')[0])}, {low(lab('trigger')[0])}"
    if k == "machine":
        return f"A machine that makes {lab('look')[0]}: " + " and ".join(low(x) for x in lab("snack_powers"))
    if k == "event":
        # A motion with one thing it is made of says only itself ("A meteor", not "A meteor a fiery rock").
        motion = (full.get("motion") or [""])[0]
        alone = sum(1 for e in (tree.slot("event", "made_up", "what") or {"entries": []})["entries"]
                    if motion in (e.get("only") or {}).get("motion", [])) == 1
        return f"{size}{lab('motion')[0]}{'' if alone else ' ' + low(lab('what')[0])}".strip()
    who = f" ({lab('who')[0]})" if full.get("who") else ""
    return f"{lab('when')[0]}{who}: {low(lab('does')[0])}"


# ---------------------------------------------------------------------------------------------- the offline model

_CWD = None


def _clean_cwd():
    """A directory OUTSIDE the repo to run the CLI from: started inside it, every call runs the session-start hook
    (which stops the Gradle daemon of any gate running beside it) and loads CLAUDE.md into the prompt."""
    global _CWD
    if _CWD is None:
        _CWD = tempfile.mkdtemp(prefix="apprentice-ask-")
    return _CWD


def ask(model, system, prompt, timeout=300, effort=None):
    """One offline model call. Returns (text, usd). Raises on a failed call: a judge that quietly returns nothing
    would be scored as 'no', which is the wrong answer in the reassuring direction."""
    argv = ["claude", "-p", "--model", model, "--system-prompt", system, "--tools", "", "--strict-mcp-config",
            "--output-format", "json"]
    if effort:
        argv += ["--effort", effort]
    proc = subprocess.run(argv, input=prompt, capture_output=True, text=True, timeout=timeout, cwd=_clean_cwd())
    if proc.returncode != 0:
        raise RuntimeError(f"claude -p failed ({proc.returncode}): {proc.stderr[-400:] or proc.stdout[-400:]}")
    j = json.loads(proc.stdout)
    if j.get("is_error"):
        raise RuntimeError(f"claude -p error: {str(j.get('result'))[:400]}")
    usd = float(j.get("total_cost_usd") or 0.0)
    if os.environ.get("MODDY_APPRENTICE_SPEND"):          # tools/apprentice-refresh.sh adds these up and says the total
        with open(os.environ["MODDY_APPRENTICE_SPEND"], "a") as f:
            f.write(f"{usd:.4f}\n")
    return j.get("result", ""), usd


def json_block(text):
    """The first JSON value in a model's answer (it may wrap it in a code fence or a sentence)."""
    m = re.search(r"```(?:json)?\s*(.*?)```", text, re.S)
    body = m.group(1) if m else text
    start = min([i for i in (body.find("["), body.find("{")) if i >= 0], default=-1)
    if start < 0:
        raise ValueError("no JSON in the answer: " + text[:200])
    return json.JSONDecoder().raw_decode(body[start:])[0]
