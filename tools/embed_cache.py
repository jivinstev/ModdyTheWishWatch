#!/usr/bin/env python3
"""embed_cache.py — sentence embeddings, paid for ONCE per sentence.

Every tuning loop that embeds text (the Apprentice's trained layer today: tools/apprentice-layer.py) asks this cache
first. It is content-addressed: the key is the model's sha256 and the exact text, so a new model never reads an old
model's vectors, and the same sentence is never embedded twice on one machine. It lives under build/ (ignored by git,
gone with the container), so a fresh container pays once and every refresh after that only for new sentences.

    from embed_cache import EmbedCache
    cache = EmbedCache(model_sha256, dim)            # build/embed-cache/<model sha>.sqlite
    vecs = cache.get(texts)                          # {text: float32 vector} for the ones it has
    cache.put({text: vector, ...})                   # after embedding the rest
    print(cache.report())                            # "embed cache: 107,381 asked, 107,000 hit (99.6%)"

    embed_cache.py stats [MODEL_SHA]                 # what is cached, per model
"""
import hashlib
import os
import sqlite3
import sys

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
HOME = os.environ.get("MODDY_EMBED_CACHE", os.path.join(REPO, "build", "embed-cache"))


class EmbedCache:
    def __init__(self, model_sha256, dim, home=HOME):
        import numpy as np
        self.np = np
        self.dim = dim
        os.makedirs(home, exist_ok=True)
        self.path = os.path.join(home, f"{model_sha256[:16]}.sqlite")
        self.db = sqlite3.connect(self.path)
        self.db.execute("CREATE TABLE IF NOT EXISTS v (k TEXT PRIMARY KEY, b BLOB)")
        self.asked = self.hit = 0

    @staticmethod
    def _key(text):
        return hashlib.sha1(text.encode("utf-8")).hexdigest()

    def get(self, texts):
        np = self.np
        out, keys = {}, {self._key(t): t for t in dict.fromkeys(texts)}
        self.asked += len(keys)
        items = list(keys.items())
        for i in range(0, len(items), 900):
            chunk = items[i:i + 900]
            q = "SELECT k, b FROM v WHERE k IN (%s)" % ",".join("?" * len(chunk))
            for k, b in self.db.execute(q, [k for k, _ in chunk]):
                v = np.frombuffer(b, dtype="<f4")
                if v.shape[0] == self.dim:
                    out[keys[k]] = v
        self.hit += len(out)
        return out

    def put(self, vectors):
        self.db.executemany("INSERT OR REPLACE INTO v (k, b) VALUES (?, ?)",
                            [(self._key(t), self.np.asarray(v, dtype="<f4").tobytes()) for t, v in vectors.items()])
        self.db.commit()

    def report(self):
        rate = 100.0 * self.hit / self.asked if self.asked else 100.0
        return f"embed cache: {self.asked:,} asked, {self.hit:,} hit ({rate:.1f}%) [{os.path.relpath(self.path, REPO)}]"


def main():
    if len(sys.argv) >= 2 and sys.argv[1] == "stats":
        if not os.path.isdir(HOME):
            print("embed cache: empty")
            return
        for f in sorted(os.listdir(HOME)):
            if f.endswith(".sqlite"):
                n = sqlite3.connect(os.path.join(HOME, f)).execute("SELECT COUNT(*) FROM v").fetchone()[0]
                print(f"{f}: {n:,} sentences, {os.path.getsize(os.path.join(HOME, f)) // 1024 // 1024} MB")
    else:
        print(__doc__)
        sys.exit(2)


if __name__ == "__main__":
    main()
