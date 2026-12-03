#!/usr/bin/env bash
# ─────────────────────────────────────────────────────────────────────────────
# apprentice-refresh.sh — bring the Apprentice in step with a CHANGED Builder tree.
#
#   ./tools/apprentice-refresh.sh [--from STEP] [--dry]
#
# WHEN: ApprenticeTreeFingerprintTest (Gate A) failed. It fails when the Builder's tree is not the one the
# Apprentice was last refreshed against, and names the picks added, removed or changed. Run this in the same pull
# request as the tree change, then commit what it changed (corpus/apprentice/ and src/main/resources/apprentice/).
# CI then checks the committed numbers with no model (docs/APPRENTICE_REFRESH.md). Only the person who changed the
# tree pays: about 10 minutes, and cents to a dollar of model calls when picks are new.
#
# WHAT, in order (each step is skipped on a re-run if it finished for THIS tree, so an interrupted run resumes):
#   tree         export the tree and its fingerprint (the fingerprint test is EXPECTED to fail here), say what changed
#   examples     model-written example clauses for picks with too few         -> corpus/apprentice/layer/pos.jsonl
#   varied       independent TEST clauses for picks with none, by another model and prompt, never trained on
#                                                                              -> corpus/apprentice/sensitivity/varied.json
#   corpus       rebuild the sensitivity corpus                                -> corpus/apprentice/sensitivity/cases.jsonl
#   train        retrain the layer (~5 min; seconds when nothing it learns from changed) -> src/main/resources/apprentice/layer.*
#   fixture      the layer's recorded answers the gates run from               -> corpus/apprentice/layer/fixture.json.gz
#   standins     which words of a new or reworded pick only reach a stand-in -> src/main/resources/apprentice/standins.json
#   measure      re-measure every tier, print before and after, move the floors by THE FLOOR RULE
#                                                                              -> corpus/apprentice/sensitivity/floor.json
#                and the typo suite (a kind of typo down over 2 points blocks) -> corpus/apprentice/typos/floor.json
#   fingerprint  record the tree and its export (corpus/apprentice/builder-tree.json.gz). LAST: a refresh that stopped
#                earlier leaves Gate A red.
#
# PRIVATE SETS: a maintainer who also holds unpublished wishes runs their own check after this, with the same tools
# ($APPRENTICE_WISHES, $APPRENTICE_DATA; tools/apprentice_lib.py). Nothing here needs them.
#
# THE FLOOR RULE (tools/apprentice-sensitivity.py `record`): a floor moves to the measured number; a TOP-TILE floor
# (own words, varied) may not fall more than 2 points in one PR; a counter-metric ceiling is never raised. A block
# stops here, before the fingerprint: fix it, or take it to the maintainers.
#
# NEEDS: the sentence model (./tools/fetch-apprentice-model.sh), python onnxruntime + scikit-learn + numpy, and the
# `claude` CLI, signed in, for the steps that write examples or classify (each call runs OUTSIDE the repo,
# tools/apprentice_lib.py `ask`).
# Never run it beside a gate: it compiles.
#
# Exit: 0 refreshed · 1 a step failed or the floor rule blocked · 2 a prerequisite is missing.
# ─────────────────────────────────────────────────────────────────────────────
set -euo pipefail
cd "$(dirname "$0")/.."

FROM="" DRY=""
while [ $# -gt 0 ]; do
  case "$1" in
    --from) FROM="${2:?--from needs a step}"; shift 2 ;;
    --dry) DRY=1; shift ;;
    -h|--help) sed -n '2,34p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "apprentice-refresh: unknown argument $1" >&2; exit 2 ;;
  esac
done

STEPS=(tree examples varied corpus train fixture standins measure fingerprint)
MODEL_DIR="${MODDY_APPRENTICE_MODEL:-.apprentice-model}"
STATE_ROOT="${APPRENTICE_REFRESH_STATE:-build/apprentice-refresh}"
# A test replaces every step with this command, called as: $APPRENTICE_REFRESH_FAKE <step>  (tools/test-apprentice-refresh.sh)
FAKE="${APPRENTICE_REFRESH_FAKE:-}"

