#!/usr/bin/env python3
"""apprentice-layer.py — the Apprentice's TRAINED LAYER: train it, check it, and write the fixtures the
gates hold the Java port to.

The keyword matcher only knows the words somebody listed. The layer reads a clause the keywords left partly unread
("that spits flames") and answers with the Builder pick it most likely means, or "none of ours":

    clause -> a FROZEN sentence model (all-MiniLM-L6-v2, never trained by us) -> 384 numbers
           -> THIS layer: one row of weights per Builder pick, plus "none" (multinomial logistic regression)

    apprentice-layer.py check                      # free: every modifier pick has examples and a class
    apprentice-layer.py examples [--only KEY,…]    # cents: model-written example clauses for picks that lack them
    apprentice-layer.py train   [--model DIR]      # ~3 min: layer.bin + layer.json into src/main/resources/apprentice/
    apprentice-layer.py fixture [--model DIR]      # the layer's answers for every clause the sensitivity corpus asks
    apprentice-layer.py numerics [--model DIR]     # build/apprentice-layer-numerics.json, for the Java numerics test

The model directory (model.onnx, vocab.txt) comes from --model, $MODDY_APPRENTICE_MODEL, or .apprentice-model/
(tools/fetch-apprentice-model.sh). `check` needs neither the model nor scikit-learn; the others need
`pip install onnxruntime scikit-learn numpy`.

A NEW BUILDER PICK: `check` fails by name until it has examples (`examples`), then `train`, `fixture`, and the
apprentice gate. docs/APPRENTICE_REFRESH.md, "The trained layer".
"""
import argparse
import collections
import datetime
import gzip
import hashlib
import importlib.util
import concurrent.futures as cf
import json
import threading
import os
import random
import struct
import sys
import unicodedata

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import apprentice_lib as A  # noqa: E402
import apprentice_match as M  # noqa: E402

REPO = os.path.dirname(HERE)
HOME = os.path.join(A.HOME, "layer")
POS = os.path.join(HOME, "pos.jsonl")
NEG = os.path.join(HOME, "neg.jsonl")
NEG_TEST = os.path.join(HOME, "neg-test.jsonl")          # NEVER trained on: the false-positive yardstick
CAPS = os.path.join(HOME, "caps.json")                   # {pick: examples to train on}, for picks that need more than PER_PICK
FIXTURE = M.FIXTURE
RES = os.path.join(REPO, "src", "main", "resources", "apprentice")
BIN, META = os.path.join(RES, "layer.bin"), os.path.join(RES, "layer.json")
MODEL_NAME = "all-MiniLM-L6-v2"
MODEL_SHA256 = "4f148ba8ae9c2c7fbee4af2b132db8d06c6a6545b47fc83bbb98c3d22b8393e6"
VOCAB_SHA256 = "07eced375cec144d27c900241f3e339478dec958f92fddbc551f295c992038a3"
DIM = 384
MIN_EXAMPLES = 200          # 's learning curve bends between 200 and 300 a pick
PER_PICK = 300
C = 8.0
TAUS = (0.2, 0.3, 0.4, 0.5, 0.6, 0.7)
MAX_FALSE = 0.03            # the threshold is the smallest whose false-positive rate on unseen negatives is at most this
SEED = 7


def sens():
    spec = importlib.util.spec_from_file_location("sens", os.path.join(HERE, "apprentice-sensitivity.py"))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


# The slots the layer never reads: corpus/apprentice/layer/keyword-only.json, the ONE list, each with its reason
# (ApprenticeSlotCoverageTest fails a slot that is neither trained nor listed). The two looks there are due to be
# re-measured (#249).
LAYER_SKIP_SLOTS = set(A.keyword_only())


def modifier_picks(tree):
    """{"<slot>=<entry id>": (slot label, entry label, [kind labels])} for every pick a clause can ADD to a make."""
    s = sens()
    out = {}
    for kind in tree.data["kinds"]:
        for form in kind["forms"]:
            for slot, e in s.modifiers(form, kind["id"]):
                if slot["id"] in LAYER_SKIP_SLOTS:
                    continue
                row = out.setdefault(slot["id"] + "=" + e["id"], (slot["label"], e["label"], []))
                if kind["label"] not in row[2]:
                    row[2].append(kind["label"])
    return out


