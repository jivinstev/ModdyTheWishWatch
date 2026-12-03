# The Apprentice refresh

The Apprentice reads a typed wish with a keyword matcher (`wishbuilder/Apprentice`), and hands the phrases the keywords
cannot read to a small trained layer on a bundled sentence model (`src/main/resources/apprentice/layer.*`). Both are
built from the Builder's tree: the picks and the words each pick carries. When the tree changes, the layer and the
numbers that describe it go stale without anything failing. The refresh brings them back in step, in the same pull
request as the tree change.

## When

`ApprenticeTreeFingerprintTest` (Gate A) fails. It compares the tree with the one recorded at the last refresh
(`corpus/apprentice/tree-fingerprint.json`), names every kind, slot and pick added, removed or changed, and prints the
command:

```bash
./tools/apprentice-refresh.sh
```

Run it in the pull request that changed the tree, then commit what it changed under `corpus/apprentice/` and
`src/main/resources/apprentice/`.

## What it needs

- the sentence model: `./tools/fetch-apprentice-model.sh` (or `MODDY_APPRENTICE_MODEL=<dir>`);
- Python with `onnxruntime`, `scikit-learn` and `numpy`;
- the `claude` CLI, signed in, for the steps that write example clauses or classify words. A refresh with no new or
  reworded picks makes no model calls; one with new picks costs cents to a dollar, and the script prints what it spent.

About ten minutes, mostly retraining. Never run it beside a gate: it compiles.

## What it does

Each step is skipped on a re-run when it finished for this tree, so an interrupted refresh resumes.
`--from STEP` runs a step and every later one again.

| Step | What | Writes |
|---|---|---|
| `tree` | export the tree and its fingerprint from the Builder's menus | `build/builder-tree.json` |
| `examples` | model-written example clauses for picks with too few; a clause that names a real animal its pick is not about ("like a cheetah") is dropped as it is written | `corpus/apprentice/layer/pos.jsonl` |
| `varied` | independent test clauses, by another model and prompt, for picks with none; never trained on | `corpus/apprentice/sensitivity/varied.json` |
| `corpus` | rebuild the sensitivity cases from the tree and the clauses | `corpus/apprentice/sensitivity/cases.jsonl` |
| `train` | retrain the layer | `src/main/resources/apprentice/layer.*` |
| `fixture` | the layer's answers for every clause the checks ask, and the whole wish's likeness to each tile of an unsure page (the rerank, #275), so a check needs no model; rebuild it after a matcher change too | `corpus/apprentice/layer/fixture.json.gz` |
| `standins` | which words of a new or reworded pick only reach a stand-in | `src/main/resources/apprentice/standins.json` |
| `measure` | re-measure, print before and after, move the floors by the floor rule (below) | `corpus/apprentice/sensitivity/floor.json`, `corpus/apprentice/typos/` |
| `fingerprint` | record the tree and its export, last | `corpus/apprentice/tree-fingerprint.json`, `corpus/apprentice/builder-tree.json.gz` |

A refresh that stops before `fingerprint` leaves Gate A red, so a half-done refresh cannot merge.

## Which slots the layer reads

Every slot of the tree is read by the layer (each pick has a class) **or** is on one list,
`corpus/apprentice/layer/keyword-only.json`, with the reason the keywords alone read it. `ApprenticeSlotCoverageTest`
(Gate A) fails a slot that is neither, by name, so a new kind, form or slot is trained by the refresh or listed on
purpose, never left out by accident. The training tools read the same list. An entry with `revisit` is kept
keyword-only on a measurement due to be taken again; the test prints it on every run.

## The floor rule

- A floor (how often the wanted make is first, or in the first five) moves to the measured number.
- A **top-tile floor may not fall more than 2 points in one pull request.** It is judged on the picks that were
  already tested, so a new pick's harder cases do not count against it.
- A **ceiling** (a way of getting it wrong: a wrong pick added, the base lost, a sure answer that is wrong) is never
  raised.
- `own.changed` (the layer changing an answer the keywords already read in the Builder's own words) must be 0.

A refresh that breaks the rule stops before the fingerprint and writes nothing. Fix it, or take it to the maintainers;
their go is recorded by name, for exactly the keys and values it accepts:

```bash
python3 tools/apprentice-sensitivity.py check --set-floor --owner-go 'who, when, why'
```

The typo suite (`tools/apprentice-typos.py`) has a floor per kind of typo, by the same rule: a kind's share of cases
that keep their make may not fall more than 2 points, and its sure-wrong count may not rise past max(3, 10%).

## What CI checks

With no model, no model calls and no Python packages beyond the standard library, on every pull request (Gate A's
job):

- `python3 tools/apprentice-layer.py check`: every pick the layer should read has enough examples, and no example is
  a test clause;
- `python3 tools/apprentice-sensitivity.py check`: the committed numbers hold their floors, from the recorded fixture;
- `python3 tools/apprentice-typos.py --check`: the typo suite holds its floors;
- `python3 tools/apprentice-standins.py check`: every pick is classified;
- `bash tools/test-apprentice-refresh.sh`: the refresh script's own rules.

## The data

Everything under `corpus/apprentice/` is model-written: example clauses, test clauses and the cases built from them.
Nothing in it is a player's words, and a test clause is never an example (`check` fails one). The tools read the tree
recorded at the last refresh (`corpus/apprentice/builder-tree.json.gz`), so a check needs no build.

The maintainers also measure the Apprentice on wishes that cannot be published (early play-test wishes and sealed test
sets). They do it with these same tools when a core release comes into their deployment: `$APPRENTICE_WISHES` plugs in
a wish bank and `$APPRENTICE_DATA` a directory for what depends on it (`tools/apprentice_lib.py`). A pull request here
needs neither.
