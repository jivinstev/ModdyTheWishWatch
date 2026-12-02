"""apprentice_typos.py — the ways a child really mistypes a wish, as deterministic rewrites (the typo suite; docs/APPRENTICE_REFRESH.md).

The misspelt twin (apprentice_lib.misspell) respells a wish's one or two LONGEST words, five letters or more, once
each. That is the one kind of typo the matcher was already good at, so the gate read ~91% on it while a child's
'cta', 'caaat', 'taht', 'kastle', 'soupgiant' or 'crys tals' lost the right make most of the time. This module
writes one variant per KIND of typo, so each kind has its own number and its own floor
(tools/apprentice-typos.py, corpus/apprentice/typos/).

Every kind is taken from what play-tests showed (2026-07..11): stretched
letters ('awesoome', 'plesssss...se', 'meeeeee'), merged words ('modifythe'), words spelt as heard ('facktery',
'choclet', 'etsept', 'tangk', 'roket', 'somthing', 'humen'), and short words. Nothing here reads the Builder's tree:
a variant depends only on the wish's TEXT and the kind (seeded by a stable hash of them, never an id, a row's place
or a global random), so it never moves when the tree does.

    variants(text, pool=None) -> {kind: misspelt text}      # a kind that does not apply to this wish is absent
"""
import hashlib
import os
import re

KINDS = ("joiner", "short", "long", "sound", "two_edits", "first_letter", "stretch", "merge", "split", "real_word")

# What each kind is, in a phrase, for reports.
ABOUT = {
    "joiner": "a joining or filler word mistyped (taht, adn, wiht, teh)",
    "short": "a 3-4 letter word mistyped (cta, rde, catt)",
    "long": "one edit to a 5+ letter word (the old misspelt twin's kind)",
    "sound": "a word spelt as it sounds (facktery, roket, humen)",
    "two_edits": "two slips in one 5-8 letter word (wnigs -> wniggs)",
    "first_letter": "the first sound spelt another way (kastle, jiant, sircle)",
    "stretch": "letters held down (caaat, biiig, pleaseee)",
    "merge": "two words run together (soupgiant, modifythe)",
    "split": "one word broken in two (crys tals, drag on)",
    "real_word": "a slip that makes another real word (soup -> soap)",
}

ARTICLES = {"a", "an", "the"}
FILLER = ("with", "that", "and", "but", "which", "plus", "also", "from", "make", "made", "have", "like", "when", "the",
          "this", "can", "they", "has", "its", "for")
VOWELS = "aeiou"

_REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
_EN = None


def english():
    """Real English words of 3 to 12 letters (the matcher's own list): a variant that IS one is a real-word slip."""
    global _EN
    if _EN is None:
        with open(os.path.join(_REPO, "src", "main", "resources", "apprentice", "english-words.txt")) as f:
            _EN = frozenset(line.strip() for line in f if line.strip())
    return _EN


_HELD = None


def _held_out():
    """The held-out nouns run together ('cloud sheep' -> 'cloudsheep'): a typo must never write one into a corpus file
    (a maintainer's sweep reads corpus/ for every spelling of them). Kept private, next to $APPRENTICE_DATA; none in a
    public checkout."""
    global _HELD
    if _HELD is None:
        import json
        out = set()
        data = os.environ.get("APPRENTICE_DATA") or os.path.join(_REPO, "corpus", "apprentice")
        d = os.path.join(os.path.dirname(data), "holdout")
        for name in sorted(os.listdir(d)) if os.path.isdir(d) else []:
            if name.endswith(".jsonl"):
                with open(os.path.join(d, name)) as f:
                    out.update(json.loads(line)["noun"].lower().replace(" ", "") for line in f if line.strip())
        _HELD = frozenset(out)
    return _HELD


def _seed(*parts):
    return int(hashlib.sha1(":".join(parts).encode()).hexdigest(), 16)


def _pick(options, seed):
    options = sorted(dict.fromkeys(o for o in options if o))
    return options[seed % len(options)] if options else None


def _filler_words():
    import apprentice_match as M     # the matcher's own filler list, so "content" means what the matcher means
    return M.STOP | M.CONNECT | ARTICLES


def _not_a_word(w, original):
    return w != original and w not in english() and w not in _filler_words() and len(w) >= 2


def _edits(w, first=True):
    """Keyboard slips: a swapped pair, a dropped letter, a doubled letter."""
    out = []
    start = 0 if first else 1
    for i in range(start, len(w) - 1):
        out.append(w[:i] + w[i + 1] + w[i] + w[i + 2:])
    for i in range(max(1, start), len(w)):
        out.append(w[:i] + w[i + 1:])
    for i in range(1, len(w)):
        if w[i] not in VOWELS:
            out.append(w[:i + 1] + w[i] + w[i + 1:])
    return out


# Sounds a child writes as heard. Each is (pattern, replacement); applied at the first place it fits.
_HEARD = [("ph", "f"), ("ck", "k"), ("ct", "ckt"), ("qu", "kw"), ("x", "ks"), ("ight", "ite"), ("tion", "shun"),
          ("ou", "ow"), ("ee", "ea"), ("ea", "ee"), ("er", "ur"), ("or", "er"), ("ur", "er"), ("le", "el"),
          ("ture", "cher"), ("ce", "se"), ("ci", "si"), ("igh", "i"), ("oo", "u"), ("a", "e"), ("nk", "ngk"),
          ("ould", "ud"), ("ey", "y"), ("ie", "y")]