def read_jsonl(path):
    return [json.loads(line) for line in open(path)] if os.path.exists(path) else []


def held_out():
    """A regex for the held-out nouns, the nouns generality is tested with: no example clause may name one, so the
    layer has never seen them. They are kept private (A.HOLDOUT, next to $APPRENTICE_DATA), so in a checkout without
    them this matches nothing and the maintainers' check, run when a core release comes in, applies it."""
    import glob
    import re
    sp = set()
    for f in glob.glob(os.path.join(A.HOLDOUT, "*.jsonl")):
        for r in read_jsonl(f):
            n = r["noun"].lower().strip()
            sp |= {n, n.replace(" ", "_"), n.replace(" ", "-"), n.replace(" ", "")}
    if not sp:
        return re.compile(r"(?!)")      # an empty alternation would match every clause
    return re.compile(r"(?<![a-z0-9])(" + "|".join(sorted(map(re.escape, sp), key=len, reverse=True)) + r")(?![a-z0-9])")


def test_clauses():
    """Every clause a test set scores on: never an example."""
    out = set()
    for name in ("varied.json", "paraphrases-fresh.json"):
        p = os.path.join(A.HOME, "sensitivity", name)
        if os.path.exists(p):
            d = json.load(open(p))
            for v in d.get("phrases", d).values():
                out.update(v)
    out.update(r["t"] for r in read_jsonl(NEG_TEST))
    return out


SEALED = os.path.join(A.DATA, "sealed")     # a maintainer's spent sealed test sets; none in a public checkout


def sealed_clauses():
    """{archive: clauses} for the SPENT sealed sets under $APPRENTICE_DATA/sealed/ (none in a public checkout). They were
    scored once and are kept as a record. They are model-written test clauses, so no NEW example may be one of them
    (`examples` leaves them out), and `check` fails if the overlap with the training files ever grows past what
    chance had already put there when the set was archived (each archive's overlap.json)."""
    out = {}
    for name in sorted(os.listdir(SEALED)) if os.path.isdir(SEALED) else []:
        d, got = os.path.join(SEALED, name), set()
        if os.path.exists(os.path.join(d, "neg.json.gz")):
            got.update(r["t"] for r in json.load(gzip.open(os.path.join(d, "neg.json.gz"), "rt")))
        if os.path.exists(os.path.join(d, "pos.json.gz")):
            for v in json.load(gzip.open(os.path.join(d, "pos.json.gz"), "rt"))["phrases"].values():
                got.update(v)
        if got:
            out[name] = got
    return out


def sealed_overlap():
    """[(archive, clauses also in the training files, the number allowed)]."""
    train = {r["t"] for r in read_jsonl(POS)} | {r["t"] for r in read_jsonl(NEG)}
    rows = []
    for name, clauses in sealed_clauses().items():
        p = os.path.join(SEALED, name, "overlap.json")
        allowed = json.load(open(p))["allowed"] if os.path.exists(p) else 0
        rows.append((name, len(clauses & train), allowed))
    return rows


# ── the encoder: the same arithmetic as wishbuilder/WordPiece + apprentice/OnnxClauseReader ───────────────────

class WordPiece:
    """BERT's uncased WordPiece, the part a clause needs: lower-case, accents dropped, punctuation split off, then
    the longest vocabulary piece first, "##" for the rest of a word. The Java port is the same code, line for line."""

    def __init__(self, vocab_path):
        self.vocab = {w.rstrip("\n"): i for i, w in enumerate(open(vocab_path, encoding="utf8"))}
        self.unk, self.cls, self.sep = self.vocab["[UNK]"], self.vocab["[CLS]"], self.vocab["[SEP]"]

    def ids(self, text, most=64):
        text = "".join(ch for ch in unicodedata.normalize("NFD", text.lower()) if unicodedata.category(ch) != "Mn")
        words, cur = [], ""
        for ch in text:
            if ch.isspace():
                if cur:
                    words.append(cur)
                cur = ""
            elif not ch.isalnum():
                if cur:
                    words.append(cur)
                words.append(ch)
                cur = ""
            else:
                cur += ch
        if cur:
            words.append(cur)
        out = [self.cls]
        for w in words:
            if len(w) > 100:
                out.append(self.unk)
                continue
            start, pieces = 0, []
            while start < len(w):
                end, piece = len(w), None
                while end > start:
                    sub = ("##" if start else "") + w[start:end]
                    if sub in self.vocab:
                        piece = self.vocab[sub]
                        break
                    end -= 1
                if piece is None:
                    pieces = [self.unk]
                    break
                pieces.append(piece)
                start = end
            out.extend(pieces)
        return out[:most - 1] + [self.sep]


