"""apprentice_match.py — the Apprentice matcher's reference implementation.

Typed words in, up to five ranked Builder picks out. Deterministic: no model, no clock, no randomness; the same
words give the same picks in the same order. The game runs the Java port (wishbuilder/Apprentice), and
the maintainers' back-test holds the two to the same answers on their whole wish bank, so this file is where the
algorithm is developed and the Java is what ships.

    match(tree, text) -> {"offers": [pick, ...], "reach": "in" | "part" | "out", "unmatched": [word, ...]}

How it reads a wish (all integer arithmetic, so both implementations agree to the last tile):
 1. WORDS. Lower-case, letters and digits only, "a/an/the" dropped. Each word is stemmed for plurals.
 2. SPELLING. A word the tree's vocabulary does not hold, and that is not a common filler word, is read as the
    vocabulary words within a small edit distance of it (same first letter), or with the same consonant sound.
 3. EVIDENCE. Every declared word of every entry is looked for as a whole phrase. A longer phrase beats a shorter
    one over the same words ("lion tail" is a tail, not a lion).
 4. FORMS. Each way of making each kind is filled from its own evidence. A form is offered only when the pick it
    starts from is named. Slots the words do not name take the Builder's defaults.
 5. CHOICES. Where the words are ambiguous (a family word such as "dino", a word two kinds share, a power the
    wish does not name), the alternatives become the other tiles.
 6. REACH. "in" when every meaningful word was used; "part" when the thing was found but some words were not
    (the tiles are the closest the Builder has); "out" when nothing the wish names is in the tree.
"""
import functools
import gzip
import json
import os
import re

import apprentice_lib as A
import english as inflect   # (tools/english.py; this module has its own english())

ARTICLES = {"a", "an", "the"}
# Words that carry no pick: they are never spell-corrected and never counted as unmatched.
STOP = set("""
i me my mine we us our you your u it its is are was be am im that this these those there here which who what
and or but so if then than as of to for in on at by with w from into onto up down out off over under
can could would will shall should may might must do does did done has have had having get gets got
make makes made making give gives gave want wants wanna need needs let lets please pls plz like likes
some any all every each one very really super so too just also only even more most much many lot lots
not no never ever always when while where why how am
thing things something anything stuff kind sort
cool awesome amazing epic best nice good great
now today new called named name his her him he she they them their
when whenever
t don doesn didn won wouldn couldn isn aren wasn weren shouldn haven hasn without nothing none
""".split())    # the last line: , a negation and the pieces of a "-n't" word

SLOT_WEIGHT = {"from": 30, "shape": 30, "look": 30, "motion": 30, "when": 24, "does": 24, "power": 24,
               "snack_powers": 24, "material": 30, "trigger": 24,
               "turn_to": 24}     # 2216: what things turn INTO is what the change is for     # a snack's power is what the machine is FOR: it outranks the stock machine
OTHER_WEIGHT = 12
KIND_WORD = 15
HEAD_BONUS = 12      # a make whose anchor is in the wish's opening phrase ("a guard dog at the front of my house")
CROWD_NOBODY = 15    # a crowd event that read nobody to crowd (it would be the default's chickens)
QUALITY = {3: 10, 2: 7, 1: 6}          # exact, edit distance, same sound
ANCHORS = {("item", "made_up"): ("shape", "power"), ("event", "made_up"): ("motion",), ("rule", "rule"): ("when", "does"),
           ("machine", "composed"): ("look",), ("magic_block", "made_up"): ("power", "trigger")}
# With no word naming the kind, some kinds are the likelier reading of a bare noun ("a castle" is a building).
KIND_PRIOR = {"creature": 0, "ride": -2, "building": 0, "item": 0, "machine": -3, "event": -4, "rule": -4,
              "magic_block": -6, "picture": -25, "supplies": 0, "go_to": -6}
KIND_ORDER = ["creature", "ride", "supplies", "item", "machine", "magic_block", "building", "picture", "event", "rule", "go_to"]


def stem(w):
    w = inflect.singular(w)   # : the irregular plurals ("geese", "potatoes", "cookies") first, then the endings
    if len(w) > 4 and w.endswith("ies"):
        return w[:-3] + "y"
    if len(w) > 4 and w.endswith(("sses", "xes", "zes")) or len(w) > 5 and w.endswith(("ches", "shes")):
        return w[:-2]
    if len(w) > 3 and w.endswith("s") and not w.endswith("ss"):
        return w[:-1]
    return w


def words_of(text, articles=False):
    """The words, "a/an/the" dropped; with `articles` kept, for the spelling to join ("brea the" is "breathe")."""
    return [w for w in re.sub(r"[^a-z0-9]+", " ", text.lower()).split() if articles or w not in ARTICLES]


def lead(w):
    """The first sound written one way (the typo suite, docs/APPRENTICE_REFRESH.md 'kastle', 'jiant', 'sircle', 'fone', 'rite'): a leading
    ph/wh/kn/wr/ps is its sound, a leading c is k or (before e, i, y) s, and q, z, j are k, s, g. 'ch' and 'sh' are
    left alone. Used to compare a typed word with the tree's words, never to rewrite what was typed."""
    for a, b in (("ph", "f"), ("wh", "w"), ("kn", "n"), ("wr", "r"), ("ps", "s")):
        if w.startswith(a):
            w = b + w[2:]
            break
    if not w or w.startswith(("ch", "sh")):
        return w
    c = w[0]
    if c == "c":
        c = "s" if len(w) > 1 and w[1] in "eiy" else "k"
    else:
        c = {"q": "k", "z": "s", "j": "g"}.get(c, c)
    return c + w[1:]


def skeleton(w):
    """A word's consonants in order, doubles written once: 'wniggs' and 'wings' are both 'wngs' once sorted."""
    out = ""
    for c in w:
        if c not in "aeiouy" and not out.endswith(c):
            out += c
    return "".join(sorted(out))


def _one_consonant_off(a, b):
    """The same consonants, or `a` missing one of `b`'s ('sotu' for 'snout', 'peunin' for 'penguin')."""
    sa, sb = skeleton(a), skeleton(b)
    return sa == sb or len(sa) + 1 == len(sb) and any(sb[:i] + sb[i + 1:] == sa for i in range(len(sb)))


def _small_slip(typed, word):
    """`typed` is `word` with one keyboard slip that keeps its first letter in place or swaps it with the second: a
    swapped pair ('taht', 'hte'), a doubled letter ('thatt') or a letter left out after the first ('wth'). Not a
    letter changed or added, which is how a real word's typo ('hon' for 'horn', 'ared') would become a filler word."""
    if typed == word:
        return False
    if len(typed) == len(word):
        d = [i for i in range(len(word)) if typed[i] != word[i]]
        return len(d) == 2 and d[1] == d[0] + 1 and typed[d[0]] == word[d[1]] and typed[d[1]] == word[d[0]]
    if len(typed) == len(word) + 1:
        return any(typed[:i] + typed[i + 1:] == word and typed[i] == typed[i - 1] for i in range(1, len(typed)))
    if len(typed) == len(word) - 1:
        return any(word[:i] + word[i + 1:] == typed for i in range(1, len(word)))
    return False


def _slip3(typed, v):
    """The slips a three-letter word really takes: two letters swapped ('cta'), one vowel for another ('cet'), or a
    letter of a four-letter word left out ('rde' for 'ride', which is why 'rde' is not 'red': two readings, none
    taken)."""
    if len(typed) != 3:
        return False
    if len(v) == 4:
        return any(v[:i] + v[i + 1:] == typed for i in range(1, 4))
    if sorted(typed) == sorted(v):
        return True
    diff = [i for i in range(3) if typed[i] != v[i]]
    return len(diff) == 1 and typed[diff[0]] in "aeiou" and v[diff[0]] in "aeiou"


def sound(w, first_sound=True):
    """The consonant skeleton a child spells by ear: 'dinasor' and 'dinosaur' are both 'dnsr'. With `first_sound`,
    the first letter is its sound (lead): 'kastle' and 'castle' are both 'kstl'."""
    if first_sound:
        w = lead(w)
    w = w.replace("ph", "f").replace("ck", "k").replace("qu", "kw").replace("x", "ks").replace("gh", "")
    if not w:
        return ""
    out = w[0]
    for c in w[1:]:
        c = {"c": "k", "z": "s", "q": "k", "j": "g", "v": "f"}.get(c, c)
        if c in "aeiouyhw":
            continue
        if out[-1] != c:
            out += c
    return out


def _subsequence(a, b):
    """Is `a` `b` with letters left out ('gren' in 'green')? Java: Apprentice.isSubsequence."""
    it = iter(b)
    return all(ch in it for ch in a)


def distance(a, b, limit):
    """Edit distance with swaps (Damerau), or limit+1 once it is past the limit."""
    if abs(len(a) - len(b)) > limit:
        return limit + 1
    prev2, prev = None, list(range(len(b) + 1))
    for i in range(1, len(a) + 1):
        cur = [i] + [0] * len(b)
        best = cur[0]
        for j in range(1, len(b) + 1):
            cost = 0 if a[i - 1] == b[j - 1] else 1
            cur[j] = min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            if prev2 is not None and i > 1 and j > 1 and a[i - 1] == b[j - 2] and a[i - 2] == b[j - 1]:
                cur[j] = min(cur[j], prev2[j - 2] + 1)
            best = min(best, cur[j])
        if best > limit:
            return limit + 1
        prev2, prev = prev, cur
    return prev[-1]


class Index:
    """Everything the tree's words say, laid out for matching. Built once per tree."""

    def __init__(self, tree):
        self.tree = tree
        self.terms = {}        # first stem -> [(stems, ref)]
        self.vocab = set()
        self._look_only, self._not_look = set(), set()
        self.kind_order = [k["id"] for k in tree.data["kinds"]]
        for k in tree.data["kinds"]:
            for w in k["words"]:
                self._add(w, ("kind", k["id"], None, None, None, 0, False, {}))
            for f in k["forms"]:
                for si, s in enumerate(f["slots"]):
                    for ei, e in enumerate(s["entries"]):
                        own = list(e["words"])
                        if not s["steps"] and s["id"] != "itemlook":   # : a look is said by its words only
                            own.append(re.sub(r"[^a-z0-9]+", " ", e["label"].lower()).strip())
                        seen = set()
                        for w in own:
                            phrase, family, also = parse_word(w)
                            if phrase in seen or not phrase:
                                continue
                            seen.add(phrase)
                            self._add(phrase, ("slot", k["id"], f["id"], s["id"], e["id"], si * 1000 + ei, family, also))
        # : what a misspelling may be put right INTO: not the words only an item's look says ("heli", "toy",
        # "game", "pan", "mic", "icon" took "hel", "tiy"... from heal and tiny). Java: Apprentice.targets.
        self.targets = self.vocab - (self._look_only - self._not_look)
        self.leads = {v: lead(v) for v in self.vocab}
        self.slips = sorted(f for f in CONNECT | ARTICLES | (STOP - self.vocab) if len(f) >= 3)
        self.fillers = CONNECT | ARTICLES | STOP
        self.sounds = {}
        for v in sorted(self.targets):
            if len(v) >= 5:
                for key in dict.fromkeys((sound(v, False), sound(v))):
                    self.sounds.setdefault(key, []).append(v)
        # Per word, pure, asked again for every wish a word is in: cached for the life of the index.
        self.readings = functools.lru_cache(maxsize=None)(self._readings)
        for name in ("_lost", "_unstretch", "_unmerge", "_joins", "_unslip"):
            setattr(self, name, functools.lru_cache(maxsize=None)(getattr(self, name)))

    def _add(self, phrase, ref):
        phrase = parse_word(phrase)[0]
        toks = tuple(stem(t) for t in phrase.split() if t not in ARTICLES)
        if not toks:
            return
        self.vocab.update(toks)
        (self._look_only if ref[3] == "itemlook" else self._not_look).update(toks)
        self.terms.setdefault(toks[0], []).append((toks, ref))

    def _readings(self, word):
        """What a typed word may be: (stem, quality). Exact first; a misspelling only when it is not a real filler."""
        s = stem(word)
        if s in self.vocab:
            return ((s, 3),)
        if word in self.vocab:
            return ((word, 3),)
        if word in STOP or len(word) < 3 or word.isdigit() or word in english() or s in english():
            return ()
        # Compared by first SOUND, so 'kastle' and 'castle' start alike. A three-letter word ('cta') is respelt only
        # into a word of three or four letters, by a slip it really takes (_slip3), and only when exactly one fits.
        ls = lead(s)
        limit = 1 if len(word) < 8 else 2
        best, found = limit + 1, []
        for v in self.targets:
            if len(v) < 3 or len(v) == 3 and not (len(s) == 3 or len(s) == 4 and any(
                    s[:i] + s[i + 1:] == v and s[i] == s[i - 1] for i in range(1, 4))) or (len(s) == 3 and len(v) > 4):
                continue
            d = self._near(s, ls, v, limit)
            if d < best:
                best, found = d, [v]
            elif d == best and d <= limit:
                found.append(v)
        if len(s) == 3:
            found = [v for v in found if _slip3(s, v) or _slip3(ls, self.leads[v])]
        if len(found) > 1 and len(s) > 3:
            # : two words equally near, and the typo is one of them with a letter left out ('gren' is green, not
            # grey; 'goey' gooey): that one. Java: Apprentice.readings, the same rule.
            dropped = [v for v in found if _subsequence(s, v)]
            if dropped and len(dropped) < len(found):
                found = dropped
        if found and best <= limit and (len(s) > 3 or len(found) == 1):
            return tuple((v, 2) for v in sorted(found))
        if len(word) >= 5:
            same = sorted(set(self.sounds.get(sound(s, False), []) if len(sound(s, False)) >= 3 else [])
                          | set(self.sounds.get(sound(s), []) if len(sound(s)) >= 3 else []))
            if same:
                return tuple((v, 1) for v in same)
        if 6 <= len(word) < 8:
            # Two slips in a word of six or seven letters ('wniggs', 'peunin'; at five, 'latte' became 'little'): only
            # into a word of five letters or more with the
            # same consonants or one left out (a swap, a doubled or dropped letter, a vowel: never a different
            # consonant, which is how 'piglin' became 'piglet' and 'swimmy' 'slimy'), and only when exactly one fits.
            found = sorted(v for v in self.targets if len(v) >= 5 and self._near(s, ls, v, 2, _one_consonant_off) <= 2)
            if len(found) == 1:
                return ((found[0], 1),)
        return ()

    def _near(self, s, ls, v, limit, same=None):
        """Edit distance from a typed stem to a tree word, starting alike either as written ('cihcken', 'chicken')
        or by first sound ('kastle', 'castle'); limit+1 when they start apart. `same`, when given, must also agree
        on both sides of the pairing used (the consonant skeleton, for two slips)."""
        lv, best = self.leads[v], limit + 1
        pairs = [(s, v), (ls, lv)]
        if s[:2] in ("sh", "ch") and v[:2] in ("sh", "ch") and s[:2] != v[:2]:
            pairs.append((v[:2] + s[2:], v))                      # 'shicken', 'chell': ch and sh by ear
        for a, b in pairs:
            if a[:1] == b[:1] and (same is None or same(a, b)):
                best = min(best, distance(a, b, limit))
        return best

    # ── typed words, put back together (the typo suite, §4⅞) ────────────────────────────────────────────────────
    # Before any word is looked up, the slips that change WHERE the words are, not how one is spelt, are undone:
    # letters held down ('caaat'), two words run together ('soupgiant'), one word broken in two ('crys tals'), and
    # a joining word mistyped ('taht'), which would otherwise read as an unknown word and hide a clause boundary.

    def known(self, w):
        """A word that is something as typed: the tree's, a filler word, a real English word or a number."""
        return (w in self.vocab or stem(w) in self.vocab or w in STOP or w in CONNECT or w in ARTICLES
                or w in english() or stem(w) in english() or w.isdigit())

    def _ours(self, w):
        return w in self.vocab or stem(w) in self.vocab

    def _meant(self, w):
        """The tree's word, and not a filler word some phrase happens to hold ("all" of "all blocks"): "snowb all" is
        a snowball."""
        return self._ours(w) and not self._filler(w)

    def _filler(self, w):
        return w in STOP or w in CONNECT or w in ARTICLES

    def _lost(self, w):
        return not self.known(w) and not self.readings(w)

    def _unstretch(self, w):
        """'caaat' -> 'cat', 'greeeen' -> 'green', 'sooo' -> 'so': a run of three or more of a letter is two of it or
        one, whichever is a word (two first), else whichever the spelling can read."""
        if not re.search(r"(.)\1\1", w):
            return w
        two, one = re.sub(r"(.)\1{2,}", r"\1\1", w), re.sub(r"(.)\1{2,}", r"\1", w)
        for c in (two, one):
            if self.known(c):
                return c
        for c in (two, one):
            if self.readings(c):
                return c
        return one

    def _unmerge(self, w):
        """'soupgiant' -> 'soup giant', 'dragonthat' -> 'dragon that': a word nothing reads, cut where each half is the
        tree's word or a filler word (never merely English: 'cathes' is not 'cat hes'; a two-letter filler only in
        front, 'itexplodes', since at the back it is a word ending as often: 'swimmy' is not 'swim my'), not both
        filler. The cut with more of the tree's words wins, then the longer of them, then the earlier cut."""
        if len(w) < 5 or not self._lost(w):
            return [w]
        best = None
        for i in range(2, len(w) - 1):
            a, b = w[:i], w[i:]
            if not (self.known(a) and self.known(b)):
                continue
            fa, fb = self._filler(a), self._filler(b) and len(b) >= 3
            oa, ob = self._ours(a) and not self._filler(a), self._ours(b) and not self._filler(b)
            if not ((oa or fa) and (ob or fb)) or fa and fb:
                continue
            key = (-(oa + ob), -max(len(a) if oa else 0, len(b) if ob else 0), i)
            if best is None or key < best[0]:
                best = (key, [a, b])
        return best[1] if best else [w]

    def _joins(self, a, b):
        """'crys tals' -> 'crystals', 'lemon ade' -> 'lemonade', 'drag on' -> 'dragon': two words that are one of the
        tree's words together, when one half is nothing as typed or neither half is the tree's; or two that nothing
        reads and that the spelling reads together."""
        j = a + b
        if a in ARTICLES or b in ARTICLES:
            # "brea the" -> "breathe": an article ends a word he split only after a half that is no word as typed.
            return b in ARTICLES and a not in ARTICLES and self._ours(j) and not self.known(a)
        if self._ours(j) and (self._lost(a) or self._lost(b) or not self._meant(a) and not self._meant(b)
                              and not (self._filler(a) and self._filler(b))):
            return True
        return self._lost(a) and self._lost(b) and bool(self.readings(j))

    def _unslip(self, w):
        """'taht' -> 'that', 'adn' -> 'and', 'hte' -> 'the': a word nothing reads (or reads only as filler words), one
        slip from a joining or filler
        word, is that word (a joining word first, so the clause boundary it marks is not lost)."""
        if len(w) < 3 or self.known(w) or any(r not in self.fillers for r, _ in self.readings(w)):
            return w
        near = sorted(f for f in self.slips if _small_slip(w, f))
        joining = [f for f in near if f in CONNECT]
        return (joining or near or [w])[0]

    def normalize(self, toks):
        out = [self._unstretch(t) for t in toks]
        out = [p for t in out for p in _unnumber(t)]          # "fortyeight" is forty eight, never "fourteen"
        out = [p for t in out for p in self._unmerge(t)]
        joined, i = [], 0
        while i < len(out):
            if i + 1 < len(out) and self._joins(out[i], out[i + 1]):
                joined.append(out[i] + out[i + 1])
                i += 2
            else:
                joined.append(out[i])
                i += 1
        return [t for t in (self._unslip(t) for t in joined) if t not in ARTICLES]


