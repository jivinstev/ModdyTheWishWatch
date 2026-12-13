# The Apprentice's trained layer: its example clauses

Everything here is **written by a model, not by players**. It costs a few dollars and under an hour to write again
from nothing, so nothing in it is precious. No clause a player typed is in these files or may be added to them.

| file | what | who wrote it | used for |
|---|---|---|---|
| `pos.jsonl` | `{"key": "<slot>=<entry id>", "t": clause, "m": model, "s": style}`: ways a child might ask for ONE Builder pick | Haiku 5.5 and Sonnet 5.5, four styles | training (300 a pick, spread over models and styles) |
| `neg.jsonl` | `{"t": clause}`: clauses that ask for something the Builder does not offer | Haiku 5.5 and Sonnet 5.5, twenty themes | training, and choosing the threshold (15% held back) |
| `neg.jsonl` rows with `"mined": true` | hard negatives: "not ours" clauses from a separate model-written pool that an earlier layer wrongly gave a pick at 0.3 or more | Haiku 5.5 and Sonnet 5.5 wrote the pool | training only, always; **never** used to choose the threshold (they are the clauses nearest a pick by construction) |
| `caps.json` | `{pick: 450}`: picks that train on more than 300 clauses | by hand, from a training-side dev split | the picks whose recall fell when the mined negatives went in get extra examples (`examples --only`) and a higher cap |
| `neg-test.jsonl` | the same kind of clause | **Opus 5.5** | **never trained on**: `layer.json` reports the false-positive rate on it |
| `fixture.json.gz` | the trained layer's answers (best six, rounded to 4 places) for every clause the gates' wishes hand it | `tools/apprentice-layer.py fixture` | Java and Python run the hybrid from it, so the gate needs no model |

The trained layer itself is `src/main/resources/apprentice/layer.bin` + `layer.json`.

## Rules

- **Never train on a test clause.** `apprentice-layer.py` leaves out every clause that is in the sensitivity
  corpus's VARIED or FRESH paraphrase sets, and never reads `neg-test.jsonl` for training.
- **The model that wrote a test set never writes training clauses.** Opus wrote VARIED, FRESH and `neg-test`;
  Haiku and Sonnet write these.
- **Every modifier pick the Builder offers needs at least 200 clauses** (`check` fails by name otherwise). The
  learning curve  bends between 200 and 300 a pick.
- Rows for a pick the Builder no longer offers stay in `pos.jsonl` and are ignored: the pick may come back.

## Hard negatives

The layer's commonest false positive is a clause close to a pick that is not that pick. Mining adds those clauses
to "none": score a pool of model-written "not ours" clauses with the current layer, append every one given a pick
at 0.3 or more to `neg.jsonl` with `"mined": true`, and retrain; repeat until few are left (2026-11-11: 908, then
49, then 6 left of 3,512). The pool is its own set: never a test set, never `neg-test.jsonl`, never a player's words.

Mining costs recall (a training-side dev split: 70.2% to 69.4% over all picks), spread thinly. The picks that lost
5 points or more on that split get about 200 more example clauses each (`examples --only KEY,…`) and a row in
`caps.json`. Choose them from a training-side split, never from a test set's misses.

## A new or changed Builder pick

`ApprenticeTreeFingerprintTest` fails in Gate A and prints the command:

```bash
./tools/apprentice-refresh.sh    # examples + test clauses for new picks, retrain, fixture, re-measure, fingerprint LAST
```

It needs the sentence model (`./tools/fetch-apprentice-model.sh`, about 90 MB, not in the repo) and
`pip3 install --break-system-packages onnxruntime scikit-learn numpy`. The steps, the floor rule and what keeps
training and test clauses apart: `docs/APPRENTICE_REFRESH.md`.

## The prompts

**Positive clauses** (`apprentice-layer.py examples`; six picks a call, 25 clauses a pick, for each of two models
and four styles):

> You write how children aged 6 to 10 add ONE detail to a Minecraft wish they are typing. For each detail in the
> list, write 25 different short clauses a child could append to a wish (such as after 'a dragon') to ask for
> exactly that detail and nothing else. Style for ALL of them: *<style>*. 2 to 9 words each, lower case, no
> punctuation, all 25 different from each other. Answer with ONE JSON object {"<key>": [25 strings], ...} using
> the keys exactly as given.

with one line a pick: `k00 :: the builder asks "<the slot's label>"; the pick is "<the entry's label>"; offered for
<kinds>`. The four styles: the plainest wording with small variations and common synonyms; kid slang and sloppy
typing; describing what it looks like or does instead of naming it; comparing it to an animal, a thing or something
from games or cartoons.

**Negative clauses** (written once , 150 a call, Haiku and Sonnet in turn over twenty themes such as
"chores and helping me", "school and homework", "magic spells the builder lacks", "things that are almost but not
quite one of the options"; `neg-test.jsonl` is the same prompt answered by Opus, 40 a theme over eight themes):

> A Minecraft wish builder offers ONLY the details in the list below. Write *N* short clauses a child aged 6 to 10
> might append to a wish (such as after 'a dragon') that ask for something this builder does NOT offer. Theme for
> this batch: *<theme>*. Mix clauses that are close to an option but clearly ask for something different with
> clauses that are unrelated to every option. 2 to 9 words each, lower case, no punctuation, all different. None
> may be a way of asking for any option in the list. Answer with ONE JSON array of strings.

followed by the list of every pick's label.

## A known gap

The negatives were written against the picks of 2026-11-10 morning. A pick added since can be something an old
negative asks for ("lets me breathe underwater" is in `neg.jsonl`; the treat power "Breathe underwater" arrived
later that day). The layer still reads those clauses as the pick, but each one is a contradiction in its training.
When many picks have been added, write the negatives again with the prompt above against the current list.