class Encoder:
    def __init__(self, model_dir):
        import numpy as np
        import onnxruntime as ort
        self.np = np
        path = os.path.join(model_dir, "model.onnx")
        sha = hashlib.sha256(open(path, "rb").read()).hexdigest()
        if sha != MODEL_SHA256:
            raise SystemExit(f"{path} is not the model this layer is trained against (sha256 {sha[:12]}…, want {MODEL_SHA256[:12]}…)")
        so = ort.SessionOptions()
        so.intra_op_num_threads = int(os.environ.get("APPRENTICE_THREADS", "4"))
        self.sess = ort.InferenceSession(path, so, providers=["CPUExecutionProvider"])
        self.tok = WordPiece(os.path.join(model_dir, "vocab.txt"))
        self.cache = {}
        # : on disk too, keyed by the model and the sentence, so a refresh embeds only sentences it never saw
        sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
        from embed_cache import EmbedCache
        self.disk = None if os.environ.get("MODDY_EMBED_CACHE") == "off" else EmbedCache(sha, DIM)

    def embed(self, texts):
        np = self.np
        need = [t for t in dict.fromkeys(texts) if t not in self.cache]
        if self.disk is not None and need:
            self.cache.update(self.disk.get(need))
            need = [t for t in need if t not in self.cache]
        need.sort(key=len)
        fresh = {}
        for i in range(0, len(need), 64):
            batch = need[i:i + 64]
            ids = [self.tok.ids(t) for t in batch]
            width = max(len(x) for x in ids)
            arr = np.zeros((len(batch), width), dtype=np.int64)
            mask = np.zeros((len(batch), width), dtype=np.int64)
            for r, x in enumerate(ids):
                arr[r, :len(x)] = x
                mask[r, :len(x)] = 1
            out = self.sess.run(None, {"input_ids": arr, "attention_mask": mask, "token_type_ids": np.zeros_like(arr)})[0]
            m = mask[..., None].astype(np.float32)
            v = (out * m).sum(1) / m.sum(1)
            v /= np.linalg.norm(v, axis=1, keepdims=True)
            for t, x in zip(batch, v):
                self.cache[t] = x.astype(np.float32)
                fresh[t] = self.cache[t]
        if self.disk is not None and fresh:
            self.disk.put(fresh)
        return np.vstack([self.cache[t] for t in texts])

    def report(self):
        return self.disk.report() if self.disk is not None else "embed cache: off"


def model_dir(args):
    d = args.model or os.environ.get("MODDY_APPRENTICE_MODEL") or os.path.join(REPO, ".apprentice-model")
    if not os.path.exists(os.path.join(d, "model.onnx")):
        raise SystemExit(f"no model at {d}/model.onnx. Fetch it: ./tools/fetch-apprentice-model.sh")
    return d


class Layer:
    """layer.bin + layer.json, read the way the game reads them."""

    def __init__(self):
        import numpy as np
        self.np = np
        self.meta = json.load(open(META))
        n = len(self.meta["classes"])
        raw = np.frombuffer(open(BIN, "rb").read(), dtype="<f4")
        assert raw.size == n * DIM + n, "layer.bin does not match layer.json"
        self.w, self.b = raw[:n * DIM].reshape(n, DIM), raw[n * DIM:]

    def read(self, vec, most=M.LAYER_READS):
        np = self.np
        z = self.w @ vec + self.b
        z = z - z.max()
        p = np.exp(z)
        p /= p.sum()
        order = np.argsort(-p, kind="stable")[:most]
        return [(self.meta["classes"][i], float(p[i])) for i in order]