# A loop, not `printf | grep -q`: under pipefail, grep -q exiting at the first match can SIGPIPE printf, and the
# pipeline then reads as "no such step" (it failed a release's CI screen on the builder, 2026-11-19).
if [ -n "$FROM" ]; then
  known=0
  for s in "${STEPS[@]}"; do [ "$s" = "$FROM" ] && known=1; done
  if [ "$known" = 0 ]; then
    echo "apprentice-refresh: no step '$FROM' (steps: ${STEPS[*]})" >&2; exit 2
  fi
fi

need() {   # prerequisites, before anything is written
  local missing=0
  [ -f "$MODEL_DIR/model.onnx" ] || { echo "apprentice-refresh: no sentence model in $MODEL_DIR  ->  ./tools/fetch-apprentice-model.sh" >&2; missing=1; }
  python3 -c 'import onnxruntime, sklearn, numpy' 2>/dev/null \
    || { echo "apprentice-refresh: python needs onnxruntime, scikit-learn, numpy  ->  pip3 install --break-system-packages onnxruntime scikit-learn numpy" >&2; missing=1; }
  command -v claude >/dev/null \
    || { echo "apprentice-refresh: the claude CLI is not on PATH (the examples, varied and standins steps call it)" >&2; missing=1; }
  [ "$missing" = 0 ] || exit 2
}

step_tree() {
  # The fingerprint test fails here by design (that is why this script is running); the export must still be written.
  # The steps after this read the tree just exported, not the recorded one.
  rm -f build/builder-tree.json build/apprentice-tree-fingerprint.json
  # shellcheck disable=SC2086
  ./gradlew cleanTest test --tests '*BuilderTreeTest' --tests '*ApprenticeTreeFingerprintTest' -q ${GRADLE_ARGS:-} >"$LOG/tree.log" 2>&1 || true
  [ -s build/builder-tree.json ] || { echo "apprentice-refresh: build/builder-tree.json was not written (BuilderTreeTest failed? $LOG/tree.log)" >&2; return 1; }
  [ -s build/apprentice-tree-fingerprint.json ] || { echo "apprentice-refresh: the fingerprint was not written ($LOG/tree.log)" >&2; return 1; }
  if grep -q 'BuilderTreeTest.*FAILED' "$LOG/tree.log"; then
    echo "apprentice-refresh: BuilderTreeTest itself fails (a pick with too few words?). Fix that first: $LOG/tree.log" >&2; return 1
  fi
}
step_examples()    { python3 tools/apprentice-layer.py examples; }
step_varied()      { python3 tools/apprentice-sensitivity.py varied; }
step_corpus()      { python3 tools/apprentice-sensitivity.py build | tail -12; }
step_train()       { python3 tools/apprentice-layer.py train --model "$MODEL_DIR"; }
step_fixture()     { python3 tools/apprentice-layer.py fixture --model "$MODEL_DIR"; }
# A step of several commands chains them with &&: a step runs where `set -e` does not reach (see `run`), and a
# floor-rule block that did not stop the script recorded the fingerprint anyway the first time this ran.
step_measure() {
  python3 tools/apprentice-layer.py check \
    && python3 tools/apprentice-sensitivity.py record \
    && python3 tools/apprentice-typos.py build \
    && python3 tools/apprentice-typos.py --check \
    && python3 tools/apprentice-typos.py --set-floor
}
# : which words of a new or reworded pick only reach a stand-in (cents; a pick not yet classified is never "sure").
step_standins()    { python3 tools/apprentice-standins.py classify && python3 tools/apprentice-standins.py check; }
step_fingerprint() { python3 tools/apprentice-fingerprint.py accept; }

