#!/usr/bin/env python3
"""content_search.py — the ONE search over everything installed, the reference for content/ContentIndex.

    content_search.py search "honny blok" [--kinds ITEM,BLOCK] [--limit 9]   # over the committed snapshot
    content_search.py accept                                                   # build/content-index.json -> the snapshot
    (or ./gradlew refreshContentIndex: a real server writes the snapshot itself; .port/GENERATED.json declares it)
    content_search.py sync build/content-search-java.json                      # Java = this, on the fixed queries

The Magician's find_content, the Builder's 🔍 Find and the Apprentice all rank installed items, blocks and creatures
through content/ContentIndex (Java). This file is its twin, over corpus/apprentice/content-index.json (the live
registry, snapshotted and held equal by ContentIndexGameTest), so the Python Apprentice and the gates can search the
same game. Tiers, best first: NAME, ALL_WORDS, SPELLING, FIRST_WORD; within a tier a mod's thing first, then the
shorter name, then the id.
"""
import json
import os
import re
import shutil
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import apprentice_match as M  # noqa: E402

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SNAPSHOT = os.path.join(REPO, "corpus", "apprentice", "content-index.json")
LIVE = os.path.join(REPO, "build", "content-index.json")
ARTICLES = {"a", "an", "the", "of", "some"}
TIERS = ["NAME", "ALL_WORDS", "SPELLING", "FIRST_WORD"]
# The queries Java and this answer side by side (ContentIndexTest writes Java's answers for them).
SYNC_QUERIES = ["honey block", "honny blok", "zombie", "skeleton", "a cake", "cakes", "diamond", "diamnod",
                "iron blocks", "wither storm", "creeper", "crepeer", "red wool", "glowstone", "glostone",
                "packed ice", "packedice", "sand", "sandd", "golden apple", "a giant", "ender dragon", "cat",
                "butt cheek water", "shiny blue block", "oak log", "torch", "bucket of water", "slime", "boat"]
# : the misspelt names put right (ContentIndex.respelt), answered side by side as "respelt:<query>".
RESPELT_QUERIES = ["prarot", "parrt", "sqid", "skwid", "diamodns", "golden aple", "crepeer", "zombe", "parrot",
                   "carrot", "honny blok", "glostone", "enderman", "skeletn", "witherr storm"]


def stems(text):
    return [M.stem(t) for t in re.split(r"[^a-z0-9]+", text.lower()) if t and t not in ARTICLES]


def path(i):
    return i.split(":", 1)[1] if ":" in i else i


def namespace(i):
    return i.split(":", 1)[0] if ":" in i else "minecraft"


def whole_word(p, w):
    return re.search(r"(?<![a-z0-9])" + re.escape(w) + r"(?![a-z0-9])", p) is not None


class Index:
    def __init__(self, entries, mobs=None, mods=None):
        self.entries = entries
        self.mobs = mobs or {}
        self.mods = mods or {}
        self.words, self.phrases, self.idphrases, self.vocab = [], [], [], set()
        for i, _kind, name in entries:
            idw = stems(path(i))
            w = list(dict.fromkeys(stems(name) + idw + stems(namespace(i))))
            self.words.append(set(w))
            self.phrases.append(" ".join(stems(name)))
            self.idphrases.append(" ".join(idw))
            self.vocab |= set(w)
        self.sounds = {}
        for v in sorted(self.vocab):
            if len(v) >= 5:
                self.sounds.setdefault(M.sound(v, True), []).append(v)
        self.english = M.english()
        self.named = {}                  # phrase -> entry indexes it names exactly (Java: ContentIndex.named)
        self.by_first = {}               # a phrase's first word -> (entry, its words) (Java: ContentIndex.byFirst)
        for n, (p1, p2) in enumerate(zip(self.phrases, self.idphrases)):
            self.named.setdefault(p1, []).append(n)
            self.by_first.setdefault(p1.split(" ")[0], []).append((n, p1.split(" ")))
            if p2 != p1:
                self.named.setdefault(p2, []).append(n)
                self.by_first.setdefault(p2.split(" ")[0], []).append((n, p2.split(" ")))

    def respelt(self, query, kinds=(), limit=6):
        """: the entries a misspelt query NAMES once each word is put right (readings), word for word, and only
        those it does not name as typed. Ranked as the other tiers. Java: ContentIndex.respelt."""
        q = stems(query)
        if not q or limit <= 0:
            return []
        exact = " ".join(q)
        fixed = [self.readings(w) for w in q]
        seen, hits = set(), []
        for first in sorted(fixed[0]):
            for n, words in self.by_first.get(first, []):
                if n in seen or len(words) != len(q) or " ".join(words) == exact:
                    continue
                if all(w in f for w, f in zip(words, fixed)):
                    i, kind, name = self.entries[n]
                    seen.add(n)
                    if not kinds or kind in kinds:
                        hits.append((2, 1 if namespace(i) == "minecraft" else 0, len(name), i, kind, name))
        hits.sort()
        return [{"id": h[3], "kind": h[4], "name": h[5], "tier": TIERS[h[0]]} for h in hits[:limit]]

    def named_hits(self, query, kinds=(), limit=6):
        """search()'s Tier NAME hits among its best `limit`, by a lookup (NAME ranks first, in the same order)."""
        q = stems(query)
        if not q or limit <= 0:
            return []
        hits = []
        for n in self.named.get(" ".join(q), []):
            i, kind, name = self.entries[n]
            if not kinds or kind in kinds:
                hits.append((0, 1 if namespace(i) == "minecraft" else 0, len(name), i, kind, name))
        hits.sort()
        return [{"id": h[3], "kind": h[4], "name": h[5], "tier": TIERS[h[0]]} for h in hits[:limit]]

    def readings(self, w):
        out = [w]
        if w in self.vocab or len(w) < 4 or w in self.english:
            return set(out)
        limit = 2 if len(w) >= 8 else 1
        for v in self.vocab:
            if abs(len(v) - len(w)) <= limit and v[0] == w[0] and M.distance(w, v, limit) <= limit:
                out.append(v)
        if len(w) >= 5:
            out += self.sounds.get(M.sound(w, True), [])
        return set(out)

    def search(self, query, kinds=(), limit=9):
        q = stems(query)
        if not q or limit <= 0:
            return []
        phrase = " ".join(q)
        raw = [w for w in re.split(r"[^a-z0-9]+", query.lower().strip()) if w and w not in ARTICLES]
        fixed = [self.readings(w) for w in q]
        hits = []
        for n, (i, kind, name) in enumerate(self.entries):
            if kinds and kind not in kinds:
                continue
            w = self.words[n]
            tier = None
            if phrase == self.phrases[n] or phrase == self.idphrases[n]:
                tier = 0
            elif all(s in w for s in q) or contains_all(i.lower(), raw):
                tier = 1
            elif all(any(s in w for s in f) for f in fixed):
                tier = 2
            elif len(raw) > 1 and raw[0] and whole_word(path(i), raw[0]):
                tier = 3
            if tier is not None:
                hits.append((tier, 1 if namespace(i) == "minecraft" else 0, len(name), i, kind, name))
        hits.sort()
        return [{"id": h[3], "kind": h[4], "name": h[5], "tier": TIERS[h[0]]} for h in hits[:limit]]