# ── commands ──────────────────────────────────────────────────────────────────────────────────────────────────

STYLES = {
    "plain": "the plainest, most direct wording a child would use, with small variations and common synonyms",
    "slang": "kid slang and sloppy typing: run-ons, missing words, simple spelling mistakes, 'like', 'kinda', 'sooo', but still recognisable",
    "describe": "describing what it LOOKS like or what it DOES instead of naming it",
    "compare": "comparing it to a thing, a place or something from games or cartoons ('like a ...'); never to a real "
               "animal, creature or character unless the detail itself is about one",
}
# What an example clause may not name unless its pick is about it: real animals and creatures. A comparison ("like a
# cheetah") is never what a pick needs, and a creature named in training is one the layer can never be tested on.
ANIMALS = tuple("""alligator ant ape axolotl badger bat bear beaver bee beetle bird bison boar buffalo bull bunny butterfly
camel cat caterpillar cheetah chicken chimp chimpanzee cobra cow coyote crab crane crocodile crow deer dinosaur dog
dolphin donkey dove dragonfly duck eagle eel elephant elk falcon ferret fish flamingo fly fox frog gazelle gecko
giraffe goat goldfish goose gorilla grasshopper hamster hare hawk hedgehog hen heron hippo hippopotamus horse
hummingbird hyena iguana jaguar jellyfish kangaroo koala ladybug lamb leopard lion lizard llama lobster mammoth
meerkat mole monkey moose mosquito moth mouse mule octopus orca ostrich otter owl ox panda panther parrot peacock
pelican penguin pig pigeon pony porcupine possum puppy rabbit raccoon ram rat raven reindeer rhino rhinoceros rooster
salamander scorpion seal shark sheep shrimp skunk sloth slug snail snake sparrow spider squid squirrel stingray swan
tiger toad tortoise turkey turtle walrus wasp weasel whale wolf wolverine worm yak zebra""".split())
_ANIMAL_RE = None


def names_other_animal(clause, about):
    """The animals a clause names that its pick (`about`: its key, label and words, as one text) does not: such a
    clause is dropped as it is written. Plurals count ('like wolves' names a wolf)."""
    import re
    global _ANIMAL_RE
    if _ANIMAL_RE is None:
        _ANIMAL_RE = re.compile(r"(?<![a-z])(" + "|".join(sorted(ANIMALS, key=len, reverse=True)) + r")(?:e?s)?(?![a-z])")
    found = {m.group(1) for m in _ANIMAL_RE.finditer(clause.lower())}
    mine = {m.group(1) for m in _ANIMAL_RE.finditer(about.lower())}
    return sorted(found - mine)
EXAMPLE_MODELS = ("claude-haiku-5-5", "claude-sonnet-5-5")     # never the model that wrote a test set (Opus)


