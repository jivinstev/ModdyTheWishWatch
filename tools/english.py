#!/usr/bin/env python3
"""english.py — English plurals both ways: the reference for wishbuilder/English (Java).

    english.py plural "Golden Apple"           # -> Golden Apples
    english.py sync build/english-java.json    # Java = this, over every installed name and every reading

Both read src/main/resources/apprentice/inflections.json. `singular` is what the Apprentice reads a typed plural as
(it runs before the old stem: "potatoes" -> potato, "geese" -> goose, "cookies" -> cookie); `plural` is how a found
thing is said ("16 golden apples", "3 real foxes", "16 dirt").
"""
import json
import os
import sys

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TABLE = os.path.join(REPO, "src", "main", "resources", "apprentice", "inflections.json")
_T = None


def table():
    global _T
    if _T is None:
        with open(TABLE) as f:
            _T = json.load(f)
        _T["_same"] = set(_T["same"])
        _T["_mass"] = set(_T["mass"])
        _T["_already"] = set(_T["already"])
        _T["_breaks"] = set(_T["breaks"])
    return _T


def singular(word):
    """The word a typed (lower-case) plural is read as: the table's irregulars only; the stem does the rest."""
    return table()["reading"].get(word, word)


def plural_word(w):
    t = table()
    if w in t["plural"]:
        return t["plural"][w]
    for k in sorted(t["suffixes"], key=lambda k: (-len(k), k)):   # the longest ending first
        if w.endswith(k):
            return w[:-len(k)] + t["suffixes"][k]
    if len(w) > 1 and w.endswith("y") and w[-2] not in "aeiou":
        return w[:-1] + "ies"
    if w.endswith(("s", "x", "z", "ch", "sh")):
        return w + "es"
    return w + "s"


def plural(name, mob=False):
    """A name said for several: its head word inflected (the word before "of"/"o'", else the last), keeping case."""
    t = table()
    if name in t["names"]:
        return t["names"][name]
    words = name.split(" ")
    head = _head(words)
    w = words[head]
    low = w.lower()
    if low in t["_already"] or low in t["_same"] or (not mob and low in t["_mass"]):
        return name
    p = plural_word(low)
    if w[:1].isupper():
        p = p[:1].upper() + p[1:]
    words[head] = p
    return " ".join(words)


def mass(name):
    """Is this item's head word a material ("dirt", "glass")? Said "16 dirt", and "a block of dirt" for one."""
    words = name.lower().split(" ")
    return words[_head(words)] in table()["_mass"]


def _head(words):
    """The head word: the one before the first "of", "o'", "with" or "on" (not the first word), else the last."""
    for i, w in enumerate(words):
        if i > 0 and w.lower() in table()["_breaks"]:
            return i - 1
    return len(words) - 1


def names():
    with open(os.path.join(REPO, "corpus", "apprentice", "content-index.json")) as f:
        return sorted({(n, k) for _i, k, n in json.load(f)["entries"] if k in ("ITEM", "MOB")})


def answers():
    out = {}
    for n, k in names():
        out[k + "|" + n] = plural(n, k == "MOB")
    for w in sorted(table()["reading"]):
        out["read|" + w] = singular(w)
    return out


def main():
    if len(sys.argv) >= 3 and sys.argv[1] == "plural":
        print(plural(sys.argv[2], "--mob" in sys.argv))
    elif len(sys.argv) >= 3 and sys.argv[1] == "sync":
        java = json.load(open(sys.argv[2]))
        mine = answers()
        bad = [k for k in mine if java.get(k) != mine[k]]
        for k in bad[:20]:
            print(f"DIFFER {k!r}: python {mine[k]!r}  java {java.get(k)!r}")
        print(f"english sync: Java and the reference agree on {len(mine) - len(bad)}/{len(mine)}")
        sys.exit(1 if bad else 0)
    else:
        print(__doc__)
        sys.exit(2)


if __name__ == "__main__":
    main()