def contains_all(hay, raw):
    words = [w for w in raw if w and w not in ARTICLES]
    return bool(words) and all(w in hay for w in words)


def load(p=SNAPSHOT):
    with open(p) as f:
        d = json.load(f)
    ix = Index([tuple(e) for e in d["entries"]])
    ix.mobs = {k: tuple(v) for k, v in d.get("mobs", {}).items()}
    ix.mods = dict(d.get("mods", {}))
    return ix


# #399, #400: what the index knows about a creature beyond its name, [egg, boss, hostile, tame] by id (Index.mobs), and
# each namespace's mod display name (Index.mods); the words a child uses for a quality. Java: content/ContentFacts.
QUALITY_WORDS = {
    "boss": "BOSS", "bosses": "BOSS",
    "hostile": "HOSTILE", "monster": "HOSTILE", "monsters": "HOSTILE", "scary": "HOSTILE", "mean": "HOSTILE",
    "evil": "HOSTILE", "enemy": "HOSTILE", "enemies": "HOSTILE",
    "friendly": "FRIENDLY", "nice": "FRIENDLY", "peaceful": "FRIENDLY", "passive": "FRIENDLY", "gentle": "FRIENDLY",
    "pet": "PET", "pets": "PET", "tame": "PET", "tameable": "PET", "tamable": "PET"}
FILLER = {"a", "an", "the", "some", "one", "ones", "from", "of", "in", "mob", "mobs", "creature", "creatures", "thing",
          "things", "that", "is", "which", "i", "can", "keep", "really", "very", "big", "mod", "s"}


def qualities(words):
    """The qualities these words name, or None when they are not quality words alone (filler allowed)."""
    out = set()
    for w in words:
        w = w.lower()
        if w in QUALITY_WORDS:
            out.add(QUALITY_WORDS[w])
        elif w not in FILLER:
            return None
    return out or None


def has_quality(facts, q):
    """facts: [egg, boss, hostile, tame]. A friendly boss is still a boss."""
    if facts is None:
        return False
    _egg, boss, hostile, tame = facts
    return {"BOSS": boss, "HOSTILE": hostile, "FRIENDLY": not hostile, "PET": tame}[q]


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        sys.exit(2)
    cmd = sys.argv[1]
    if cmd == "accept":
        if not os.path.exists(LIVE):
            sys.exit("no build/content-index.json: run ContentIndexGameTest (./tools/gate-b.sh --classes ContentIndexGameTest)")
        shutil.copyfile(LIVE, SNAPSHOT)
        print(f"accepted {sum(1 for _ in json.load(open(SNAPSHOT))['entries'])} entries -> {os.path.relpath(SNAPSHOT, REPO)}")
    elif cmd == "search":
        args = sys.argv[2:]
        kinds = ()
        limit = 9
        if "--kinds" in args:
            kinds = tuple(args[args.index("--kinds") + 1].split(","))
        if "--limit" in args:
            limit = int(args[args.index("--limit") + 1])
        for h in load().search(args[0], kinds, limit):
            print(f"{h['tier']:10} {h['kind']:6} {h['id']:40} {h['name']}")
    elif cmd == "sync":
        java = json.load(open(sys.argv[2]))
        ix = load()
        bad = 0
        for q in SYNC_QUERIES:
            mine = [h["id"] for h in ix.search(q, (), 9)]
            if mine != java.get(q):
                bad += 1
                print(f"DIFFER {q!r}\n  python {mine}\n  java   {java.get(q)}")
        for q in RESPELT_QUERIES:
            mine = [h["id"] for h in ix.respelt(q, (), 9)]
            if mine != java.get("respelt:" + q):
                bad += 1
                print(f"DIFFER respelt {q!r}\n  python {mine}\n  java   {java.get('respelt:' + q)}")
        n = len(SYNC_QUERIES) + len(RESPELT_QUERIES)
        print(f"content sync: Java and the reference agree on {n - bad}/{n} queries")
        sys.exit(1 if bad else 0)
    else:
        sys.exit(f"no command {cmd}")


if __name__ == "__main__":
    main()