def cmd_examples(args):
    tree = A.load_tree()
    picks = modifier_picks(tree)
    have = collections.Counter(r["key"] for r in read_jsonl(POS))
    todo = [k for k in sorted(picks) if have[k] < MIN_EXAMPLES] if not args.only else args.only.split(",")
    print(f"{len(todo)} pick(s) to write examples for: {todo[:12]}")
    banned, held = test_clauses(), held_out()
    for clauses in sealed_clauses().values():
        banned = banned | clauses                 # a spent sealed set is still a test set: nothing new comes from it
    # : the calls run side by side (--jobs, default 12) and each batch is SAVED as it lands. One at a time and
    # written only at the end, 204 new picks were ~272 calls in a row (~1.5-2 h) that an interruption threw away.
    jobs = []
    for model in EXAMPLE_MODELS:
        for style, how in STYLES.items():
            for i in range(0, len(todo), 6):
                jobs.append((model, style, how, todo[i:i + 6]))
    seen = {(r["key"], r["t"]) for r in read_jsonl(POS)}
    lock = threading.Lock()
    totals = {"rows": 0, "cost": 0.0, "done": 0, "failed": 0}

    def one(job):
        model, style, how, batch = job
        short = {f"k{n:02d}": k for n, k in enumerate(batch)}
        system = ("You write how children aged 6 to 10 add ONE detail to a Minecraft wish they are typing. For each "
                  "detail in the list, write 30 different short clauses a child could append to a wish (such as after "
                  "'a dragon') to ask for exactly that detail and nothing else. Style for ALL of them: " + how + ". "
                  "2 to 9 words each, lower case, no punctuation, all 30 different from each other. Answer with ONE "
                  "JSON object {\"<key>\": [30 strings], ...} using the keys exactly as given.")
        lines = [f"{sk} :: the builder asks \"{picks[k][0]}\"; the pick is \"{picks[k][1]}\"; offered for "
                 f"{', '.join(picks[k][2])}" for sk, k in short.items()]
        text, usd = A.ask(model, system, "\n".join(lines), timeout=900)
        rows = []
        for sk, v in A.json_block(text).items():
            for t in v:
                t = str(t).lower().strip()
                about = " ".join([short.get(sk, ""), picks[short[sk]][1], " ".join(picks[short[sk]][2])]) if sk in short else ""
                if sk in short and t and t not in banned and not held.search(t) and not names_other_animal(t, about):
                    rows.append({"key": short[sk], "t": t, "m": model, "s": style})
        return rows, usd

    with cf.ThreadPoolExecutor(max_workers=max(1, args.jobs)) as pool:
        futures = {pool.submit(one, j): j for j in jobs}
        for fut in cf.as_completed(futures):
            try:
                rows, usd = fut.result()
            except Exception as e:                # one failed batch is re-asked by the next run (its picks stay short)
                with lock:
                    totals["failed"] += 1
                print(f"  a batch failed ({futures[fut][0]}, {futures[fut][1]}): {str(e)[:200]}", flush=True)
                continue
            with lock:
                with open(POS, "a") as f:
                    for r in rows:
                        if (r["key"], r["t"]) not in seen:
                            seen.add((r["key"], r["t"]))
                            f.write(json.dumps(r, ensure_ascii=False, sort_keys=True) + "\n")
                            totals["rows"] += 1
                totals["cost"] += usd
                totals["done"] += 1
                if totals["done"] % 20 == 0 or totals["done"] == len(jobs):
                    print(f"  {totals['done']}/{len(jobs)} batches, {totals['rows']} clause(s), ${totals['cost']:.2f}", flush=True)
    print(f"wrote {totals['rows']} clause(s), ${totals['cost']:.2f}"
          + (f"; {totals['failed']} batch(es) failed — run again to re-ask them" if totals["failed"] else ""))
    if totals["failed"]:
        return 1


def examples(tree):
    """({key: [clause, …]}, [negative, …], ignored): what training may use. Clauses of a test set are never in it."""
    picks, banned = modifier_picks(tree), test_clauses()
    by, ignored = collections.defaultdict(list), 0
    for r in read_jsonl(POS):
        if r["key"] not in picks:
            ignored += 1                         # a pick the Builder no longer offers
        elif r["t"] not in banned and r["t"] not in by[r["key"]]:
            by[r["key"]].append(r)
    neg = sorted({r["t"] for r in read_jsonl(NEG) if not r.get("mined")} - banned)
    return by, neg, ignored


def mined_negatives():
    """Hard negatives: clauses an earlier layer wrongly gave a pick. Always trained on, never used to choose
    the threshold: they are by construction the clauses nearest a pick, so they would misstate the false-positive rate."""
    banned = test_clauses()
    return sorted({r["t"] for r in read_jsonl(NEG) if r.get("mined")} - banned)


def caps():
    return json.load(open(CAPS)) if os.path.exists(CAPS) else {}


def sample(rows, n, key):
    """n clauses spread evenly over who wrote them and in which style."""
    groups = collections.defaultdict(list)
    for r in rows:
        groups[(r.get("m", ""), r.get("s", ""))].append(r["t"])
    for g in groups.values():
        random.Random(key).shuffle(g)
    out, names, i = [], sorted(groups), 0
    while len(out) < n and any(groups[g] for g in names):
        g = names[i % len(names)]
        i += 1
        if groups[g]:
            t = groups[g].pop()
            if t not in out:
                out.append(t)
    return out