def parse_word(w):
    parts = w.split(">")
    phrase = parts[0].strip()
    family = phrase.endswith("~")
    if family:
        phrase = phrase[:-1].strip()
    also = {}
    for p in parts[1:]:
        slot, entry = p.split("=", 1)
        also.setdefault(slot.strip(), []).append(entry.strip())
    return phrase, family, also


_ENGLISH = None


def english():
    """Real English words (src/main/resources/apprentice/english-words.txt). A typed word that is one is never
    respelt: 'front' is not a misspelt 'frost', and 'pond' is not a 'pony'."""
    global _ENGLISH
    if _ENGLISH is None:
        import os
        path = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "src", "main", "resources",
                            "apprentice", "english-words.txt")
        with open(path) as f:
            _ENGLISH = frozenset(line.strip() for line in f if line.strip())
    return _ENGLISH


_INDEX = {}


def add_words(tree, extra):
    """Add draft words ({entry id: [phrase]}) to a tree in memory, for trying them on the tune half. A phrase that
    another entry of the same slot has (declared or drafted) is dropped from both drafts: no silent tie-breaks."""
    added = 0
    for k in tree.data["kinds"]:
        for w in extra.get("kind:" + k["id"], []):
            if w not in k["words"] and not all(t in STOP for t in w.split()):
                k["words"].append(w)
        norm = lambda w: " ".join(stem(t) for t in words_of(parse_word(w)[0]))
        for f in k["forms"]:
            # Every phrase this form already gives a meaning to, in ANY slot, and the kind's own words: a draft word
            # must not quietly take one over ("fly" is the Flies power, not a pair of wings).
            spoken = {norm(w) for w in k["words"]}
            for s in f["slots"]:
                for e in s["entries"]:
                    spoken.update(norm(w) for w in e["words"])
            for s in f["slots"]:
                if s["steps"]:
                    continue
                owner = {key: {"*"} for key in spoken}
                draft = {}
                for e in s["entries"]:
                    for w in extra.get(e["id"], []):
                        draft.setdefault(" ".join(stem(t) for t in words_of(w)), []).append((e, w))
                for key, rows in draft.items():
                    if key in owner or len({e["id"] for e, _ in rows}) > 1 or all(t in STOP for t in key.split()) or not key:
                        continue
                    e, w = rows[0]
                    if w not in e["words"]:
                        e["words"].append(w)
                        added += 1
    return added


def index_for(tree):
    key = id(tree)
    if key not in _INDEX:
        import os, json
        if os.environ.get("APPRENTICE_WORDS"):
            with open(os.environ["APPRENTICE_WORDS"]) as f:
                add_words(tree, json.load(f))
        _INDEX[key] = Index(tree)
    return _INDEX[key]


def find(ix, toks):
    """Every declared phrase found in the words: (start, end, quality, ref)."""
    reads = [ix.readings(t) for t in toks]
    out = []
    for i in range(len(toks)):
        for s0, q0 in reads[i]:
            for stems, ref in ix.terms.get(s0, ()):
                if i + len(stems) > len(toks):
                    continue
                q = q0
                for j in range(1, len(stems)):
                    qj = max((qq for ss, qq in reads[i + j] if ss == stems[j]), default=0)
                    if not qj:
                        q = 0
                        break
                    q = min(q, qj)
                if q:
                    out.append((i, i + len(stems), q, ref))
    return _one_word_one_pick(out, reads, ix)


def _pick_of(ref):
    """What a hit names, whichever kind it was found under: a kind, or a slot's entry (kit:tail is one pick)."""
    return ("kind", ref[1]) if ref[0] == "kind" else (ref[3], ref[4])


def _torn(reads, ix):
    """step 6: the positions of misspelt words that could be TWO DIFFERENT WORDS of one kind, in two different
    slots ('taol': a creature's tail part and its size 'tall'). Such a word is read as neither, anywhere."""
    torn = set()
    for i, rs in enumerate(reads):
        words = [w for w, q in rs if q == 2]
        if len(words) < 2:
            continue
        # Per KIND of thing: 'beek' may be a creature's beak or a machine's beef, but a creature wish has only the
        # beak, and the rest of the wish says which kind. Torn only when two readings are two different slots of ONE
        # kind ('taol': a creature's tail part, and its size), where nothing else in the wish can choose.
        by_kind = {}
        for w in words:
            for stems, ref in ix.terms.get(w, ()):
                if len(stems) == 1 and ref[0] == "slot":
                    by_kind.setdefault(ref[1], {}).setdefault(w, set()).add(ref[3])
        for per_word in by_kind.values():
            slot_sets = list(per_word.values())
            if len(slot_sets) > 1 and not set.intersection(*slot_sets):
                torn.add(i)
                break
    return torn


def _one_word_one_pick(hits, reads, ix):
    """step 6: a misspelt word that could be two different words takes neither (`_torn`). 'taol' read as both
    'tail' and 'tall' gave the tail AND a size he never asked for, offered as sure; now the word stays unread and the
    page is a 'close' one with his choices. Across slots of one kind only: inside one slot (two bodies, two colours)
    the rest of the wish already chooses, and taking neither lost more right answers than it saved (measured). An
    exact word, a word that is itself two picks ('wings'), and a phrase of several words are untouched."""
    torn = _torn(reads, ix)
    if not torn:
        return hits
    return [h for h in hits if not (h[0] in torn and h[2] == 2 and h[1] == h[0] + 1)]


FIXTURE = os.path.join(A.DATA, "layer", "fixture.json.gz")   # $APPRENTICE_DATA's, when a private bank is plugged in


def fixture_reader(path=FIXTURE):
    """(reader, threshold): the trained layer's recorded answers. What lets a gate run the hybrid with no model."""
    data = json.load(gzip.open(path, "rt"))
    table = data["answers"]

    def read(clause):
        if clause not in table:
            raise KeyError(f"the layer fixture has no answer for {clause!r}: python3 tools/apprentice-layer.py fixture")
        return [(k, p) for k, p in table[clause]]

    sims = data.get("sims")
    if sims is not None:
        def similar(text, tiles):
            row = sims.get(text, {})
            missing = [t for t in tiles if t not in row]
            if missing:
                raise KeyError(f"the layer fixture has no likeness of {text!r} to {missing[0]!r}: "
                               "python3 tools/apprentice-layer.py fixture")
            return [row[t] for t in tiles]
        read.similar = similar
    return read, data["threshold"]


def match(tree, text, reader=None, threshold=None):
    """The keyword answer; with a `reader` (the trained layer, see `hybrid`), the answer the layer has added to."""
    got = _keywords(tree, text)
    if reader is not None:
        page = hybrid(tree, got, reader, threshold)
    else:
        page = {"offers": [o["pick"] for o in got["offers"]], "reach": got["reach"], "unmatched": got["unmatched"]}
    page = with_found(tree, text, got, page)          # : any installed creature or item his words name
    page = with_number(tree, text, got, page)         # : "7 bees", "20 torches", "ten torches"
    first = page.pop("found_first", None)
    if reader is not None and not first:
        page = reranked(tree, text, page, reader)      # #275: an unsure page, reordered by the whole wish
    return page


# ── THE WHOLE WISH REORDERS AN UNSURE PAGE (#275) ──────────────────────────────────────────────────────────────
# When the keywords left words unread, the page's order is the matcher's best guess from the words it did read. The
# sentence model then compares the WHOLE wish with each of the first RERANK_TILES tiles, as a person reads them (the
# kind and the labels of its picks), and the page is reordered by that likeness less RERANK_PULL per place down, so a
# tile moves up only when the wish is clearly more like it. A page whose every word was read, or that opens with one
# of his own things named, is never moved, and neither is a sure page (sure needs every word read). The game hands
# the reader every wish with a word left unread (Apprentice.wantsReader), so it reranks exactly what this does.
# Measured on the test bank's makeable wishes: a first tile that does everything 232 -> 237 of 309 as typed, 221 -> 223
# misspelt; on the sensitivity tiers no tier fell and the own words never moved. A pull of 0.1 gained more on the bank
# but cost the paraphrase tiers. The Java twin is Apprentice.reranked.
RERANK_TILES = 5
RERANK_PULL = 0.2


def tile_text(tree, pick):
    """A tile as the sentence model reads it: the kind's label, then each pick's label in the form's slot order."""
    parts = [tree.kinds[pick["kind"]]["label"]]
    form = tree.form(pick["kind"], pick["form"])
    for s in (form["slots"] if form else []):
        for v in pick["picks"].get(s["id"], []):
            e = tree.entry(pick["kind"], pick["form"], s["id"], v)
            parts.append(e["label"] if e else str(v))
    return ", ".join(parts)


def reranked(tree, text, page, reader):
    similar = getattr(reader, "similar", None)
    if similar is None or len(page["offers"]) < 2 or not page.get("unmatched"):
        return page
    n = min(RERANK_TILES, len(page["offers"]))
    sims = similar(text, [tile_text(tree, p) for p in page["offers"][:n]])
    order = sorted(range(n), key=lambda i: -(sims[i] - RERANK_PULL * i))
    if order == list(range(n)):
        return page
    out = dict(page)
    out["offers"] = [page["offers"][i] for i in order] + page["offers"][n:]
    if len(page.get("layer", [])) == len(page["offers"]):   # : what the layer added goes with its tile
        out["layer"] = [page["layer"][i] for i in order] + page["layer"][n:]
    return out


NEGATIONS = {"never", "not", "no", "without", "nothing", "none"}
NT_STEMS = {"don", "doesn", "didn", "won", "wouldn", "can", "couldn", "isn", "aren", "wasn", "weren", "shouldn", "haven", "hasn"}
# : the bodies made to be ridden whose creature twin is never a tile. The griffin is left out on purpose: a child
# may want one as a pet (it is ridden, and a creature, in the corpus).
RIDDEN_ONLY = {"bodies/boat", "bodies/car", "bodies/flying_saucer", "bodies/helicopter", "bodies/hot_air_balloon",
               "bodies/motorbike", "bodies/plane", "bodies/rocket", "bodies/submarine", "bodies/tank", "bodies/truck"}


def negated(toks, spoken=None):
    """: the token positions a negation covers: after "never/not/no/without" or a "-n't" word ("doesn t"), up to the
    next joining word or the end. Their words are not read: they become what a tile "can't do".
    `spoken` {negation position: end}: a negation the Builder's own phrase SAYS ("not too strong") ends with that phrase,
    so "not too strong five at a time" still reads the five."""
    spoken = spoken or {}
    out, on, stop = set(), False, None
    for i, t in enumerate(toks):
        if stop is not None and i >= stop:
            on, stop = False, None
        if t in CONNECT:
            on, stop = False, None
            continue
        if on:
            out.add(i)
        if t in NEGATIONS or (t == "t" and i > 0 and toks[i - 1] in NT_STEMS):
            on, stop = True, spoken.get(i)
    return out