def _heard(w, seed):
    options = []
    for a, b in _HEARD:
        i = w.find(a, 1)
        if i > 0:
            options.append(w[:i] + b + w[i + len(a):])
    if w.endswith("e") and len(w) > 4:
        options.append(w[:-1])                                   # a silent e left off
    for i in range(1, len(w) - 1):
        if w[i] == w[i + 1]:
            options.append(w[:i] + w[i + 1:])                    # a double written once
    for i in range(1, len(w) - 1):
        if w[i] in VOWELS and w[i - 1] not in VOWELS and w[i + 1] not in VOWELS \
                and any(c in VOWELS for c in w[:i] + w[i + 1:]):
            options.append(w[:i] + w[i + 1:])                    # an unstressed vowel dropped (somthing), never the only one
    return _pick(options, seed)


_FIRST = [("ph", "f"), ("wh", "w"), ("kn", "n"), ("wr", "r"), ("ca", "ka"), ("co", "ko"), ("cu", "ku"), ("cr", "kr"),
          ("cl", "kl"), ("ka", "ca"), ("ko", "co"), ("ce", "se"), ("ci", "si"), ("cy", "sy"), ("ge", "je"), ("gi", "ji"),
          ("ch", "sh")]


def word_variant(kind, w, seed):
    """One misspelling of one word, or None when this kind does not fit the word."""
    if kind == "joiner":
        return _pick([e for e in _edits(w) if _not_a_word(e, w)], seed) if w in FILLER else None
    if kind == "short":
        if not 3 <= len(w) <= 4:
            return None
        vowel_swaps = [w[:i] + v + w[i + 1:] for i in range(1, len(w)) if w[i] in VOWELS for v in VOWELS if v != w[i]]
        return _pick([e for e in _edits(w, first=False) + vowel_swaps if _not_a_word(e, w)], seed)
    if kind == "long":
        if len(w) < 5:
            return None
        import apprentice_lib as A
        v = A._misspell_word(w, seed)
        return v if _not_a_word(v, w) else None
    if kind == "sound":
        if len(w) < 4:
            return None
        once = _heard(w, seed)
        if once is None:
            return None
        twice = _heard(once, seed >> 16) if seed % 2 else None      # half the time two sounds, as 'facktery'
        v = twice if twice and _not_a_word(twice, w) else once
        return v if _not_a_word(v, w) else None
    if kind == "two_edits":
        if not 5 <= len(w) <= 8:
            return None
        one = _pick([e for e in _edits(w, first=False) if e != w], seed)
        two = _pick([e for e in _edits(one, first=False) if e not in (w, one)], seed >> 20) if one else None
        return two if two and _not_a_word(two, w) and len(two) >= 4 else None
    if kind == "first_letter":
        return _pick([b + w[len(a):] for a, b in _FIRST if w.startswith(a) and len(w) >= 3
                      and _not_a_word(b + w[len(a):], w)], seed)
    if kind == "stretch":
        spots = [i for i, c in enumerate(w) if c in VOWELS] + [len(w) - 1]
        i = spots[seed % len(spots)]
        n = 3 + (seed >> 8) % 4                                   # three to six of the letter
        return w[:i] + w[i] * n + w[i + 1:]
    if kind == "split":
        if len(w) < 6:
            return None
        i = 3 + seed % (len(w) - 5)
        return w[:i] + " " + w[i:]
    if kind == "real_word":
        if len(w) < 3:
            return None
        options = [e for e in _edits(w) + [w[:i] + c + w[i + 1:] for i in range(len(w)) for c in "abcdefghijklmnopqrstuvwxyz"]
                   if e != w and e in english() and not (e.startswith(w) or w.startswith(e)) and e[:-1] != w[:-1] + "s"]
        return _pick(options, seed)
    raise ValueError(kind)


def variants(text, pool=None):
    """{kind: the wish with ONE typo of that kind}. The word is chosen from the wish's content words (never a filler
    word, except for `joiner`), deterministically from the wish's text and the kind, so the same wish always has the
    same variants, whatever its id or its place.
    `pool` narrows the choice to words that matter (a sensitivity case's base and added phrase): a typo in a word the
    answer does not hang on measures nothing."""
    low = text.lower()
    key = low
    words = re.findall(r"[a-z]+", low)
    fill = _filler_words()
    content = [w for w in dict.fromkeys(words) if w not in fill and w.isalpha() and len(w) >= 3
               and (pool is None or w in pool)]
    out = {}
    for kind in KINDS:
        s = _seed("typo", kind, key)
        if kind == "merge":
            pairs = [i for i in range(len(words) - 1) if (words[i] in content or words[i + 1] in content)
                     and words[i] + words[i + 1] not in _held_out()]
            if pairs:
                i = pairs[s % len(pairs)]
                a, b = words[i], words[i + 1]
                v = re.sub(r"\b" + a + r"\s+" + b + r"\b", a + b, low, count=1)
                if v != low:
                    out[kind] = v
            continue
        pool = [w for w in dict.fromkeys(words) if w in FILLER] if kind == "joiner" else content
        order = sorted(pool, key=lambda w: _seed(kind, key, w))
        for w in order:
            v = word_variant(kind, w, _seed("word", kind, key, w))
            if v and v != w:
                out[kind] = re.sub(r"\b" + re.escape(w) + r"\b", v, low, count=1)
                break
    return out