def cmd_train(args):
    import numpy as np
    from sklearn.linear_model import LogisticRegression
    tree = A.load_tree()
    picks = modifier_picks(tree)
    by, neg, ignored = examples(tree)
    thin = {k: len(by[k]) for k in picks if len(by[k]) < MIN_EXAMPLES}
    if thin:
        raise SystemExit(f"{len(thin)} pick(s) have under {MIN_EXAMPLES} examples: {thin}\n  python3 tools/apprentice-layer.py examples")
    enc = Encoder(model_dir(args))
    keys = sorted(picks)
    random.Random(SEED).shuffle(neg)
    mined, more = mined_negatives(), caps()

    def data(share, negatives):
        x, y = [], []
        for n, k in enumerate(keys):
            for t in sample(by[k], int(more.get(k, PER_PICK) * share), k):
                x.append(t)
                y.append(n)
        have = set(negatives)
        negatives = negatives + [t for t in mined if t not in have]
        x += negatives
        y += [len(keys)] * len(negatives)
        return x, y

    cut = int(len(neg) * 0.85)
    # : what this layer is trained FROM. The same inputs make the same layer, so a refresh whose tree change
    # touched nothing the layer reads (a label reworded, a pick the layer never adds) does not retrain it.
    # Not in the digest: the scikit-learn version and this file's own training code. After changing either, run
    # `train --cold` once.
    inputs = hashlib.sha256(json.dumps([MODEL_SHA256, C, TAUS, MAX_FALSE, keys, data(0.8, neg[:cut]), data(1.0, neg),
                                        neg[cut:]], ensure_ascii=False).encode("utf-8")).hexdigest()
    old = json.load(open(META)) if os.path.exists(META) and os.path.exists(BIN) else None
    if old and not args.cold and old.get("inputs") == inputs \
            and old.get("binSha256") == hashlib.sha256(open(BIN, "rb").read()).hexdigest():
        print(f"layer unchanged: its {len(keys)} picks, examples and negatives are the ones it was trained on (skipped; --cold trains anyway)")
        return

    # Always from scratch. A warm start (from the last layer, or the probe) was measured and dropped: at the
    # default tolerance it stops at a different point (the threshold moved 0.6 -> 0.5, held-out false positives
    # 3.6% -> 7.2%), at a tolerance tight enough to agree with a cold fit it is SLOWER than today's fit (268 s vs
    # 170 s), and either way the layer would depend on the one before it rather than only on its inputs.
    def fit(share, negatives):
        x, y = data(share, negatives)
        clf = LogisticRegression(C=C, max_iter=3000)
        clf.fit(enc.embed(x), np.array(y))
        return clf, len(x)

    def false_rate(clf, clauses, tau):
        p = clf.predict_proba(enc.embed(clauses))
        top = p.argmax(1)
        return float(((clf.classes_[top] != len(keys)) & (p.max(1) >= tau)).mean())

    # The threshold, from negatives the model has not seen: fit on 80% and score the rest.
    probe, _ = fit(0.8, neg[:cut])
    rates = {t: false_rate(probe, neg[cut:], t) for t in TAUS}
    tau = min([t for t in TAUS if rates[t] <= MAX_FALSE] or [TAUS[-1]])
    clf, n = fit(1.0, neg)
    w = np.zeros((len(keys) + 1, DIM), dtype="<f4")
    b = np.zeros(len(keys) + 1, dtype="<f4")
    for row, c in enumerate(clf.classes_):
        w[c], b[c] = clf.coef_[row], clf.intercept_[row]
    os.makedirs(RES, exist_ok=True)
    with open(BIN, "wb") as f:
        f.write(w.tobytes())
        f.write(b.tobytes())
    held = [r["t"] for r in read_jsonl(NEG_TEST)]
    meta = {
        "_comment": "tools/apprentice-layer.py train. One row of weights per Builder pick a clause can add, plus 'none'. "
                    "layer.bin is float32 little-endian: classes x dim weights, then classes biases. docs/APPRENTICE_REFRESH.md.",
        "version": 1, "model": MODEL_NAME, "modelSha256": MODEL_SHA256, "vocabSha256": VOCAB_SHA256, "dim": DIM,
        "classes": keys + [M.NONE], "threshold": tau, "trained": datetime.date.today().isoformat(),
        "tree": tree.digest(), "examples": n, "perPick": PER_PICK, "perPickMore": {k: v for k, v in sorted(more.items()) if k in picks}, "negatives": len(neg), "minedNegatives": len(mined), "ignoredExamples": ignored,
        "falsePositives": {"unseenTrainingSide": {str(t): round(r, 4) for t, r in rates.items()},
                           "heldOutNegatives": round(false_rate(clf, held, tau), 4) if held else None},
        "binSha256": hashlib.sha256(open(BIN, "rb").read()).hexdigest(),
        "inputs": inputs,
    }
    json.dump(meta, open(META, "w"), indent=1)
    print(f"trained on {n} clauses ({len(keys)} picks + none); threshold {tau} (unseen negatives given a pick: "
          f"{100 * rates[tau]:.1f}%; held-out negatives: {100 * (meta['falsePositives']['heldOutNegatives'] or 0):.1f}%)")
    print(f"wrote {os.path.relpath(BIN, REPO)} ({os.path.getsize(BIN) // 1024} KB) and layer.json")
    print(enc.report())