def triggers(toks):
    """The positions of the negation words themselves ("never", "not", and both pieces of "doesn t")."""
    out = set()
    for i, t in enumerate(toks):
        if t in NEGATIONS:
            out.add(i)
        elif t == "t" and i > 0 and toks[i - 1] in NT_STEMS:
            out |= {i - 1, i}
    return out


# Per-wish caches: a wish's keyword answer, its phrases and its found thing are each asked for many times
# by one match/confidence/notes (every tile's notes, the number check, the found search), and the gates ask ~40,000
# wishes. Pure functions of (tree, words), never mutated by a caller, so a bounded cache changes no answer; the
# Java/Python sync would say so if it did.
_CACHE_MAX = 20000
_KW_CACHE, _PHRASE_CACHE, _FOUND_CACHE = {}, {}, {}


def _cached(cache, key, make):
    v = cache.get(key)
    if v is None and key not in cache:
        if len(cache) >= _CACHE_MAX:
            cache.clear()
        v = cache[key] = make()
    return v


def _keywords(tree, text):
    return _cached(_KW_CACHE, (id(tree), text), lambda: _keywords_uncached(tree, text))


def _keywords_uncached(tree, text):
    ix = index_for(tree)
    toks = ix.normalize(words_of(text, True))
    found = find(ix, toks)
    # : nothing is read from a negated stretch ("a horse that NEVER runs away" is not a shy horse that runs away).
    # A phrase that SAYS the negation is read as written: "never leaves" and "not too strong" are the Builder's own words.
    trig = triggers(toks)
    spoken = {}
    for t in trig:
        ends = [m[1] for m in found if m[0] <= t < m[1]]
        if ends:
            spoken[t] = max(ends)
    neg = negated(toks, spoken)
    if neg:
        found = [m for m in found if not (set(range(m[0], m[1])) & neg) or set(range(m[0], m[1])) & trig]
    kind_hits = {}
    for a, b, q, ref in found:
        if ref[0] == "kind":
            kind_hits.setdefault(ref[1], set()).update(range(a, b))
    cands = []
    for k in tree.data["kinds"]:
        for f in k["forms"]:
            cands.extend(_fill(tree, k, f, [m for m in found if m[3][0] == "slot" and m[3][1] == k["id"] and m[3][2] == f["id"]],
                               kind_hits, toks))
    # A creature he can ride IS the ride form: keep the one tile.
    rides = {c["pick"]["picks"].get("from", [""])[0] for c in cands if c["pick"]["kind"] == "ride"}
    cands = [c for c in cands if not (c["pick"]["kind"] == "creature" and "power:rideable" in c["pick"]["picks"].get("powers", [])
                                      and c["pick"]["picks"]["from"][0] in rides)]
    # : a body made to be ridden (a car, a boat, a motorbike) is never offered as a creature he cannot ride.
    cands = [c for c in cands if not (c["pick"]["kind"] == "creature" and c["pick"]["picks"].get("from")
                                      and c["pick"]["picks"]["from"][0] in RIDDEN_ONLY
                                      and (tree.entry("creature", c["pick"]["form"], "from", c["pick"]["picks"]["from"][0]) or {})
                                      .get("facts", {}).get("ridden") == "1")]
    # What he names first is what he wants; a later clause or a place ("at the front of my house") adds to it. Only
    # when some reading anchors there and some does not (Java twin: Apprentice.HEAD_BONUS).
    opening_end = next((i for i, t in enumerate(toks) if t in OPENING_ENDS and i > 0), len(toks))
    heads = [c for c in cands if any(a < opening_end for a, b in c["anchors"])]
    if heads and len(heads) < len(cands):
        for c in heads:
            c["score"] += HEAD_BONUS
    cands.sort(key=lambda c: (-c["score"], KIND_ORDER.index(c["pick"]["kind"]), c["order"]))
    offers, seen = [], set()
    for c in cands:
        key = A.pick_key(A.filled(tree, c["pick"]))      # two picks that differ only by a default are one make
        if key in seen or c["score"] * 2 < cands[0]["score"]:
            continue                             # far behind the best reading: not a choice worth a tile
        # (A pick the form supplied for a word, a == b, reads no word, so it is nobody's fragment: 's trigger.)
        if (any(b > a and a >= ta and b <= tb and (b - a) < (tb - ta) for a, b in c["anchors"] for ta, tb in cands[0]["spans"])
                and set(c["used"]) <= set(cands[0]["used"])):
            continue                             # it reads one word of a phrase the best reading read whole, and no more
        seen.add(key)
        offers.append(c)
        if len(offers) == 5:
            break
    # : the colour rule on the keyword answer, so the trained layer compares the colours the page will show.
    for i, c in enumerate(offers):
        sc = c["pick"]["picks"].get("scheme")
        now = colour_scheme(tree, toks, c["pick"]["kind"], sc[0]) if sc else None
        if sc and now != sc[0]:
            offers[i] = dict(c, pick={"kind": c["pick"]["kind"], "form": c["pick"]["form"],
                                      "picks": dict(c["pick"]["picks"], scheme=[now])})
    # A colour he named is on the top tile, and the same make as it comes is always among the tiles after it: a colour word is only ever the nearest scheme, so the plain one stays one press away.
    if offers and offers[0]["pick"]["picks"].get("scheme"):
        top = offers[0]["pick"]
        plain_key = A.pick_key(A.filled(tree, {"kind": top["kind"], "form": top["form"],
                                               "picks": {s: v for s, v in top["picks"].items() if s != "scheme"}}))
        if not any(A.pick_key(A.filled(tree, o["pick"])) == plain_key for o in offers):
            twin = next((c for c in cands if A.pick_key(A.filled(tree, c["pick"])) == plain_key), None)
            if twin is not None:
                offers = (offers[:4] if len(offers) == 5 else offers) + [twin]
    content = [i for i, t in enumerate(toks) if t not in STOP and not isnum(t)]
    if not offers:
        return {"offers": [], "reach": "out", "unmatched": [toks[i] for i in content], "toks": toks, "unread": []}
    used = set(offers[0]["used"]) | set().union(*kind_hits.values()) if kind_hits else set(offers[0]["used"])
    used -= set(offers[0].get("lost", ()))
    unread = [i for i in content if i not in used]
    return {"offers": offers, "reach": "part" if unread else "in", "unmatched": [toks[i] for i in unread],
            "toks": toks, "unread": unread}


# ── THE TRAINED LAYER ──────────────────────────────────────────────────────────────────────────────────
# The keywords above only know the words somebody listed. A clause they leave partly unread ("that spits flames")
# is handed to a READER: a small trained layer over a frozen sentence model, which answers with the Builder picks
# the clause most likely means, or "none" (docs/APPRENTICE_REFRESH.md, "The trained layer"). The reader is the only part
# that is not deterministic arithmetic here; everything around it is, and the Java port is held equal to this on a
# committed fixture of reader answers.
#
#   reader(clause) -> [(key, prob), ...] best first, where key is "<slot>=<entry id>" or NONE
#
# The rule, exactly as measured :
#   * start from the keyword answer; the BASE is everything up to the end of what the wish starts from;
#   * split the rest into clauses at a connecting word;
#   * a clause the keywords read whole is left alone;
#   * for a clause with an unread word, the layer's best pick the make can still take is ADDED. Where the keywords
#     had taken a different pick from that clause, the layer's pick replaces it and the keyword make is the next
#     tile; where they agree, nothing changes;
#   * the layer's second and third choices are further tiles; "none", or nothing over the threshold, adds nothing.
NONE = "none"
CONNECT = {"with", "that", "and", "but", "which", "so", "plus", "also", "in", "make", "made", "from"}
LAYER_THRESHOLD = 0.5                    # overwritten from layer.json by whoever builds the reader
LAYER_READS = 6                          # how many of a reader's answers are looked at


def can_add(tree, pick, slot_id, entry_id):
    """The make with one more pick, or None when the Builder would not allow it (no room, a clash, the body does it)."""
    slot = tree.slot(pick["kind"], pick["form"], slot_id)
    if slot is None or not any(e["id"] == entry_id for e in slot["entries"]):
        return None
    have = pick["picks"].get(slot_id, [])
    if entry_id in have or (have and slot["most"] == 1) or len(have) >= slot["most"]:
        return None
    new = {"kind": pick["kind"], "form": pick["form"], "picks": {**pick["picks"], slot_id: have + [entry_id]}}
    if A.problems(tree, new):
        return None
    if slot_id == "powers" and "from" in pick["picks"]:
        if entry_id.split(":", 1)[1] in A.body_powers(tree, pick["kind"], pick["form"], pick["picks"]["from"][0]):
            return None                          # the body already does it: the Builder asks for no pick
    if A.pick_key(A.filled(tree, new)) == A.pick_key(A.filled(tree, pick)):
        return None
    return new


def _guesses(tree, make, clause, reader, threshold):
    """Up to three (slot, entry, make) the reader's answer gives for this make, best first; [] for "none"."""
    read = list(reader(clause))[:LAYER_READS]
    if not read or read[0][0] == NONE:
        return []
    out = []
    for key, prob in read:
        if key == NONE:
            continue
        if prob < (threshold if not out else threshold / 3):
            break
        slot_id, entry_id = key.split("=", 1)
        new = can_add(tree, make, slot_id, entry_id)
        if new is not None:
            out.append((slot_id, entry_id, new))
        if len(out) == 3:
            break
    return out


def _added(tree, a, b):
    fa, fb = A.filled(tree, a)["picks"], A.filled(tree, b)["picks"]
    return {(s, x) for s, v in fb.items() for x in v if x not in fa.get(s, [])}


def hybrid(tree, got, reader, threshold=None):
    """`got` (a `_keywords` answer) with the layer's picks added. Each offer says which picks the layer supplied."""
    threshold = LAYER_THRESHOLD if threshold is None else threshold
    plain = {"offers": [o["pick"] for o in got["offers"]], "reach": got["reach"], "unmatched": got["unmatched"],
             "layer": [[] for _ in got["offers"]]}
    if not got["offers"] or not got["unread"]:
        return plain
    toks, unread = got["toks"], set(got["unread"])
    end = max((b for a, b in got["offers"][0]["anchors"]), default=0)
    if end >= len(toks):
        return plain
    clauses = [[]]                               # token INDEXES, so "unread" is a position and not a spelling
    for i in range(end, len(toks)):
        if toks[i] in CONNECT and clauses[-1]:
            clauses.append([])
        clauses[-1].append(i)
    make, mine, alts, still = got["offers"][0]["pick"], [], [], False
    for n, cl in enumerate(clauses):
        content = [i for i in cl if toks[i] not in STOP and toks[i] not in CONNECT]
        if not content:
            continue
        if not set(content) & unread:
            continue                             # the keywords read this clause whole
        ctext = " ".join(toks[i] for i in cl)
        rest = " ".join(toks[i] for i in range(len(toks)) if i < end or i not in cl)
        without = _keywords(tree, rest)
        basis, kept = make, set()
        if without["offers"] and (without["offers"][0]["pick"]["kind"], without["offers"][0]["pick"]["form"]) == (make["kind"], make["form"]):
            kept = _added(tree, without["offers"][0]["pick"], got["offers"][0]["pick"])
        if kept:
            first = _guesses(tree, without["offers"][0]["pick"], ctext, reader, threshold)
            if first and (first[0][0], first[0][1]) not in kept:
                basis = without["offers"][0]["pick"]         # the layer hears something else in this clause
                alts.append((make, list(mine)))
                mine = []
            elif first:
                continue                         # they agree: the keyword answer stands
        guesses = _guesses(tree, basis, ctext, reader, threshold)
        if not guesses:
            still = True
            continue
        for slot_id, entry_id, new in guesses[1:3]:
            alts.append((new, mine + [(slot_id, entry_id)]))
        make, mine = guesses[0][2], mine + [(guesses[0][0], guesses[0][1])]
    if not mine and not alts:
        return plain
    offers, layer, seen = [make], [mine], {A.pick_key(A.filled(tree, make))}
    for pick, by in alts + [(o["pick"], []) for o in got["offers"]]:
        key = A.pick_key(A.filled(tree, pick))
        if len(offers) < 5 and key not in seen:
            seen.add(key)
            offers.append(pick)
            layer.append(by)
    # The page stays flagged whenever the layer supplied a pick or a clause stayed unread: a guess is said to be one.
    left = [toks[i] for i in sorted(unread) if i < end] if not still else got["unmatched"]
    return {"offers": offers, "reach": "part" if (mine or still or left) else "in", "unmatched": left,
            "layer": [[list(x) for x in by] for by in layer]}


def _key(pick):
    return pick["kind"] + "/" + pick["form"] + ":" + ";".join(f"{s}={','.join(sorted(v))}" for s, v in sorted(pick["picks"].items()) if v)


# The word before a pick that says which slot it is for, when two slots list the same word.
CUES = {"ingredient": ("from", "with", "needs", "need", "using", "of", "takes", "on", "uses", "use")}


# The words that end a wish's opening phrase, and those that start what he says next about its head (Java twin:
# Apprentice.OPENING_ENDS / AFTER_HEAD).
OPENING_ENDS = {"that", "which", "who", "with", "and", "but", "so", "plus", "also", "in", "made", "from", "of", "into",
                "to", "for", "where", "when", "on", "at", "like", "inside", "than", "while", "if", "because"}
AFTER_HEAD = {"i", "you", "we", "they", "it", "he", "she", "me", "my"}


def derived_item(entry):
    """A tile id of a Minecraft item beyond the stock ones (stock:minecraft:goat_horn, not stock:wand)."""
    return entry.startswith("stock:") and ":" in entry[len("stock:"):]


def opening_head(toks, a, b):
    """Are words [a, b) the head of the wish's opening phrase? (Java twin: Apprentice.openingHead.)"""
    if any(t in OPENING_ENDS for t in toks[:a]):
        return False
    return b >= len(toks) or toks[b] in OPENING_ENDS or toks[b] in AFTER_HEAD