# A test may replace step functions by sourcing a file (tools/test-apprentice-refresh.sh): the real `run` below then
# runs the stand-ins, so the test covers how a failing command INSIDE a step is treated.
OVERRIDES="${APPRENTICE_REFRESH_OVERRIDES:-}"
# shellcheck disable=SC1090
if [ -n "$OVERRIDES" ]; then . "$OVERRIDES"; fi
if [ -z "$FAKE" ] && [ -z "$OVERRIDES" ]; then need; fi
mkdir -p "$STATE_ROOT"
LOG="$STATE_ROOT/logs"; mkdir -p "$LOG"

run() {   # run <step>: the real step, or the test's stand-in. In a subshell with its own `set -e`, called where
          # errexit is live (never inside `if` or `||`), so the FIRST failing command of a step fails the step.
          # It sets RC and always returns 0: the caller reads RC.
  set +e
  ( set -e; if [ -n "$FAKE" ]; then "$FAKE" "$1"; else "step_$1"; fi )
  RC=$?
  set -e
}

# The tree first, always: everything after it is keyed by THIS tree's fingerprint.
echo "── tree"
RC=0
run tree
[ "$RC" = 0 ] || exit 1
# Every later step reads the tree just exported (the recorded one, corpus/apprentice/builder-tree.json.gz, is the OLD
# tree until the fingerprint step records this one).
export APPRENTICE_TREE="${APPRENTICE_TREE:-$PWD/build/builder-tree.json}"
if [ -n "$FAKE$OVERRIDES" ]; then HASH="${APPRENTICE_REFRESH_FAKE_HASH:-fake}"; else HASH="$(python3 tools/apprentice-fingerprint.py hash)"; fi
STATE="$STATE_ROOT/$HASH"; mkdir -p "$STATE"
if [ -z "$FAKE$OVERRIDES" ]; then
  python3 tools/apprentice-fingerprint.py diff || true
fi
if [ -n "$DRY" ]; then
  [ -n "$FAKE$OVERRIDES" ] || { python3 tools/apprentice-layer.py check || true; python3 tools/apprentice-sensitivity.py varied --dry || true; }
  echo "apprentice-refresh: --dry, nothing written"; exit 0
fi

export MODDY_APPRENTICE_SPEND="$STATE/spend.txt"
touch "$MODDY_APPRENTICE_SPEND"
FROM_SEEN=""
if [ -n "$FROM" ]; then   # --from STEP: that step and every later one run again
  for s in "${STEPS[@]}"; do
    if [ "$s" = "$FROM" ]; then FROM_SEEN=1; fi
    if [ -n "$FROM_SEEN" ]; then rm -f "$STATE/$s.done"; fi
  done
fi

RAN=""
for s in "${STEPS[@]:1}"; do
  # Once one step has run, every later step runs too: each is built from the ones before it (the fixture from the
  # corpus and the layer; a fixture older than the corpus fails ApprenticeCorpusTest with "no answer for …").
  if [ -f "$STATE/$s.done" ] && [ -z "$RAN" ]; then
    echo "── $s: done for this tree (skipped; --from $s runs it again)"
    continue
  fi
  echo "── $s"
  RAN=1
  rm -f "$STATE/$s.done"
  run "$s"
  if [ "$RC" != 0 ]; then
    echo "apprentice-refresh: STOPPED at '$s'. The fingerprint is NOT recorded, so Gate A stays red." >&2
    echo "                    Fix it and run this again: finished steps are skipped." >&2
    exit 1
  fi
  touch "$STATE/$s.done"
done

SPENT="$(awk '{s+=$1} END {printf "%.2f", s}' "$MODDY_APPRENTICE_SPEND")"
echo
echo "apprentice-refresh: done for tree $HASH. Model calls cost \$$SPENT."
echo "  next: commit corpus/apprentice/ and src/main/resources/apprentice/ (docs/APPRENTICE_REFRESH.md)"