def cmd_check(args):
    """Free. Fails by name on a modifier pick with too few examples or no class in the shipped layer."""
    tree = A.load_tree()
    picks = modifier_picks(tree)
    by, neg, ignored = examples(tree)
    bad = []
    for k in sorted(picks):
        if len(by[k]) < MIN_EXAMPLES:
            bad.append(f"{k} ({picks[k][1]}): {len(by[k])} example clauses, needs {MIN_EXAMPLES}  ->  apprentice-layer.py examples")
    held = held_out()
    for path in (POS, NEG, NEG_TEST):
        named = [r["t"] for r in read_jsonl(path) if held.search(r["t"].lower())]
        if named:
            bad.append(f"{os.path.relpath(path, REPO)}: {len(named)} clause(s) name a held-out noun, e.g. {named[:3]}  ->  delete those rows")
    for name, n, allowed in sealed_overlap():
        if n > allowed:
            bad.append(f"{os.path.relpath(SEALED, REPO)}/{name}: {n} of its clauses are in the training files, and {allowed} "
                       f"were when it was archived  ->  a sealed test clause was added as an example; delete those rows")
    if not os.path.exists(META):
        bad.append("no trained layer (src/main/resources/apprentice/layer.json)  ->  apprentice-layer.py train")
    else:
        meta = json.load(open(META))
        have = set(meta["classes"])
        for k in sorted(picks):
            if k not in have:
                bad.append(f"{k} ({picks[k][1]}): the Builder offers it and the layer has no class for it  ->  apprentice-layer.py train")
        gone = sorted(have - set(picks) - {M.NONE})
        if gone:
            print(f"  note: {len(gone)} class(es) name a pick the Builder no longer offers (never offered; retrain to drop them): {gone[:6]}")
        if hashlib.sha256(open(BIN, "rb").read()).hexdigest() != meta["binSha256"]:
            bad.append("layer.bin is not the file layer.json describes  ->  apprentice-layer.py train")
        banned = test_clauses()
        leaked = [r["t"] for r in read_jsonl(POS) if r["t"] in banned][:5]
        if leaked:
            print(f"  note: {len(leaked)}+ example(s) are also test clauses; training leaves them out: {leaked}")
        print(f"layer: {len(meta['classes']) - 1} picks + none, threshold {meta['threshold']}, trained {meta['trained']} on "
              f"{meta['examples']} clauses against {meta['model']}; {len(neg)} negatives; {ignored} example(s) ignored")
    for line in bad:
        print("LAYER " + line)
    return 1 if bad else 0


def reader_for(layer, enc, record=None, sims=None):
    """The model and the layer as a reader. With `record`, answers are ROUNDED as the fixture stores them and kept,
    so the wishes are decided on exactly the numbers a gate will later read back; `sims` does the same for the
    whole-wish likenesses that reorder an unsure page (apprentice_match.reranked)."""
    import numpy as np

    def read(clause):
        out = layer.read(enc.embed([clause])[0])
        if record is not None:
            record[clause] = [[k, round(p, 4)] for k, p in out]
            return [(k, p) for k, p in record[clause]]
        return out

    def similar(text, tiles):
        v = np.array(enc.embed([text] + list(tiles)), dtype=np.float64)
        v = v / np.maximum(np.linalg.norm(v, axis=1, keepdims=True), 1e-9)
        out = [float(x) for x in v[1:] @ v[0]]
        if sims is not None:
            row = sims.setdefault(text, {})
            for t, x in zip(tiles, out):
                row[t] = round(x, 4)
            return [row[t] for t in tiles]
        return out
    read.similar = similar
    return read