def _fill(tree, kind, form, found, kind_hits, toks=()):
    """The candidates one form gives: its best pick, then one per alternative of each ambiguous slot."""
    slots = {s["id"]: s for s in form["slots"]}
    order = {s["id"]: i for i, s in enumerate(form["slots"])}
    # Group the matches over the same words for the same slot: a family word names several entries at once.
    groups = {}
    for a, b, q, ref in found:
        g = groups.setdefault((a, b, ref[3]), {"a": a, "b": b, "slot": ref[3], "q": q, "entries": []})
        g["q"] = max(g["q"], q)
        if ref[4] not in [e[0] for e in g["entries"]]:
            g["entries"].append((ref[4], ref[5], ref[7], q))
    # ModdyTheWishWatch : a Minecraft item beyond the stock ones is what the wish IS only when its name is the head
    # of the wish's opening phrase ("a horn that calls my pets"), never a material or a thing in a later clause.
    for key in list(groups):
        g = groups[key]
        if g["slot"] == "shape":
            # ...and only spelt exactly (q 3): a typo is mended toward the Builder's own words, never into a fern
            g["entries"] = [e for e in g["entries"]
                            if not derived_item(e[0]) or (e[3] == 3 and opening_head(toks, g["a"], g["b"]))]
            if not g["entries"]:
                del groups[key]
    _found_materials(slots, groups, toks)        # §4: "into honey blocks", "turns tuff"
    _found_creatures(tree, slots, groups, toks)  # : "make it rain slimes"
    _found_whos(tree, slots, groups, toks)       # #377: "when a lunarian spawns it glows"
    _found_foes(kind, form, slots, groups, toks)  # #445: "a wolf that fights the wither storm"
    ranked = sorted(_turn_groups(slots, list(groups.values()), toks),
                    key=lambda g: (g.get("yields", 0), -(g["b"] - g["a"]), -g["q"], g["a"], order[g["slot"]]))
    anchors = ANCHORS.get((kind["id"], form["id"]), ("from",))
    # A word two pick-one slots of this form both list ("carrot" is a snack's look and its ingredient) goes to the
    # slot another word has NOT already named; with both free, the word before it decides ("from carrots").
    single = [g for g in ranked if not slots[g["slot"]]["steps"] and slots[g["slot"]]["most"] == 1]
    sure = {g["slot"] for g in single
            if not any(o is not g and o["slot"] != g["slot"] and (o["a"], o["b"]) == (g["a"], g["b"]) for o in single)}
    taken, kept, steps = set(), [], []
    for g in ranked:
        span = set(range(g["a"], g["b"]))
        if slots[g["slot"]]["steps"]:
            steps.append(g)
            continue
        if span & taken:
            continue
        if slots[g["slot"]]["most"] == 1:
            rivals = [o for o in single if o is not g and o["slot"] != g["slot"] and (o["a"], o["b"]) == (g["a"], g["b"])]
            if rivals:
                lead = toks[g["a"] - 1] if g["a"] > 0 else ""
                free = [o for o in rivals if o["slot"] not in sure and not any(k["slot"] == o["slot"] for k in kept)]
                mine = g["slot"] in sure or any(k["slot"] == g["slot"] for k in kept)
                if free and (mine or any(lead in CUES.get(o["slot"], ()) for o in free)):
                    continue                     # the other slot's reading of this word is the one that adds something
        taken |= span
        g["entries"].sort(key=lambda e: (-e[3], e[1]))
        kept.append(g)
    for g in steps:
        span = set(range(g["a"], g["b"]))
        # A size or a count never fights another slot for a word: "giant mushrooms" is the mushroom village AND
        # asks for it giant. But inside, or right before, a PART it describes the part: "big wings" are dragon
        # wings on a creature of the usual size, and "two horns" is one creature.
        # The same inside any longer phrase that is not what the wish starts from: "lots of power" is strong, not five.
        if any(k["slot"] not in anchors and k["slot"] != g["slot"] and (
                (span < set(range(k["a"], k["b"])))
                or (g["b"] == k["a"] and not slots[k["slot"]]["steps"] and slots[k["slot"]]["most"] > 1
                    # ...unless that phrase starts with a joining word: "tiny in the sky" is a tiny thing that flies.
                    and not (k["a"] < len(toks) and toks[k["a"]] in STOP))) for k in kept):
            continue
        if not any(k["slot"] == g["slot"] and set(range(k["a"], k["b"])) & span for k in kept):
            g["entries"].sort(key=lambda e: (-e[3], e[1]))
            kept.append(g)
    kept.sort(key=lambda g: g["a"])
    by_slot = {}
    for g in kept:
        by_slot.setdefault(g["slot"], []).append(g)

    # A pick that goes with exactly one pick of another slot names that one too: "a bounce pit" is the ground
    # turning into one, and "drops a diamond" can only follow a mob being defeated.
    for sid in list(by_slot):
        eid = by_slot[sid][0]["entries"][0][0]
        entry = next((e for e in slots[sid]["entries"] if e["id"] == eid), None) \
            or A.found_entry(kind["id"], form["id"], sid, eid)
        for other, allowed in entry.get("only", {}).items():
            # ...and one that needs a pick of a slot the words left alone gets the first it may go with: "it wears a
            # gold hat" is for a zombie or a skeleton, so with no mob named it is the zombie's (never dropped).
            needs = other not in ANCHORS.get((kind["id"], form["id"]), ("from",)) and other in slots \
                and slots[other]["default"] not in allowed
            g0 = by_slot[sid][0]
            if kind["id"] == "rule" and other in ANCHORS[("rule", "rule")] and g0["b"] - g0["a"] < 2 \
                    and kind["id"] not in kind_hits:
                continue                     # : a bare noun ("a cake") is the thing, not a rule that drops it
            if other not in by_slot and (len(allowed) == 1 or needs) and other in slots:
                by_slot[other] = [{"a": g0["a"], "b": g0["a"], "slot": other, "q": g0["q"],
                                   "entries": [(allowed[0], 0, {}, g0["q"])]}]
    _implied_shape(slots, by_slot)
    anchors = ANCHORS.get((kind["id"], form["id"]), ("from",))
    named = [a for a in anchors if a in by_slot]
    if not named:
        return []
    # A form with two anchors (an item's shape and power, a rule's when and then) needs both named, or one of
    # them and a word for the kind: "boots that make me jump high" is not a rule about jumping.
    if len(anchors) == 2 and len(named) == 1 and kind["id"] not in kind_hits and named[0] != "shape":
        return []
    if kind["id"] == "machine" and kind["id"] not in kind_hits:
        # : a snack machine only when he names a machine ("a cake machine", "a cookie factory"). A food word
        # alone asks for the food: "a cake" was answered with four machines that make cake, rated "Not this" 12 of 12.
        return []
    if kind["id"] == "machine" and form["id"] == "composed" and "snack_powers" not in by_slot:
        # A snack machine with no power named is the stock machine, when the look has one; else it is composed.
        ready = tree.form("machine", "ready")
        look = by_slot["look"][0]["entries"][0][0][len("look:"):]
        if ready and any(look.split("_")[0] in e["id"] for e in ready["slots"][0]["entries"]):
            return []

    def weight(g):
        base = SLOT_WEIGHT.get(g["slot"], OTHER_WEIGHT) if g["slot"] in anchors or g["slot"] in SLOT_WEIGHT else OTHER_WEIGHT
        return base * (g["b"] - g["a"]) * QUALITY[g["q"]] // 10

    picks, used, score, alts, swaps = {}, set(), 0, [], []
    for sid, gs in by_slot.items():
        s = slots[sid]
        if s["most"] == 1:
            head = gs[0]
            if sid == "from" and len(gs) > 1 and gs[1]["a"] == gs[0]["b"]:
                head = gs[1]                     # "a robot dog" is a dog
            picks[sid] = [head["entries"][0][0]]
            used |= set(range(head["a"], head["b"]))
            score += weight(head)
            # The head's other entries (a family word) are as sure as their spelling; another phrase's are less so.
            others = [(e, True) for e in head["entries"][1:]] + [(e, False) for g in gs if g is not head for e in g["entries"]]
            for n, (e, same) in enumerate(others):
                alts.append((sid, e[0], weight(head) * e[3] // head["q"] if same else weight(head) * 2 // 3, n))
            for slot2, extra in head["entries"][0][2].items():
                picks.setdefault("+" + slot2, []).extend(extra)
        else:
            chosen = []
            for g in gs:
                if len(chosen) < s["most"] and g["entries"][0][0] not in chosen:
                    chosen.append(g["entries"][0][0])
                    used |= set(range(g["a"], g["b"]))
                    score += weight(g)
                    # A family word ("wings", "horn") names several: each other member is its own tile.
                    for n, e in enumerate(g["entries"][1:]):
                        swaps.append((sid, g["entries"][0][0], e[0], n))
            picks[sid] = chosen
    # What a word also picks elsewhere ("unicorn" is a horse with a unicorn horn), where there is room.
    for sid in [s for s in list(picks) if s.startswith("+")]:
        target = sid[1:]
        extra = picks.pop(sid)
        if target == TURN_FROM and TURN_FROM in by_slot:
            continue                             # 2216: what he named changes is what changes ("smelts sand" is sand)
        if target in slots:
            have = picks.setdefault(target, [])
            for e in extra:
                if e not in have and len(have) < slots[target]["most"]:
                    have.append(e)
    if picks.get("powers") and picks.get("from"):
        # What the body already does needs no pick: a rocket flies, so "a rocket that flies" keeps both power slots.
        has = A.body_powers(tree, kind["id"], form["id"], picks["from"][0])
        picks["powers"] = [p for p in picks["powers"] if p.split(":", 1)[1] not in has]
    if kind["id"] in kind_hits:
        score += KIND_WORD
        used |= kind_hits[kind["id"]]
    else:
        score += KIND_PRIOR.get(kind["id"], 0)
    if kind["id"] == "event" and "event:crowd" in picks.get("motion", []) and "what" not in by_slot:
        score -= CROWD_NOBODY                    # a crowd of nobody he named is the default's crowd (chickens)

    base = {"kind": kind["id"], "form": form["id"], "picks": picks}
    out = []
    n = 0
    for variant, penalty in _variants(tree, kind, form, base, alts, by_slot, swaps):
        fixed = _valid(tree, variant)
        if fixed is None:
            continue
        body_bonus = 0
        if "from" in fixed["picks"] and kind["id"] in ("creature", "ride"):
            # : a body made to be ridden (no longer a bundled power) — the Java matcher's twin
            if tree.entry(kind["id"], form["id"], "from", fixed["picks"]["from"][0]).get("facts", {}).get("ridden") == "1":
                body_bonus = 10 if kind["id"] == "ride" else -10      # a car is something to ride
        # Words read only for a POWER this make could not keep ("smelts ores" on a pickaxe, which cannot carry
        # "Turn things into...") were not used by it: the tile is the closest the Builder has, not a sure match.
        lost = set()
        for g in kept:
            if g["slot"] not in LOSABLE:
                continue
            had = [e[0] for e in g["entries"] if e[0] in variant["picks"].get(g["slot"], [])]
            if had and not any(e in fixed["picks"].get(g["slot"], []) for e in had):
                lost |= set(range(g["a"], g["b"]))
        out.append({"pick": fixed, "score": score - penalty + body_bonus, "order": n, "used": used, "lost": lost,
                    "spans": [(g["a"], g["b"]) for g in kept if not slots[g["slot"]]["steps"]],
                    "anchors": [(g["a"], g["b"]) for a in named for g in by_slot[a]]})
        n += 1
    return out


# ---------------------------------------------------------------- "turn X into Y"
# A material word ("sand", "stone", "gold") is a From pick and a To pick of "Turn things into...". After "into", "to",
# "become" (or "for" in "swap X for Y") it is what things turn INTO; before them, or after "from" or "out of", what
# changes; "Y out of X" makes Y from X. A To word with also-picks names the whole change ("a magic furnace", "midas",
# "disappear"). With no change word at all the material is the item's look; "turns ME into..." is about him.
TURN_FROM, TURN_TO, TURN_POWER = "turn_from", "turn_to", "itempower:turn_into"
# A power and the pages behind it: dropped because the item cannot carry it, its words were not used (_fill).
LOSABLE = {"power", TURN_FROM, TURN_TO}
TO_CUES = {"into", "to", "become", "becomes", "became", "becoming"}
CUE_SKIP = {"my", "your", "his", "her", "their", "our", "some", "all", "lots", "of", "pure", "solid", "real", "shiny",
            "sparkly"}
PERSON = {"me", "myself", "him", "himself", "her", "herself", "them", "themselves", "you", "yourself", "us", "people",
          "player", "players", "everyone", "everybody", "someone", "somebody"}


def _has(g, entry):
    return any(e[0] == entry for e in g["entries"])


def _overlaps(g, others):
    return any(o is not g and g["a"] < o["b"] and o["a"] < g["b"] for o in others)


def _cued(g, toks, verb):
    j = g["a"] - 1
    while j >= 0 and toks[j] in CUE_SKIP:
        j -= 1
    if j >= 0 and (toks[j] in TO_CUES or (verb and toks[j] == "for")):
        return True
    return g["b"] + 1 < len(toks) and toks[g["b"]] == "out" and toks[g["b"] + 1] == "of"


COLOUR_SAID = {"color", "colors", "colour", "colours", "colored", "coloured"}


def _said_as_colour(g, toks):
    """"in gold", "gold colours": the item's look, not what changes."""
    return (g["a"] > 0 and toks[g["a"] - 1] == "in") or (g["b"] < len(toks) and toks[g["b"]] in COLOUR_SAID)


def _orphan_from(g, groups, verbs, toks):
    """A To word standing where what changes goes: after a change word, before "into", with no From word on it or
    between it and the "into"."""
    if not any(v["b"] <= g["a"] for v in verbs) or _cued(g, toks, True) or _said_as_colour(g, toks):
        return False
    froms = [o for o in groups if o["slot"] == TURN_FROM]
    if any(g["a"] < o["b"] and o["a"] < g["b"] for o in froms):
        return False
    for i in range(g["b"], len(toks)):
        if toks[i] in TO_CUES:
            return not any(o["a"] >= g["b"] and o["b"] <= i for o in froms)
    return False


def _found_materials(slots, groups, toks):
    """§4: a material Turn-into's pages do not list, named exactly: an installed BLOCK found by its name where a
    material word stands and none of the pages' words does — right after "into" as a To, right after his change word
    (and before "into") as a From. Blocks only, never refused, never a material both ways. Java:
    Apprentice.foundMaterials."""
    if TURN_TO not in slots or TURN_FROM not in slots or "power" not in slots:
        return
    verbs = [g for g in groups.values() if g["slot"] == "power" and _has(g, TURN_POWER)
             and not (g["b"] < len(toks) and toks[g["b"]] in PERSON)]
    covered = [False] * len(toks)
    for g in groups.values():
        for i in range(g["a"], g["b"]):
            covered[i] = True
    add = []
    for i, t in enumerate(toks):
        if t not in TO_CUES:
            continue
        # A change is said: his change word, or what changes standing right before "into" ("turn dirt into…").
        if not verbs and not any(g["slot"] == TURN_FROM and g["b"] == i for g in groups.values()):
            continue
        j = i + 1
        while j < len(toks) and toks[j] in CUE_SKIP:
            j += 1
        g = _found_material(toks, covered, j, TURN_TO, "turnto:found:")
        if g is not None:
            add.append(g)
    for v in verbs:
        j = v["b"]
        while j < len(toks) and (toks[j] in CUE_SKIP or toks[j] == "the"):
            j += 1
        g = _found_material(toks, covered, j, TURN_FROM, "turnfrom:found:")
        if g is not None and g["b"] < len(toks) and toks[g["b"]] in TO_CUES:
            add.append(g)
    for g in add:
        groups.setdefault((g["a"], g["b"], g["slot"]), g)


CREATURE_SKIP = {"of", "down", "some", "lots", "loads", "with", "the", "a", "an", "many"}


def _found_creatures(tree, slots, groups, toks):
    """: a creature an event that drops creatures does not list, named exactly right after its motion word ("rain
    slimes"): any installed creature the Find would offer (never Moddy's own; a boss too, #379). Java:
    Apprentice.foundCreatures."""
    if "what" not in slots or "motion" not in slots:
        return
    drops = A.drop_motions(tree)
    covered = [False] * len(toks)
    for g in groups.values():
        if g["slot"] == "what":
            continue                             # "slime" is also a bounce pit: a creature after "rain" is read anew
        for i in range(g["a"], g["b"]):
            covered[i] = True
    add = []
    for m in list(groups.values()):
        if m["slot"] != "motion" or not any(e[0] in drops for e in m["entries"]):
            continue
        j = m["b"]
        while j < len(toks) and toks[j] in CREATURE_SKIP:
            j += 1
        g = _found_creature(tree, toks, covered, j)
        if g is not None:
            add.append(g)
    for g in add:
        had = groups.get((g["a"], g["b"], g["slot"]))
        if had is None:
            groups[(g["a"], g["b"], g["slot"])] = g
        elif g["entries"][0][0] not in [e[0] for e in had["entries"]]:
            had["entries"].insert(0, g["entries"][0])   # the creature first: after "rain" it is what falls


def _found_creature(tree, toks, covered, at):
    if at >= len(toks) or covered[at] or toks[at] in STOP:
        return None
    most = 0
    while most < 3 and at + most < len(toks) and toks[at + most] not in CONNECT:
        most += 1
    ix = content_index()
    for n in range(most, 0, -1):
        for h in ix.named_hits(" ".join(toks[at:at + n]), ("MOB",), 6):
            if A.found_entry("event", "made_up", "what", "what:" + h["id"]) is not None:
                return {"a": at, "b": at + n, "slot": "what", "q": 3, "entries": [("what:" + h["id"], 0, {}, 3)]}
    return None


def _found_whos(tree, slots, groups, toks):
    """#377: the mob a rule is about, when it is not one the WHO page lists: any installed creature (never Moddy's own),
    named exactly, in a rule whose words read a mob trigger ("when a lunarian spawns", "if a naga dies"). The first such
    name in the wish; a longer name beats a listed mob inside it ("a sickened creeper" is not a creeper). Java:
    Apprentice.foundWhos."""
    if "who" not in slots or "when" not in slots:
        return
    mob_whens = set()
    for e in slots["who"]["entries"]:
        mob_whens |= set((e.get("only") or {}).get("when", []))
    if not any(g["slot"] == "when" and any(e[0] in mob_whens for e in g["entries"]) for g in groups.values()):
        return
    covered = [False] * len(toks)
    for g in groups.values():
        if g["slot"] == "who":
            continue                             # a listed mob inside a longer name is read anew
        for i in range(g["a"], g["b"]):
            covered[i] = True
    listed = {e["id"] for e in slots["who"]["entries"]}
    for at in range(len(toks)):
        g = _found_who(toks, covered, at, listed)
        if g is None:
            continue
        had = groups.get((g["a"], g["b"], g["slot"]))
        if had is None:
            groups[(g["a"], g["b"], g["slot"])] = g
        elif g["entries"][0][0] not in [e[0] for e in had["entries"]]:
            had["entries"].insert(0, g["entries"][0])
        return


FIGHT_VERBS = {"fights", "fight", "attacks", "attack", "battles", "hunts", "kills"}   # Java: Apprentice.FIGHT_VERBS
FOE_SKIP = {"the", "a", "an"}


def _found_foes(kind, form, slots, groups, toks):
    """#445: whom a "Fights..." move fights, when it is not one the page lists: any installed creature (never Moddy's
    own), named exactly right after a fight verb ("fights the wither storm"). The group spans the verb too. The first
    such name in the wish. Java: Apprentice.foundFoes."""
    if A.FOE_SLOT not in slots:
        return
    listed = {e["id"] for e in slots[A.FOE_SLOT]["entries"]}
    ix = content_index()
    for v in range(len(toks)):
        if toks[v] in FIGHT_VERBS:
            at = v + 1
        elif toks[v] == "goes" and v + 1 < len(toks) and toks[v + 1] == "after":
            at = v + 2
        else:
            continue
        while at < len(toks) and toks[at] in FOE_SKIP:
            at += 1
        most = 0
        while most < 3 and at + most < len(toks) and toks[at + most] not in CONNECT:
            most += 1
        for n in range(most, 0, -1):
            for h in ix.named_hits(" ".join(toks[at:at + n]), ("MOB",), 6):
                eid = "mob:" + h["id"]
                if eid in listed:
                    return                       # the page's own tile: the keywords read it
                if A.found_entry(kind["id"], form["id"], A.FOE_SLOT, eid) is not None:
                    groups[(v, at + n, A.FOE_SLOT)] = {"a": v, "b": at + n, "slot": A.FOE_SLOT, "q": 3,
                                                       "entries": [(eid, 0, {}, 3)]}
                    return


def _found_who(toks, covered, at, listed):
    if at >= len(toks) or covered[at] or toks[at] in STOP:
        return None
    most = 0
    while most < 3 and at + most < len(toks) and toks[at + most] not in CONNECT and not covered[at + most]:
        most += 1
    ix = content_index()
    for n in range(most, 0, -1):
        for h in ix.named_hits(" ".join(toks[at:at + n]), ("MOB",), 6):
            eid = "mob:" + h["id"]
            if eid in listed:
                return None                      # the page's own tile: the keywords read it
            if A.found_entry("rule", "rule", "who", eid) is not None:
                return {"a": at, "b": at + n, "slot": "who", "q": 3, "entries": [(eid, 0, {}, 3)]}
    return None


def _found_material(toks, covered, at, slot, prefix):
    if at >= len(toks) or covered[at] or toks[at] in STOP:
        return None
    most = 0
    while most < 4 and at + most < len(toks) and toks[at + most] not in TO_CUES \
            and toks[at + most] not in CONNECT:
        most += 1
    ix = content_index()
    for n in range(most, 0, -1):
        for h in ix.named_hits(" ".join(toks[at:at + n]), ("BLOCK",), 6):
            if A.turn_block(h["id"]):
                return {"a": at, "b": at + n, "slot": slot, "q": 3, "entries": [(prefix + h["id"], 0, {}, 3)]}
    return None


def _turn_groups(slots, groups, toks):
    if TURN_TO not in slots or TURN_FROM not in slots or "power" not in slots:
        return groups
    verbs, person = [], False
    for g in groups:
        if g["slot"] == "power" and _has(g, TURN_POWER):
            if g["b"] < len(toks) and toks[g["b"]] in PERSON:
                person = True                    # "turns me into a chicken": not a block or a thing he carries
            else:
                verbs.append(g)
    # "turns leaves into wool" where the To page has no wool: not a turn-into tile at all, never a quiet other target.
    for i, t in enumerate(toks):
        if person:
            break
        if t not in TO_CUES:
            continue
        after = any(g["b"] == i and (any(g is v for v in verbs) or g["slot"] == TURN_FROM) for g in groups)
        j = i + 1
        while j < len(toks) and toks[j] in CUE_SKIP:
            j += 1
        target = any(g["slot"] == TURN_TO and g["a"] == j for g in groups)
        person = after and j < len(toks) and toks[j] not in STOP and not target
    # "turn all the gold here into dirt" where the From page has no gold: what he names as changing is a To word in
    # the From place (after his change word, before "into", nothing the From page lists between). No turn-into tile.
    if not person:
        person = any(_orphan_from(g, groups, verbs, toks) for g in groups if g["slot"] == TURN_TO)
    out = []
    if person:
        for g in groups:
            if g["slot"] == "power":
                g["entries"] = [e for e in g["entries"] if e[0] != TURN_POWER]
                if g["entries"]:
                    out.append(g)
            elif g["slot"] not in (TURN_TO, TURN_FROM):
                out.append(g)
        return out
    verb = bool(verbs)
    tos = []
    for g in groups:
        if g["slot"] != TURN_TO:
            continue
        whole = any(e[2] for e in g["entries"])
        whole_from = any(TURN_FROM in e[2] for e in g["entries"])
        from_before = any(o["slot"] == TURN_FROM and o["b"] <= g["a"] for o in groups)
        if _cued(g, toks, verb) or (whole and (whole_from or from_before)):
            tos.append(g)
    froms = [g for g in groups if g["slot"] == TURN_FROM and not _cued(g, toks, verb) and (verb or tos)]
    named = tos + froms
    for g in groups:
        if g["slot"] == TURN_TO:
            if any(g is t for t in tos):
                out.append(g)
        elif g["slot"] == TURN_FROM:
            if any(g is f for f in froms):
                out.append(g)
        elif g["slot"] == "power":
            is_verb = any(g is v for v in verbs)
            over = _overlaps(g, named)
            if not is_verb and (over or (tos and not verb)):
                continue                         # "grass" is what changes; with no other change word, the change is the power
            if not is_verb and named and any(not _overlaps(v, named) for v in verbs):
                # 2236: a change said in full ("turn to cobbles", "turns sand into glass") is the power; another power
                # word ("frozen", "fiery") is then how it looks, so it is ranked after every other reading of its words.
                g["yields"] = 1
            another = any(v is not g and not _overlaps(v, named) for v in verbs)
            longer = any(g["a"] < n["b"] and n["a"] < g["b"] and g["b"] - g["a"] > n["b"] - n["a"] for n in named)
            if is_verb and over and another and not longer:
                continue                         # a tool word on a word he uses as a material gives way to his change word
            out.append(g)
        else:
            out.append(g)
    return out


def _implied_shape(slots, by_slot):
    """'Turn things into...' with what changes (or into what) named, on no named item: a wand, which aims."""
    if "shape" not in slots or TURN_TO not in slots or "power" not in by_slot or "shape" in by_slot:
        return
    head = by_slot["power"][0]["entries"][0]
    if head[0] != TURN_POWER or not (TURN_FROM in by_slot or TURN_TO in by_slot or TURN_FROM in head[2] or TURN_TO in head[2]):
        return
    entry = next((e for e in slots["power"]["entries"] if e["id"] == TURN_POWER), None)
    fits = (entry or {}).get("only", {}).get("shape", [])
    pick = "stock:wand" if "stock:wand" in fits else (fits[0] if fits else "")
    if pick:
        g0 = by_slot["power"][0]
        by_slot["shape"] = [{"a": g0["a"], "b": g0["a"], "slot": "shape", "q": g0["q"], "entries": [(pick, 0, {}, g0["q"])]}]


def _variants(tree, kind, form, base, alts, by_slot, swaps=()):
    """The base pick, then each alternative: (pick, how much less sure it is)."""
    yield base, 0
    for sid, was, now, n in list(swaps)[:4]:
        if was in base["picks"].get(sid, []) and now not in base["picks"][sid]:
            yield {"kind": base["kind"], "form": base["form"],
                   "picks": {**base["picks"], sid: [now if e == was else e for e in base["picks"][sid]]}}, 2 + n
    for sid, entry, w, n in alts[:6]:
        v = {"kind": base["kind"], "form": base["form"], "picks": {**base["picks"], sid: [entry]}}
        yield v, (SLOT_WEIGHT.get(sid, OTHER_WEIGHT) - w if w < SLOT_WEIGHT.get(sid, OTHER_WEIGHT) else 0) + 1 + n
    if base["picks"].get("scheme"):
        # A colour word is only ever the nearest scheme ("a brown bear" is a bear): also offer it as it comes.
        yield {"kind": base["kind"], "form": base["form"], "picks": {s: v for s, v in base["picks"].items() if s != "scheme"}}, 8
    # A required pick the words did not name: offer the first few that fit, the Builder's own order.
    for sid in {"item": ("power", "shape"), "event": ("what",), "rule": ("does", "when"), "machine": ("snack_powers",),
                "magic_block": ("power",)}.get(kind["id"], ()):
        slot = next((s for s in form["slots"] if s["id"] == sid), None)
        if slot is None or sid in by_slot or sid in base["picks"]:
            continue
        n = 0
        for e in slot["entries"]:
            v = {"kind": base["kind"], "form": base["form"], "picks": {**base["picks"], sid: [e["id"]]}}
            if _valid(tree, v) is None:
                continue
            if n > 0:
                yield v, 3 + n
            n += 1
            if n == 4:
                break


def _valid(tree, pick):
    """The pick made valid by dropping what cannot go together (the later-named part gives way), or None."""
    pick = {"kind": pick["kind"], "form": pick["form"], "picks": {s: list(v) for s, v in pick["picks"].items() if v}}
    for _ in range(8):
        why = A.problems(tree, pick)
        if not why:
            return pick
        slot = why[0].split(":")[0]
        if slot == "parts" and "boxes" in why[0]:
            swapped = _plainer(tree, pick)
            if swapped:
                continue
        if slot == "parts" or (slot in pick["picks"] and len(pick["picks"][slot]) > 1):
            pick["picks"][slot] = pick["picks"][slot][:-1]
            if not pick["picks"][slot]:
                del pick["picks"][slot]
        elif slot in pick["picks"] and slot not in ("from", "look", "motion", "shape", "when", "material"):
            del pick["picks"][slot]
        else:
            return None
    return None


def _plainer(tree, pick):
    """Swap the costliest part for the cheapest other part of the same kit that costs less (bat wings -> wings)."""
    body = tree.entry(pick["kind"], pick["form"], "from", pick["picks"]["from"][0])
    cost = lambda p: int(body["facts"].get("cost:" + p, 0))
    parts = tree.slot(pick["kind"], pick["form"], "parts")["entries"]
    kit = {e["id"]: e["facts"].get("kit", "") for e in parts}
    have = pick["picks"]["parts"]
    for p in sorted(have, key=lambda p: -cost(p)):
        # The kit's plain part first (wings for bat wings), then the cheapest.
        for e in sorted(parts, key=lambda e: (e["id"] != "kit:" + kit[e["id"]], cost(e["id"]))):
            if kit[e["id"]] == kit[p] and e["id"] not in have and cost(e["id"]) < cost(p):
                have[have.index(p)] = e["id"]
                return True
    return False


# ── HOW SURE THE TOP TILE IS: the collaborate mode (docs/APPRENTICE_REFRESH.md) ──────────────────────────────────
# A Magician who chose the Apprentice gets its page only when it may have what he asked for, and the "✪ Moddy wishes
# it from scratch" tile is placed by how sure the Apprentice is. Three bands, from what the matcher already knows:
#   SURE     every meaningful word was read (reach "in"), the top tile KEEPS every word read (`left_out`), and no
#            word it used is a STAND-IN for its pick (apprentice/standins.json: "tiger" makes the Lion). The make is tile 1 and ✪ is tile 2: on such a page the
#            right make is the top tile or nowhere (145 of 149 hits, 2026-11-15).
#   CLOSE    at least half the meaningful words were read: ✪ is tile 1, the Apprentice's makes follow.
#   NOTHING  no tile, or under half the words read: no page; the Magician grants it. Those tiles are right ≤ 6% of the time.
# The Java port is wishbuilder/ApprenticeConfidence; the maintainers' collaborate-mode check holds the two equal.
SURE, CLOSE, NOTHING = "sure", "close", "nothing"
CLOSE_READ = (1, 2)                      # read at least 1/2 of the meaningful words: integer arithmetic, as in Java
STANDINS = os.path.join(A.REPO, "src", "main", "resources", "apprentice", "standins.json")
_EXACT = {}


def _exact_words(tree):
    """{(slot, entry id): set of stemmed phrases that name the pick itself}. A word the stand-in file has not
    classified is NOT in it (untrusted until tools/apprentice-standins.py has read it); the label always is."""
    key = id(tree)
    if key not in _EXACT:
        data = {"picks": {}}
        if os.path.exists(STANDINS):
            with open(STANDINS) as f:
                data = json.load(f)
        out = {}
        for k in tree.data["kinds"]:
            for fm in k["forms"]:
                for s in fm["slots"]:
                    if s["steps"]:
                        continue
                    for e in s["entries"]:
                        row = data["picks"].get(f"{s['id']}|{e['id']}", {"words": [], "near": []})
                        ok = set(row["words"]) - set(row["near"])
                        ok.add(re.sub(r"[^a-z0-9]+", " ", e["label"].lower()).strip())
                        out.setdefault((s["id"], e["id"]), set()).update(
                            tuple(stem(t) for t in w.split() if t not in ARTICLES) for w in ok)
        _EXACT[key] = out
    return _EXACT[key]


def _phrases(ix, toks):
    """find(), with the declared phrase each match read: (start, end, stems, ref)."""
    return _cached(_PHRASE_CACHE, (id(ix), tuple(toks)), lambda: _phrases_uncached(ix, toks))


def _phrases_uncached(ix, toks):
    reads = [ix.readings(t) for t in toks]
    torn = _torn(reads, ix)                      # step 6: an ambiguous typo is read as neither, here too
    out = []
    for i in range(len(toks)):
        for s0, q0 in reads[i]:
            for stems, ref in ix.terms.get(s0, ()):
                if i + len(stems) > len(toks) or (i in torn and len(stems) == 1):
                    continue
                if all(any(ss == stems[j] for ss, qq in reads[i + j]) for j in range(1, len(stems))):
                    out.append((i, i + len(stems), stems, ref))
    return out


def stand_ins(tree, got):
    """The words the keyword top tile read only as a stand-in for its pick, as typed: [] when every one is exact."""
    if not got["offers"]:
        return []
    top = got["offers"][0]
    pick, used, toks = top["pick"], set(top["used"]), got["toks"]
    exact = _exact_words(tree)
    near = []
    for sid, chosen in sorted(pick["picks"].items()):
        if (sid, chosen[0] if chosen else None) not in exact and not any((sid, c) in exact for c in chosen):
            continue                             # a step slot (a size, a count): never a stand-in
        for eid in chosen:
            spans = [(a, b, st) for a, b, st, ref in _phrases(index_for(tree), toks)
                     if ref[0] == "slot" and ref[1] == pick["kind"] and ref[2] == pick["form"] and ref[3] == sid
                     and ref[4] == eid and set(range(a, b)) <= used]
            if not spans:
                continue                         # the form supplied it (a default, a pick that goes with another)
            # Each WHOLE phrase read for the pick: "car" inside "race car" is not a second, exact reading.
            whole = [(a, b, st) for a, b, st in spans
                     if not any(a2 <= a and b <= b2 and (b2 - a2) > (b - a) for a2, b2, _ in spans)]
            for a, b, st in sorted(set(whole)):
                if st not in exact[(sid, eid)]:
                    near.append(" ".join(toks[a:b]))
    return near


def _keeps(tree, pick, ref):
    """Does this pick keep what a slot word names? When it holds that entry, and also when the word names a power the
    pick's body already has ("a dragon that can fly": the dragon flies, so no flying pick, yet "fly" is granted).
    The Java port is Apprentice.keeps."""
    if ref[1] != pick["kind"] or ref[2] != pick["form"]:
        return False
    if ref[4] in pick["picks"].get(ref[3], []):
        return True
    if ref[3] != "powers" or not pick["picks"].get("from"):
        return False
    slot = tree.slot(pick["kind"], pick["form"], "from")
    body = next((e for e in (slot["entries"] if slot else []) if e["id"] == pick["picks"]["from"][0]), None)
    if not body:
        return False
    return ref[4][ref[4].find(":") + 1:] in body.get("facts", {}).get("has", "").split(",")


def left_out(tree, got):
    """Meaningful words the keywords READ that the top tile does not KEEP, as typed: a power that does not fit the
    shape and was dropped ("a sword that gives me speed"), a part swapped for a plainer one ("antlers" made horns), a
    thing the make kept its default for ("rain diamonds" still rains chickens), a word for another kind of thing
    ("64 iron blocks" as ingots). Reach calls all of these read; the collaborate mode must not call them sure."""
    if not got["offers"]:
        return []
    pick, toks = got["offers"][0]["pick"], got["toks"]
    kept = set()
    for a, b, st, ref in _phrases(index_for(tree), toks):
        if ref[0] == "kind" and ref[1] == pick["kind"]:
            kept |= set(range(a, b))
        elif ref[0] == "slot" and _keeps(tree, pick, ref):
            kept |= set(range(a, b))
    content = [i for i, t in enumerate(toks) if t not in STOP and not isnum(t)]
    unread = set(got.get("unread", []))
    return [toks[i] for i in content if i not in unread and i not in kept]


def confidence(tree, text, reader=None, threshold=None):
    """{band, offers, reach, read, content, stand_ins}: the page the house opens for these words and how sure it is."""
    got = _keywords(tree, text)
    page = hybrid(tree, got, reader, threshold) if reader is not None and got["offers"] else \
        {"offers": [o["pick"] for o in got["offers"]], "reach": got["reach"], "unmatched": got["unmatched"]}
    page = with_found(tree, text, got, page)
    page = with_number(tree, text, got, page)
    first = page.pop("found_first", False)
    content = [i for i, t in enumerate(got["toks"]) if t not in STOP and not isnum(t)]
    read = len(content) - (len(page["unmatched"]) if first else len(got.get("unread", [])))
    near = stand_ins(tree, got)
    dropped = left_out(tree, got)
    if not page["offers"] or read * CLOSE_READ[1] < len(content) * CLOSE_READ[0]:
        band = NOTHING
    elif page["reach"] == "in" and not (lambda n: n["cant"] or n["near"])(
            notes(tree, text, page["offers"][0] if first else got["offers"][0]["pick"])) \
            and not _number_note(tree, text, page["offers"][0]) \
            and not _unsure(got["toks"], A.filled(tree, page["offers"][0]), tree):   # : to ride or wear, it must be
        # SURE = every word read, and the top keyword tile keeps every meaningful word with no stand-in. The same
        # test the Java port makes (Apprentice.confidence, through Apprentice.notes), so the two cannot drift.
        band = SURE
    else:
        band = CLOSE
    # strata, fixed 2026-11-15 before the second sealed set: AUTO is a sure page the Apprentice might make with no
    # page at all (no other tile of the same thing, e.g. four kinds of wings; and at least two meaningful words, since
    # "give me 64 diamonds" and "get me home" say too little to act on unasked). Within close, how much was read.
    top = page["offers"][0] if page["offers"] else None
    family = sum(1 for o in page["offers"][1:] if top and (o["kind"], o["form"]) == (top["kind"], top["form"])
                 and o["picks"].get("from") == top["picks"].get("from"))
    if band == SURE:
        stratum = "auto" if family == 0 and len(content) >= 2 else "sure"
    elif band == CLOSE:
        stratum = "close_hi" if read * 4 >= len(content) * 3 else "close_lo"
    else:
        stratum = "nothing"
    return {"band": band, "stratum": stratum, "offers": page["offers"], "reach": page["reach"], "read": read,
            "content": len(content), "family": family, "stand_ins": near, "left_out": dropped}


# ── WHAT A TILE LEAVES OUT, NAMED ──────────────────────────────────────────────────────────────────────────
# maintainers, 2026-11-15: "this would be fine to grant if we had a way to deterministically say 'sorry, can't do horns'".
# For ANY tile (not only the top one, as `left_out` and `stand_ins` above): the meaningful words it does not keep, and
# the words it used only as a stand-in for its pick. The Java port is Apprentice.notes; --sync holds the two equal.
NOTE_WORDS = 3                           # at most this many named, then "and more"


def notes(tree, text, pick):
    """{"cant": [words as read, after typo repair], "near": [[word, the pick's label], ...]} for one tile."""
    ix = index_for(tree)
    toks = ix.normalize(words_of(text))
    if is_found(tree, pick):                          # : an installed thing keeps the words that named it
        f = found(tree, text, want=pick["picks"]["from"][0])
        kept = f[1] if f else set()
        return {"cant": [t for i, t in enumerate(toks) if t not in STOP and not isnum(t) and i not in kept],
                "near": ([f[2]] if f and f[2] else []) + _number_note(tree, text, pick)}
    exact = _exact_words(tree)
    kept, mine = set(), []
    for a, b, st, ref in _phrases(ix, toks):
        if ref[0] == "kind" and ref[1] == pick["kind"]:
            kept |= set(range(a, b))
        elif ref[0] == "slot" and _keeps(tree, pick, ref):
            kept |= set(range(a, b))
            if (ref[3], ref[4]) in exact:
                mine.append((a, b, st, ref[3], ref[4]))
    content = [i for i, t in enumerate(toks) if t not in STOP and not isnum(t)]
    cant = [toks[i] for i in content if i not in kept]
    near = _number_note(tree, text, pick)
    for sid, eid in sorted({(m[3], m[4]) for m in mine}):
        spans = [(a, b, st) for a, b, st, s, e in mine if (s, e) == (sid, eid)]
        whole = [(a, b, st) for a, b, st in spans
                 if not any(a2 <= a and b <= b2 and (b2 - a2) > (b - a) for a2, b2, _ in spans)]
        for a, b, st in sorted(set(whole)):
            if st not in exact[(sid, eid)]:
                near.append([" ".join(toks[a:b]), tree.entry(pick["kind"], pick["form"], sid, eid)["label"]])
    return {"cant": cant, "near": [list(x) for x in sorted({tuple(x) for x in near})]}   # each stand-in once


# ── ANY INSTALLED THING ─────────────────────────────────────────────────────
# Besides the Builder's own picks, his words may NAME a real installed creature or item ("a bee", "golden apples",
# "a cake"). content_search (the same search as the Magician's find_content, held equal to Java's content/ContentIndex)
# finds it, and it becomes a make: a real creature (creature/animal, "mob:<id>") or a Supplies of the item
# (supplies/ready, "item:<id>"). Only an exact name counts (Tier NAME). Size and count words are never read as things
# ("giant" is a size, not minecraft:giant). A found thing goes FIRST only when it keeps more of his words than the
# keyword top tile keeps exactly ("a huge pumpkin castle" stays a castle); otherwise it is a later tile. Java:
# Apprentice.found.
_CONTENT_IX = None


def content_index():
    global _CONTENT_IX
    if _CONTENT_IX is None:
        import content_search
        _CONTENT_IX = content_search.load()
    return _CONTENT_IX


_STEP_WORDS = {}


def step_words(tree):
    """Every word a size, count or amount slot lists, stemmed: never read as a thing."""
    key = id(tree)
    if key not in _STEP_WORDS:
        out = set()
        for k in tree.data["kinds"]:
            for f in k["forms"]:
                for s in f["slots"]:
                    if s["steps"]:
                        for e in s["entries"]:
                            for w in e["words"]:
                                phrase = parse_word(w)[0]
                                if " " not in phrase:            # "cat 5" (a storm's category) is no reason to
                                    out.add(stem(phrase))        # never read "cat" as a cat

        _STEP_WORDS[key] = out
    return _STEP_WORDS[key]


def _found_count(tree, toks, kind, form, slot):
    """(value, token index) of a count word for this slot ("two", "64"), or (None, None)."""
    s = tree.slot(kind, form, slot)
    if not s:
        return None, None
    for i, t in enumerate(toks):
        for e in s["entries"]:
            if t == e["id"] or any(stem(w) == t for w in e["words"] if " " not in w):
                return e["id"], i
    return None, None


def found(tree, text, got=None, want=None):
    """(pick, kept token indexes, said) for the installed thing his words name, or None. `want`: only that pick's id.
    `said` is None for an exact name, else [the words as typed, the thing's name]: a misspelt name put right,
    which `notes` names as a stand-in, so a page that rests on it is never sure."""
    got = got or _keywords(tree, text)
    return _cached(_FOUND_CACHE, (id(tree), tuple(got["toks"]), want), lambda: _found_uncached(tree, got, want))


def _found_uncached(tree, got, want):
    toks = got["toks"]
    steps = step_words(tree)
    ix = content_index()
    # The words the Builder's keywords read EXACTLY as typed; any other word (unread, or read only through a typo repair
    # or a stand-in) may be put right as an installed thing's name.
    exact_read = set()
    for a, b, st, _ref in _phrases(index_for(tree), toks):
        if " ".join(st) == " ".join(stem(t) for t in toks[a:b]):
            exact_read |= set(range(a, b))

    def usable(words):
        return not any(w in STOP or w.isdigit() or w in steps or w in CONNECT for w in words)

    def keep(look):
        return [h for h in look
                if not h["id"].startswith(A.OWN)
                and not (h["kind"] == "ITEM" and A.refused(h["id"]))   # 2304: never "Uncraftable Potion"
                and tree.slot(*(("creature", "animal") if h["kind"] == "MOB" else ("supplies", "ready")), "from")
                and (not want or ("mob:" if h["kind"] == "MOB" else "item:") + h["id"] == want)]

    # #380: the mod's own name as a qualifier ("a dungeons mobs wraith", "the mutant mobs mod ender dragon"): the thing
    # is looked for in that mod alone, by the words beside the name. Java: Apprentice.qualified.
    q = _qualified(ix, toks, usable, keep)
    if q == "NOTHING":
        return None                              # #400: a quality no creature of that mod has: no answer, not a wrong one
    if q:
        return _found_pick(tree, toks, q[0], q[1], q[2], q[3])
    # Every exact name first, the longest first; a misspelt name of the same length after it ("a sickend zombie" is a
    # Sickened Zombie, not a zombie: #380), then a shorter one.
    order = [(length, respell) for length in (4, 3, 2, 1) for respell in (False, True)]
    for length, respell in order:
        for i in range(len(toks) - length + 1):
            span = list(range(i, i + length))
            words = [toks[j] for j in span]
            if not usable(words):
                continue
            if respell:
                # Only words the Builder's keywords did not read are put right, and at least one must be: "a carrot"
                # is never a parrot. A word the index knows is never respelt (readings keeps it as typed).
                if all(j in exact_read for j in span) or any(j in exact_read and stem(toks[j]) not in ix.vocab for j in span):
                    continue
                look = ix.respelt(" ".join(words), ("MOB", "ITEM"), 6)
            else:
                look = ix.named_hits(" ".join(words), ("MOB", "ITEM"), 6)   # = search's top 6, Tier NAME
            hits = keep(look)
            if not hits:
                continue
            mobs = [h for h in hits if h["kind"] == "MOB"]
            h = (mobs or hits)[0]
            if _listed(tree, h):        # the menu's own pick ("a chicken", "some sticks") is the keywords' to read
                continue
            return _found_pick(tree, toks, h, set(span), [" ".join(words), h["name"]] if respell else None,
                               _others(tree, hits, h))
    # #380: a part of one thing's name ("a wroughtnaut" is the Ferrous Wroughtnaut): every word in the name of at most
    # four installed creatures or items (a pick of them), at least one word the Builder's keywords did not read, and one
    # that is no English word. Java: Apprentice.findThing.
    for length in (3, 2, 1):
        for i in range(len(toks) - length + 1):
            span = list(range(i, i + length))
            words = [toks[j] for j in span]
            if not usable(words) or all(j in exact_read for j in span) or any(len(w) < 4 for w in words):
                continue
            if all(w in english() or stem(w) in english() for w in words):
                continue                     # a word like "charged" names nothing by itself: an invented one does
            look = [h for h in ix.search(" ".join(words), ("MOB", "ITEM"), 9) if h["tier"] == "ALL_WORDS"]
            hits = keep(look)
            ids = list(dict.fromkeys(h["id"] for h in hits))
            if not ids or len(ids) > 4:
                continue
            mobs = [h for h in hits if h["kind"] == "MOB"]
            h = (mobs or hits)[0]
            if _listed(tree, h):
                continue
            return _found_pick(tree, toks, h, set(span), [" ".join(words), h["name"]], _others(tree, hits, h))
    return None


def _namespaces(ix):
    out = getattr(ix, "_ns", None)
    if out is None:
        out = sorted({i.split(":", 1)[0] for i, _k, _n in ix.entries} - {"minecraft", A.OWN[:-1]})
        ix._ns = out
    return out


def _spells_mod(words, ns):
    """Do these typed words spell this mod's namespace ("dungeons mobs", "mutant mobs mod" for themutantmobsmod,
    "mowzie" for mowziesmobs, "mass destruction" for bosses_of_mass_destruction)? Their letters are the whole of it,
    or it without a leading "the" or a trailing "mod", or the start of it, five letters and half of it at least; or
    two or more of its own words, in order."""
    word = "".join(words)
    n = ns.replace("_", "")
    forms = {n}
    if n.startswith("the"):
        forms.add(n[3:])
    for f in list(forms):
        if f.endswith("mod"):
            forms.add(f[:-3])
    if word in forms or any(len(word) >= 5 and 2 * len(word) >= len(f) and f.startswith(word) for f in forms):
        return True
    parts = ns.split("_")
    k = len(words)
    return k >= 2 and any(parts[i:i + k] == list(words) for i in range(len(parts) - k + 1))


def _mod_slug(name):
    """#399: a mod's display name as a namespace is spelt ("Mowzie's Mobs" -> mowzies_mobs). Java: Apprentice.modSlug."""
    s = re.sub(r"[^a-z0-9]+", "_", name.lower().replace("'", "").replace("\u2019", "")).strip("_")
    return s or None


def _spells_mod_named(ix, words, ns):
    """The typed words spell this mod's namespace or (#399) its display name."""
    if _spells_mod(words, ns):
        return True
    slug = _mod_slug(getattr(ix, "mods", {}).get(ns) or "")
    return bool(slug) and slug != ns and _spells_mod(words, slug)


def _mod_words(ix, mods):
    out = set()
    for m in mods:
        out |= {stem(p) for p in m.split("_")}
        slug = _mod_slug(getattr(ix, "mods", {}).get(m) or "")
        if slug:
            out |= {stem(p) for p in slug.split("_")}
    return out


def _by_quality(ix, toks, i, length, mods, keep):
    """#400: the words right after the mod's name, else right before it, are quality words alone ("a boss", "a friendly
    one", "a pet"): its creatures with every quality, in the index's order; "NOTHING" when none has it; None when the
    words are no quality. Java: Apprentice.byQuality."""
    import content_search
    for a, b in ((i + length, i + length + 3), (i - 3, i)):
        a, b = max(a, 0), min(b, len(toks))
        for n in range(b - a, 0, -1):
            s, e = (a, a + n) if a >= i + length else (b - n, b)
            words = toks[s:e]
            qs = content_search.qualities(words)
            if not qs:
                continue
            look = [{"id": eid, "kind": "MOB", "name": name, "tier": "ALL_WORDS"}
                    for eid, kind, name in ix.entries
                    if kind == "MOB" and eid.split(":", 1)[0] in mods
                    and all(content_search.has_quality(ix.mobs.get(eid), q) for q in qs)]
            hits = keep(look)
            if not hits:
                return "NOTHING"
            h = hits[0]
            return h, set(range(i, i + length)) | set(range(s, e)), [" ".join(words), h["name"]], _others(None, hits, h)
    return None


def _qualified(ix, toks, usable, keep):
    """(hit, kept, said) for the thing a mod's name narrows the wish to, or None. The name is one to four words
    together; the thing is named by up to three words right after it, else right before it. Failing a name, quality
    words beside it ("a gt mobs boss") pick by the creatures' facts (#400); "NOTHING" when no creature has them."""
    for length in (4, 3, 2, 1):
        for i in range(len(toks) - length + 1):
            mods = [ns for ns in _namespaces(ix) if _spells_mod_named(ix, toks[i:i + length], ns)]
            if not mods:
                continue
            mod_words = _mod_words(ix, mods)
            for a, b in ((i + length, i + length + 3), (i - 3, i)):
                a, b = max(a, 0), min(b, len(toks))
                for n in range(b - a, 0, -1):
                    s, e = (a, a + n) if a >= i + length else (b - n, b)
                    words = toks[s:e]
                    if not words or not usable(words):
                        continue
                    if all(stem(w) in mod_words for w in words):
                        continue                 # only the mod's own name again: every thing of it has those words
                    lo, hi = min(s, i), max(e, i + length)
                    if ix.named_hits(" ".join(toks[lo:hi]), ("MOB", "ITEM"), 1):
                        continue                 # the words together are a thing's own name ("a wither storm")
                    look = [h for h in ix.search(" ".join(words), ("MOB", "ITEM"), 400)
                            if h["id"].split(":", 1)[0] in mods and h["tier"] != "FIRST_WORD"
                            and _names(h, words)]
                    hits = keep(look)
                    if hits:
                        mobs = [h for h in hits if h["kind"] == "MOB"]
                        h = (mobs or hits)[0]
                        said = None if h["tier"] == "NAME" else [" ".join(words), h["name"]]
                        best = [x for x in hits if x["tier"] == h["tier"]]
                        return h, set(range(i, i + length)) | set(range(s, e)), said, _others(None, best, h)
            q = _by_quality(ix, toks, i, length, mods, keep)
            if q is not None:
                return q
    return None


def _names(h, words):
    """Do these words name this thing by its own name or id path (never by its mod's name), each word as typed or
    put right ("symbiont" names the Withered Symbiont; "storm" does not name the Tentacle of the Wither Storm Mod)?"""
    import content_search
    own = set(content_search.stems(h["name"])) | set(content_search.stems(content_search.path(h["id"])))
    ix = content_index()
    return all(any(r in own for r in ix.readings(stem(w))) for w in words)


def _others(tree, hits, h):
    """#380: the OTHER things the same words name as well as the found one (two mods' "Geomancer Staff", a mob and an
    item both called "Void Blossom", three "Monstrosity"s): each a tile of its own, so the page is a pick of them, never
    a silent first match. Mobs first, then items, as the found thing is chosen; at most three. Java:
    Apprentice.others."""
    out, seen = [], {(h["kind"], h["id"])}
    for x in sorted(hits, key=lambda x: x["kind"] != "MOB"):
        if (x["kind"], x["id"]) not in seen and (tree is None or not _listed(tree, x)):
            seen.add((x["kind"], x["id"]))
            out.append(("mob:" if x["kind"] == "MOB" else "item:") + x["id"])
    return out[:3]


def _found_pick(tree, toks, h, kept, said, others=()):
    if h["kind"] == "MOB":
        n, at = _found_count(tree, toks, "creature", "animal", "count")
        pick = {"kind": "creature", "form": "animal", "picks": {"from": ["mob:" + h["id"]]}}
        if n:
            pick["picks"]["count"] = [n]
            kept.add(at)
        for slot in ("mobsize", "acts", A.FOE_SLOT):   # "a giant skeleton" "wolves that are my friends", #452 its foe
            got_ = _found_size(tree, toks, slot)
            if got_ and slot == A.FOE_SLOT and not (toks[got_[1]] in FIGHT_VERBS or toks[got_[1]] == "goes"):
                got_ = None                      # #452: a foe only after a fight verb ("a sickly zombie" is no foe)
            if got_:
                pick["picks"][slot] = [got_[0]]
                kept |= set(range(got_[1], got_[2]))
    else:
        n, at = _found_count(tree, toks, "supplies", "ready", "amount")
        pick = {"kind": "supplies", "form": "ready", "picks": {"from": ["item:" + h["id"]]}}
        if n:
            pick["picks"]["amount"] = [n]
            kept.add(at)
    if others:
        pick["_others"] = list(others)
    return pick, kept, said


def _found_size(tree, toks, slot="mobsize"):
    """(entry id, start, end) of a real creature's named size (or how it acts) in the words, or None: the first
    by position, then the longest, then the entry id (Java: Apprentice.foundSize)."""
    hits = [(a, -(b - a), ref[4], b) for a, b, st, ref in _phrases(index_for(tree), toks)
            if ref[0] == "slot" and ref[1:4] == ("creature", "animal", slot)]
    if not hits:
        return None
    a, _n, eid, b = min(hits)
    return eid, a, b


def _listed(tree, h):
    """Is this installed thing already one of the menu's own picks ("mob:minecraft:cow", "supply:stick")?"""
    if h["kind"] == "MOB":
        ids = {e["id"] for e in tree.slot("creature", "animal", "from")["entries"]}
        return "mob:" + h["id"] in ids
    ids = {e["id"] for e in tree.slot("supplies", "ready", "from")["entries"]}
    ns, _, path = h["id"].partition(":")
    return ns == "minecraft" and "supply:" + path in ids


# ── ANY NUMBER ────────────────────────────────────────────────────────────────────────────────────────────
# A count or amount used to be read only when it was one of the slider's own steps ("two", "16", "a stack"); any other
# number was dropped while the page said it read every word ("7 bees" made one bee). Now any number counts the thing it
# stands in front of (a word the pick keeps, within three words, no joining word between: "12 cows", "3 diamond swords",
# never "a sword that does 10 damage"), and is FIT to the slider as the dialog would (the nearest step at or below it,
# at most what this thing is given at once). A number it had to move is a note ("Closest it has: 5 (for 7)"), so the
# page is never sure on it. Java: Apprentice.withNumber.
NUMBER_WORDS = {"one": 1, "two": 2, "three": 3, "four": 4, "five": 5, "six": 6, "seven": 7, "eight": 8, "nine": 9,
                "ten": 10, "eleven": 11, "twelve": 12, "thirteen": 13, "fourteen": 14, "fifteen": 15, "sixteen": 16,
                "seventeen": 17, "eighteen": 18, "nineteen": 19, "twenty": 20, "thirty": 30, "forty": 40, "fifty": 50,
                "sixty": 60, "seventy": 70, "eighty": 80, "ninety": 90, "hundred": 100, "dozen": 12}
TENS = {"twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"}
COUNT_SLOTS = ("count", "amount")


def _unnumber(t):
    """A run-together number ("thirtyone", "fortyeight") as its two words; any other word as itself."""
    for tens in TENS:
        if t.startswith(tens) and t[len(tens):] in NUMBER_WORDS and NUMBER_WORDS[t[len(tens):]] < 10:
            return [tens, t[len(tens):]]
    return [t]


def isnum(t):
    """A number, in digits or words: never a meaningful word of its own (it counts something)."""
    return t.isdigit() or t in NUMBER_WORDS


def _numbers(toks):
    """[(start, end, value)] for every number in the words ("twenty four" is one number)."""
    out, i = [], 0
    while i < len(toks):
        t = toks[i]
        if t.isdigit():
            out.append((i, i + 1, int(t)))
        elif t in TENS and i + 1 < len(toks) and toks[i + 1] in NUMBER_WORDS and NUMBER_WORDS[toks[i + 1]] < 10:
            out.append((i, i + 2, NUMBER_WORDS[t] + NUMBER_WORDS[toks[i + 1]]))
            i += 1
        elif t in NUMBER_WORDS:
            out.append((i, i + 1, NUMBER_WORDS[t]))
        i += 1
    return out


def _kept(tree, text, got, pick):
    """The token indexes a pick keeps: its kind word and its picks' words, or the words that named a found thing."""
    toks = got["toks"]
    if is_found(tree, pick):
        f = found(tree, text, got, want=pick["picks"]["from"][0])
        return set(f[1]) if f else set()
    kept = set()
    for a, b, st, ref in _phrases(index_for(tree), toks):
        if ref[0] == "kind" and ref[1] == pick["kind"]:
            kept |= set(range(a, b))
        elif ref[0] == "slot" and _keeps(tree, pick, ref):
            kept |= set(range(a, b))
    return kept


# : "like 1000", "about 20": a number said after the thing still counts it
ABOUT = {"like", "about", "around", "maybe", "least", "roughly", "nearly"}
# : a plural with no number is a handful, not one; "a", "one", "my" before the noun is one
HANDFUL = {"count": 3, "amount": 16}
ONE_WORDS = {"a", "an", "one", "my", "this", "that", "single", "another"}
MANY_WORDS = {"lots", "lot", "loads", "tons", "heaps", "pile", "zillion", "bunch", "bunches", "group", "groups"}
MOST_WORDS = {"army", "herd", "swarm", "flock", "horde", "crowd"}


def _vague(tree, toks):
    """The words of how many with no number ("lots", "an army") that no other phrase reads: "lots of legs" is legs."""
    out = set()
    for i, t in enumerate(toks):
        if t not in MANY_WORDS | MOST_WORDS:
            continue
        if any(a <= i < b and ref[0] == "slot" and ref[3] not in COUNT_SLOTS
               and any(toks[j] not in STOP and toks[j] not in MANY_WORDS | MOST_WORDS for j in range(a, b))
               for a, b, st, ref in _phrases(index_for(tree), toks)):
            continue
        out.add(t)
    return out


def _count_slot(tree, pick):
    """The slot that says how many of this pick, or None."""
    for s in (tree.form(pick["kind"], pick["form"]) or {"slots": []})["slots"]:
        if s["id"] in COUNT_SLOTS and s["steps"]:
            return s["id"]
    return None


def _plural_named(tree, text, got, pick):
    """Did he name this pick's thing in the plural ("cookies", "wolves"), with no "a"/"one" before it?"""
    toks = got["toks"]
    fid = (pick["picks"].get("from") or [""])[0]
    e = tree.entry(pick["kind"], pick["form"], "from", fid) if fid else None
    if not e:
        return False
    own = {w for p in [e.get("label", "")] + [x for x in e.get("words", []) if ">" not in x] for w in words_of(p)}
    for i in sorted(_kept(tree, text, got, pick)):
        t = toks[i]
        s = stem(t)
        if s != t and s in own and (i == 0 or toks[i - 1] not in ONE_WORDS):
            return True
    return False


def _counted(tree, text, got, pick):
    """(slot, start, end, value) of the number that counts this pick, or None."""
    slots = [s for s in (tree.form(pick["kind"], pick["form"]) or {"slots": []})["slots"]
             if s["id"] in COUNT_SLOTS and s["steps"]]
    if not slots:
        return None
    toks = got["toks"]
    kept = _kept(tree, text, got, pick)
    for a, b, n in _numbers(toks):
        mine = kept - set(range(a, b))
        for k in range(b, min(b + 3, len(toks))):
            if toks[k] in CONNECT:
                break
            if k in mine:
                return slots[0]["id"], a, b, n
    for a, b, n in _numbers(toks):   # : "lots of tnt like 1000"
        if a > 0 and toks[a - 1] in ABOUT and any(k < a for k in kept):
            return slots[0]["id"], a, b, n
    return None


def _fit(tree, pick, slot, n):
    """The slider value the dialog would set for `n`: the nearest step at or below it, at most this thing's most."""
    steps = sorted(int(e["id"]) for e in tree.slot(pick["kind"], pick["form"], slot)["entries"] if e["id"].isdigit())
    if slot == "amount":
        e = tree.entry(pick["kind"], pick["form"], "from", (pick["picks"].get("from") or [""])[0]) or {}
        most = int(e.get("facts", {}).get("most", "1"))
        steps = [v for v in steps if v <= most]
    elif slot == "count":   # : the world's spawn rules for this make's creatures (bees: 25)
        most = A.count_most(tree, pick)
        steps = sorted(set([v for v in steps if v <= most] + ([most] if steps and most < max(steps) else [])))
    if not steps:
        return None
    below = [v for v in steps if v <= n]
    return str(max(below) if below else min(steps))


def with_number(tree, text, got, page):
    """Each tile with the number that counts it, fitted; a tile that already names how many is left alone."""
    offers = []
    for pick in page["offers"]:
        c = _counted(tree, text, got, pick)
        slot = _count_slot(tree, pick)
        if c and not pick["picks"].get(c[0]):
            v = _fit(tree, pick, c[0], c[3])
            if v is not None:
                pick = {"kind": pick["kind"], "form": pick["form"], "picks": dict(pick["picks"], **{c[0]: [v]})}
        elif slot == "count" and pick["picks"].get(slot) and pick["picks"][slot][0].isdigit():
            # : a count read from his words ("an army") is never past this world's most for this make
            v = _fit(tree, pick, slot, int(pick["picks"][slot][0]))
            if v is not None and v != pick["picks"][slot][0]:
                pick = {"kind": pick["kind"], "form": pick["form"], "picks": dict(pick["picks"], **{slot: [v]})}
        elif slot and not c and not pick["picks"].get(slot) and _vague(tree, got["toks"]):
            # : "lots of cookies" is a stack; "lots of bees" ten; "an army" as many as may be
            v = _fit(tree, pick, slot, 1000 if slot == "amount" or MOST_WORDS & _vague(tree, got["toks"]) else 10)
            if v is not None:
                pick = {"kind": pick["kind"], "form": pick["form"], "picks": dict(pick["picks"], **{slot: [v]})}
        elif slot and not c and not pick["picks"].get(slot) and _plural_named(tree, text, got, pick):
            v = _fit(tree, pick, slot, HANDFUL[slot])   # : "cookies" is a handful
            if v is not None:
                pick = {"kind": pick["kind"], "form": pick["form"], "picks": dict(pick["picks"], **{slot: [v]})}
        offers.append(pick)
    out = dict(page)
    # The colour rule and the ride/wear rule may drop, add or reorder tiles: each tile keeps what the layer supplied.
    pairs = _for_him(got["toks"], with_colours(tree, got["toks"], list(zip(offers, range(len(offers))))))
    out["offers"] = [o for o, _ in pairs]
    if "layer" in page:
        out["layer"] = [page["layer"][i] for _, i in pairs]
    return out


# . Java: wishbuilder/Colours and Apprentice.withColours / colourSaid.
_SAID_CACHE = {}


def colours_said(tree, toks, kind):
    """(solid colours named, in order; the theme named or None) for this KIND of thing, from the phrases the matcher
    READ (so a misspelt colour counts as the matcher counts it). A colour word inside a longer or equal phrase of
    another of this kind's slots is that slot's ("white wool" is what it turns into, "on white" a background).
    A longer colour name wins over one inside it ("light blue"). The theme: the longest scheme phrase that is not
    only colours ("red and orange") and not a mood ("fluffy"). Java: Apprentice.colourSaid + Colours.said."""
    key = (id(tree), tuple(toks), kind)
    if key in _SAID_CACHE:
        return _SAID_CACHE[key]
    c = tree.data.get("colours") or {}
    solids = set(c.get("words") or {})
    colour_stems = {stem(x) for ws in (c.get("words") or {}).values() for w in ws for x in w.split()}
    colour_stems |= {stem(x) for x in (c.get("joins") or [])} | set(c.get("joins") or [])
    moods = {stem(m) for m in (c.get("moods") or [])}
    sch, other = set(), []
    for a, b, st, ref in _phrases(index_for(tree), toks):
        if ref[0] != "slot" or ref[1] != kind:
            continue
        if ref[3] == "scheme":
            sch.add((a, b, ref[4], tuple(st)))
        else:
            other.append((a, b))
    kept = [h for h in sch if not any(oa <= h[0] and h[1] <= ob and ob - oa >= h[1] - h[0] for oa, ob in other)]
    named, end = [], -1
    for a, b, eid, st in sorted((h for h in kept if h[2] in solids), key=lambda h: (h[0], -h[1], h[2])):
        if a < end:
            continue
        named.append(eid)
        end = b
    theme, best = None, None
    for a, b, eid, st in kept:
        if eid in solids or set(st) <= colour_stems or (len(st) == 1 and st[0] in moods):
            continue
        rank = (-len(" ".join(st)), a, eid)
        if best is None or rank < best:
            theme, best = eid, rank
    _SAID_CACHE[key] = (named, theme)
    return named, theme


def _solid(tree, sid):
    """Java: Schemes.solid — a solid colour or Gold."""
    return sid in ((tree.data.get("colours") or {}).get("words") or {})


def colours_closest_all(tree, named):
    """The three-tone schemes tied closest to two or more named colours, best first. Java: Colours.closestAll."""
    want = list(dict.fromkeys(named))
    out, best_n = [], 1
    for sid, hues in ((tree.data.get("colours") or {}).get("hues") or {}).items():
        n = sum(1 for h in want if h in hues)
        if n > best_n:
            out, best_n = [], n
        if n == best_n:
            out.append(sid)
    return out


def building_lead(tree, kind, toks):
    """A building with one colour word and no "all": the three-tone lead it takes, or None."""
    c = tree.data.get("colours") or {}
    if kind != "building" or set(toks) & set(c.get("allOver") or []):
        return None
    named, _ = colours_said(tree, toks, kind)
    return (c.get("lead") or {}).get(named[0]) if len(set(named)) == 1 else None


def colour_scheme(tree, toks, kind, scheme):
    """One tile's scheme under the owner's colour rule. Java: Apprentice.colourScheme."""
    if not scheme:
        return scheme
    named, theme = colours_said(tree, toks, kind)
    if theme and _solid(tree, scheme):
        return theme
    if not theme and len(set(named)) == 1 and kind != "building" and not _solid(tree, scheme):
        return named[0]                          # one colour, and a mood word chose a scheme ("fluffy white bunny")
    closest = colours_closest_all(tree, named) if len(set(named)) >= 2 else []
    return scheme if not closest or scheme in closest else closest[0]


def with_colours(tree, toks, pairs):
    """[(tile, where it came from)] under the owner's colour rule. Java: Apprentice.withColours."""
    out = []
    for o, src in pairs:
        if not o["picks"].get("scheme"):
            out.append((o, src))
            continue
        named, theme = colours_said(tree, toks, o["kind"])
        closest = colours_closest_all(tree, named) if len(set(named)) >= 2 else []
        now = colour_scheme(tree, toks, o["kind"], o["picks"]["scheme"][0])
        if now != o["picks"]["scheme"][0] or closest or theme:
            out.append((o if now == o["picks"]["scheme"][0] else
                        {"kind": o["kind"], "form": o["form"], "picks": dict(o["picks"], scheme=[now])}, src))
            continue
        lead = building_lead(tree, o["kind"], toks)
        if lead and named[0] == o["picks"]["scheme"][0]:
            out.append(({"kind": o["kind"], "form": o["form"], "picks": dict(o["picks"], scheme=[lead])}, src))
            out.append((o, src))                      # the solid, one press away
        else:
            out.append((o, src))
    seen, kept = [], []
    for p, src in out:
        if p not in seen:
            seen.append(p)
            kept.append((p, src))
    return kept[:5]


# : what he means to do with it. Java: Apprentice.forHim / unsure.
RIDE_WORDS = {"ride", "rides", "riding", "drive", "drives", "driving"}
WEAR_WORDS = {"wear", "ware", "wears", "wearing", "worn"}
RIDDEN_LOOKS = {"skateboard", "hoverboard", "scooter", "jetpack", "bike", "bicycle", "race_car", "car", "airplane",
                "helicopter", "boat", "rocket", "spaceship", "train", "sled", "surfboard", "toy_car", "ufo"}
WEARABLE = {"stock:helmet", "stock:chestplate", "stock:leggings", "stock:boots"}
JUST_FOR_FUN = {"", "itempower:show"}


def _me_subject(toks):
    """"a picture of me as a pirate", "me as a knight": he is the subject, never a Person body."""
    return any(toks[i] == "me" and (i > 0 and toks[i - 1] == "of" or i + 1 < len(toks) and toks[i + 1] == "as")
               for i in range(len(toks)))


def _for_him(toks, pairs):
    """No Person body for a wish about HIM; a wearable look first when he says he will wear it. [(tile, from)]."""
    if _me_subject(toks):
        pairs = [(o, i) for o, i in pairs if (o["picks"].get("from") or [""])[0] != "bodies/person"]
    if set(toks) & WEAR_WORDS:
        worn = [p for p in pairs if p[0]["kind"] == "item" and (p[0]["picks"].get("shape") or [""])[0] in WEARABLE]
        pairs = worn[:1] + [p for p in pairs if not worn or p is not worn[0]]
    return pairs


def _unsure(toks, pick, tree=None):
    """A page is never sure on a thing he means to ride or wear that the tile cannot be ridden or worn, nor on one
    colour for a building."""
    if tree is not None and building_lead(tree, pick["kind"], toks):
        return True
    words = set(toks)
    item = pick["kind"] == "item"
    if item and words & RIDE_WORDS:
        return True
    look = (pick["picks"].get("itemlook") or [""])[0].split(":", 1)[-1]
    if item and look in RIDDEN_LOOKS and (pick["picks"].get("power") or [""])[0] in JUST_FOR_FUN:
        return True
    if words & WEAR_WORDS and not (item and (pick["picks"].get("shape") or [""])[0] in WEARABLE):
        return True
    return False


def _number_note(tree, text, pick):
    """[[the number as typed, what the tile makes it]] when the tile does not make the number he typed."""
    got = _keywords(tree, text)
    c = _counted(tree, text, got, pick)
    if not c:
        return []
    slot, a, b, n = c
    have = (pick["picks"].get(slot) or [None])[0]
    if have is None:
        e = tree.entry(pick["kind"], pick["form"], "from", (pick["picks"].get("from") or [""])[0]) or {}
        have = e.get("facts", {}).get("usual", "1") if slot == "amount" else "1"
    return [] if int(have) == n else [[" ".join(got["toks"][a:b]), str(have)]]


def is_found(tree, pick):
    """Is this pick's from a found entry (an installed thing, not a menu pick)?"""
    v = (pick["picks"].get("from") or [""])[0]
    return (pick["kind"], pick["form"], "from") in A.FOUND and A.found_entry(pick["kind"], pick["form"], "from", v) is not None \
        and not any(e["id"] == v for e in tree.slot(pick["kind"], pick["form"], "from")["entries"])


def _uses(pick, found_id):
    """Does this tile name the found thing ("mob:<id>" or "item:<id>") in one of its slots, as an event's creature or a
    rule's mob? Java: Apprentice.uses."""
    cid = found_id.split(":", 1)[1]
    return any(v in ("what:" + cid, "mob:" + cid) for vals in pick["picks"].values() for v in vals) \
        and found_id not in (pick["picks"].get("from") or [])


def _other_pick(fid):
    if fid.startswith("mob:"):
        return {"kind": "creature", "form": "animal", "picks": {"from": [fid]}}
    return {"kind": "supplies", "form": "ready", "picks": {"from": [fid]}}


def with_found(tree, text, got, page):
    """The page with the found thing in it: first when it keeps more words than the top tile keeps exactly."""
    f = found(tree, text, got)
    if f is None:
        return page
    pick, kept, _said = f
    toks = got["toks"]
    content = [i for i, t in enumerate(toks) if t not in STOP and not isnum(t)]
    m = sum(1 for i in content if i in kept)
    k, same = 0, False
    if got["offers"]:
        n = notes(tree, text, got["offers"][0]["pick"])
        lost = set(n["cant"]) | {w for w, _ in n["near"] for w in w.split()}
        tree_kept = {i for i in content if toks[i] not in lost}
        k = len(tree_kept)
        # A tie where both read exactly the same words: the real thing is the literal reading ("64 golden apples" is
        # golden apples, not a rule that a cow drops one).
        same = m == k and {i for i in content if i in kept} == tree_kept
        # ...unless the top tile IS the Builder's own one of that name ("a wolf": the Builder's Wolf, then the real one).
        top = got["offers"][0]["pick"]
        fid = (top["picks"].get("from") or [""])[0]
        own = tree.entry(top["kind"], top["form"], "from", fid) if fid and tree.slot(top["kind"], top["form"], "from") else None
        fid = pick["picks"]["from"][0]
        real = A.content_entries().get(("MOB" if fid.startswith("mob:") else "ITEM", fid.split(":", 1)[1]))
        if same and own and real and own["label"].lower() == real.lower():
            same = False
        # #377: ...and a top tile that already USES the found thing ("rain star crawlers" is the event that drops them,
        # "when a naga dies" the rule about one) keeps first place: the found tile is the bare thing, a later reading.
        if _uses(top, fid):
            m, same = -1, False

    others = [_other_pick(o) for o in pick.get("_others", [])]
    pick = {k_: v for k_, v in pick.items() if k_ != "_others"}
    drop = {A.pick_key(A.filled(tree, o)) for o in [pick] + others}
    layer = page.get("layer") or [[] for _ in page["offers"]]
    rest = [(o, l) for o, l in zip(page["offers"], layer) if A.pick_key(A.filled(tree, o)) not in drop]
    if not page["offers"] or m > k or same:
        left = [toks[i] for i in content if i not in kept]
        tiles = [(pick, [])] + [(o, []) for o in others] + rest
        out = {"offers": [o for o, _ in tiles][:5], "reach": "part" if left else "in", "unmatched": left,
               "found_first": True}
        if "layer" in page:
            out["layer"] = [l for _, l in tiles][:5]
        return out
    if len(rest) < 5 and len(rest) == len(page["offers"]):
        tiles = rest + [(pick, [])] + [(o, []) for o in others]
        out = dict(page)
        out["offers"] = [o for o, _ in tiles][:5]
        if "layer" in page:
            out["layer"] = [l for _, l in tiles][:5]
        return out
    return page