def fixture_cases():
    """Every wish the gates run in hybrid mode: the sensitivity cases, the back-test corpus and its misspelt twins."""
    out = [json.loads(line)["text"] for line in open(os.path.join(A.HOME, "sensitivity", "cases.jsonl"))]
    for w in A.corpus():
        out += [w["text"], A.misspell(w["id"], w["text"])]
    return out


def cmd_fixture(args):
    tree = A.load_tree()
    layer, enc = Layer(), Encoder(model_dir(args))
    answers, sims = {}, {}
    read = reader_for(layer, enc, answers, sims)
    texts = fixture_cases()
    for t in texts:
        M.match(tree, t, read, layer.meta["threshold"])
    out = {"_comment": "tools/apprentice-layer.py fixture. The trained layer's answers (best six, rounded) for every "
                       "clause the gates' wishes hand it. Java and Python both run the hybrid from this, so the gate "
                       "needs no model. Rebuild after: a retrain, a matcher change, a change to the corpora.",
           "layer": layer.meta["binSha256"], "threshold": layer.meta["threshold"], "answers": dict(sorted(answers.items())),
           "sims": {t: dict(sorted(r.items())) for t, r in sorted(sims.items())}}
    with gzip.GzipFile(FIXTURE, "wb", mtime=0) as f:
        f.write(json.dumps(out, ensure_ascii=False, separators=(",", ":")).encode())
    print(f"{len(answers)} clause(s) from {len(texts)} wishes -> {os.path.relpath(FIXTURE, REPO)} ({os.path.getsize(FIXTURE) // 1024} KB)")


def cmd_numerics(args):
    """What Python computes for ~200 clauses, for the Java numerics test (tokenizer + ONNX + layer) to match."""
    layer, enc = Layer(), Encoder(model_dir(args))
    clauses = sorted(json.load(gzip.open(FIXTURE, "rt"))["answers"])
    random.Random(SEED).shuffle(clauses)
    clauses = clauses[:200] + ["with wings", "thät spïts flames!!", "soooooo   massive", "a b c d e f g h i j k l m n o p q r s t u v w x y z " * 4]
    rows = []
    for c in clauses:
        v = enc.embed([c])[0]
        rows.append({"clause": c, "ids": enc.tok.ids(c), "vec": [round(float(x), 6) for x in v],
                     "top": [[k, round(p, 5)] for k, p in layer.read(v)]})
    os.makedirs(os.path.join(REPO, "build"), exist_ok=True)
    out = os.path.join(REPO, "build", "apprentice-layer-numerics.json")
    # The layer it was computed with, so the Java test can tell a stale file (written before a retrain) from a
    # real Java/Python difference — the two read identically as "its probability for: …" otherwise (2026-11-15).
    layer_sha = hashlib.sha256(open(BIN, "rb").read()).hexdigest()
    json.dump({"model": model_dir(args), "layerSha256": layer_sha, "rows": rows}, open(out, "w"))
    print(f"{len(rows)} clause(s) -> {os.path.relpath(out, REPO)}")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("check")
    e = sub.add_parser("examples")
    e.add_argument("--only")
    e.add_argument("--jobs", type=int, default=12)   # network-bound: a call waits on the model, not the CPU
    for name in ("train", "fixture", "numerics"):
        p = sub.add_parser(name)
        p.add_argument("--model")
        if name == "train":
            p.add_argument("--cold", action="store_true",
                           help="train again even when nothing it learns from changed")
    args = ap.parse_args()
    sys.exit({"check": cmd_check, "examples": cmd_examples, "train": cmd_train, "fixture": cmd_fixture,
              "numerics": cmd_numerics}[args.cmd](args) or 0)


if __name__ == "__main__":
    main()
