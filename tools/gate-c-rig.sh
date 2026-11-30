#!/usr/bin/env bash
# ─────────────────────────────────────────────────────────────────────────────
# gate-c-rig.sh — run every RIG FILM (the atom rig's Gate C client tests), in order.
#
#     ./tools/gate-c-rig.sh                     # every film
#     ./tools/gate-c-rig.sh --only vanillawalklook,vanillahair
#     ./tools/gate-c-rig.sh --no-retry          # one attempt per film
#     ./tools/gate-c-rig.sh --only vanillapitch --repeat 10   # each film N times in a row, no retry: the proof
#                                               # that a fixed flake stays fixed (#171: "ten runs in a row on CI")
#     ./tools/gate-c-rig.sh --list              # what it would run, and nothing else
#     ./tools/gate-c-rig.sh --targeted [BASE]   # the core films, plus what changed since BASE (default: this
#                                               # version's newest release below HEAD): Port CI's Gate C on every
#                                               # version (.port/<mc>/gate-c.json; tools/rig-films.py --targeted)
#
# WHY: docs/VANILLA_RIG_SCOREBOARD.md marks rows VERIFIED against `GateC:<testmode>` films, and nothing ran
# those films unless a person launched one by hand, so an intermittent film went unseen for days.
# `python3 tools/rig-films.py --needed` says when a change needs this; CI's `rig-films` job runs it then.
#
# THE SET is read off the scoreboard (`tools/rig-films.py --list`): every film a row names, plus the
# extras, minus the paid agent film, minus the films this checkout's Minecraft version declares it cannot run
# (RIG_FILMS_NOT_ON, each with its reason, printed below). The same script runs on every version branch: Port CI
# takes .port/1.21.8/gate-c.json on every rung that has no file of its own (docs/RELEASING.md, "Gate C on every version").
#
# FLAKE POLICY: a film that fails is run ONCE more. Failed twice = FAIL; failed then passed = FLAKY, and FLAKY
# PASSES (the owner's rule, 2026-11-30: CI is not held hostage by flaky tests, now or later — the same rule Gate A and
# Gate B already follow). It is never silent: the summary says FLAKY with the first attempt's verdict, the failed
# attempt's whole explanation is in the log above, and under GitHub Actions it raises a warning annotation on the run.
# A film that cannot run (NORUN, no result, timeout) is never retried into a pass. --repeat N (a proof run) stays
# strict: every run must pass.
# Exit: 0 every film passed, some perhaps only on their retry (FLAKY, said and annotated) · 1 a film FAILED twice ·
# 2 a film could not run (setup, no result, timeout) — the gate is broken, which is not a finding about the rig.
# The worst wins: 2, then 1. With --repeat N there is no retry: 0 only when every run of every film passed.
#
# A FAILED ATTEMPT EXPLAINS ITSELF IN THIS LOG (#171): its whole verdict (the film's notes and its DIAGNOSIS: every
# frame's fingerprint, mean brightness and camera, and the quantities the oracle read), the part-drift summary, and
# for a hang the client's thread dump (client-test.sh takes one before it kills a timed-out run). A CI failure is
# then read from the job log, without the artifact.
#
# Cost: ~3–5 min a film on a 4-vCPU machine (client boot included), ~35–50 min the set. Results and logs
# go to $GATE_C_OUT (default: Port CI's $PORT_GATE_OUT, else /tmp/moddingfromamod-gate-c-rig).
# ⚠ Never run it beside a Gate B or a build in the same checkout: these films are timing oracles, and CPU
# contention is exactly the kind of noise they are built to reject.
# ─────────────────────────────────────────────────────────────────────────────
set -uo pipefail
REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO" || exit 2

ONLY=""
RETRY=1
REPEAT=1
LIST=0
SELECT=(--list)
while [ $# -gt 0 ]; do
    case "$1" in
        --targeted)
            if [ -n "${2:-}" ] && [ "${2#--}" = "$2" ]; then SELECT=(--targeted "$2"); shift 2
            else SELECT=(--targeted); shift; fi ;;
        --targeted=*) SELECT=(--targeted "${1#--targeted=}"); shift ;;
        --only) ONLY="${2:-}"; shift 2 ;;
        --only=*) ONLY="${1#--only=}"; shift ;;
        --no-retry) RETRY=0; shift ;;
        --repeat) REPEAT="${2:-}"; shift 2 ;;
        --repeat=*) REPEAT="${1#--repeat=}"; shift ;;
        --list) LIST=1; shift ;;
        -h|--help) sed -n '2,30p' "$0"; exit 0 ;;
        *) echo "gate-c-rig: unknown argument '$1'" >&2; exit 2 ;;
    esac
done

case "$REPEAT" in ''|*[!0-9]*|0) echo "gate-c-rig: --repeat takes a count of 1 or more" >&2; exit 2 ;; esac
[ "$REPEAT" -gt 1 ] && RETRY=0
MC_T="$(sed -n 's/^minecraft_version=//p' gradle.properties | head -1)"
MOD_ID="$(sed -n 's/^mod_id=//p' gradle.properties | head -1)"

FILMS=()
while read -r mode _cls; do
    [ -n "$mode" ] || continue
    if [ -n "$ONLY" ] && ! printf ',%s,' "$ONLY" | grep -q ",$mode,"; then
        continue
    fi
    FILMS+=("$mode")
done < <(python3 tools/rig-films.py "${SELECT[@]}")

echo "gate-c-rig: Minecraft $MC_T — ${#FILMS[@]} film(s): ${FILMS[*]:-none}"
[ "$LIST" = 1 ] && exit 0
if [ ${#FILMS[@]} -eq 0 ]; then
    echo "gate-c-rig: nothing to run" >&2
    exit 2
fi

COMMIT="$(git rev-parse HEAD 2>/dev/null || true)"
DIRTY=false
[ -n "$(git status --porcelain --untracked-files=no 2>/dev/null)" ] && DIRTY=true
OUT="${GATE_C_OUT:-${PORT_GATE_OUT:-/tmp/${MOD_ID}-gate-c-rig}}"   # under Port CI: the folder it uploads
rm -rf "$OUT"; mkdir -p "$OUT"

# One attempt: film -> rc, seconds, first line of its verdict. Each film its own SLOT and SIG so a
# stale result from another film can never be read as this one's.
# PART DRIFT: the walking films also run the client's drift meter (src/main/java/com/moddingfromamod/gatec/RigDriftMeter), and
# tools/rig-drift.py fails the film when any part of a rig is drawn off its body (a foot off its leg). The rigidity
# oracle inside vanillawalklook once PASSED a send cadence while 456 of 463 frames were out (it excused them as delivery
# splits); this check fails it (tools/test-rig-drift.py holds the red arm). It also judges SPIN: parts that, while turning,
# are drawn still for over half a game tick and then move again (the death film's fall froze that way under lag),
# which is why the death film is one of them.
DRIFT_FILMS=" vanillawalk vanillawalklook vanilladeath "
attempt() {
    local mode="$1" round="$2" sig="/tmp/${MOD_ID}-rig-${1}" t0 rc props="${TESTPROPS:-}" drift=""
    t0=$(date +%s)
    case "$DRIFT_FILMS" in *" $mode "*)
        drift="/tmp/${MOD_ID}-rig-${mode}-drift"; rm -rf "$drift"
        props="${props:+$props,}rigdrift=$drift" ;;
    esac
    SLOT="rig-$mode" SIG="$sig" TESTMODE="$mode" TESTPROPS="$props" \
        "${GATE_C_CLIENT:-./tools/client-test.sh}" "$mode" > "$OUT/$mode.$round.log" 2>&1
    rc=$?
    cp "$sig/result" "$OUT/$mode.$round.result" 2>/dev/null || true
    # the film's own verdict, kept whole: a part-drift failure below replaces .result with its one line
    cp "$sig/result" "$OUT/$mode.$round.film" 2>/dev/null || true
    # the client's own log, kept per attempt: the next attempt reuses $sig, and a hang or crash is read from this
    cp "$sig/run.log" "$OUT/$mode.$round.client.log" 2>/dev/null || true
    # a timed-out run's thread dump (client-test.sh): where it hung
    cp "$sig/threads.txt" "$OUT/$mode.$round.threads" 2>/dev/null || true
    if [ "$rc" = 0 ] && [ -n "$drift" ] && { [ -d "$drift" ] || [ -z "${GATE_C_CLIENT:-}" ]; }; then
        if ! python3 tools/rig-drift.py "$drift" > "$OUT/$mode.$round.drift" 2>&1; then
            rc=1
            # the REASON first (#138): a rig's summary line can read all zeros when the rule that failed is the spin
            # rule, whose reason is the "FAIL:" line under it; the summary follows for its numbers
            printf 'FAIL — part drift: %s\n' "$( { grep -m1 -E '^ *FAIL: ' "$OUT/$mode.$round.drift" \
                    || grep -m1 -E 'NO-DATA' "$OUT/$mode.$round.drift"; grep -m1 -E 'rig .*: FAIL' "$OUT/$mode.$round.drift"; } \
                    | sed 's/^ *//' | tr '\n' ' ' | cut -c1-400)" \
                > "$OUT/$mode.$round.result"
        fi
    fi
    printf '%s\t%s\t%s\n' "$rc" "$(( $(date +%s) - t0 ))" \
        "$(head -1 "$OUT/$mode.$round.result" 2>/dev/null | cut -c1-400)"
}

# A failed attempt, explained in this log: everything the film wrote, then whatever says why it wrote nothing.
explain() {
    local mode="$1" round="$2" f="$OUT/$1.$2"
    echo "gate-c-rig: ┌── $mode, attempt $round: what the film saw"
    if [ -s "$f.film" ]; then
        head -n 200 "$f.film" | sed 's/^/gate-c-rig: │ /'
    else
        echo "gate-c-rig: │ (no verdict written) — the client log's last lines and errors:"
        { grep -E 'Exception|Caused by:|FATAL|ERROR|CLIENT_TEST' "$f.client.log" 2>/dev/null | tail -n 20
          tail -n 25 "$f.client.log" 2>/dev/null; } | cut -c1-300 | sed 's/^/gate-c-rig: │ /'
        sed -n '/RESULT/,$p' "$f.log" 2>/dev/null | head -n 15 | sed 's/^/gate-c-rig: │ /'
    fi
    if [ -s "$f.drift" ] && ! grep -q '^PASS' "$f.result" 2>/dev/null; then
        echo "gate-c-rig: │ part drift:"
        head -n 40 "$f.drift" | sed 's/^/gate-c-rig: │   /'
    fi
    if [ -s "$f.threads" ]; then
        echo "gate-c-rig: │ the hung run's processes and their main threads (full dump: $f.threads):"
        # per process: its header (which JVM), then its Render thread, else its main thread (#188: Gradle's two JVMs
        # were printed and the client's was not, so a hang is read from the client's own render thread first)
        awk '/^=== pid/{print; seen=0; next}
             /^"Render thread"/ && !seen {p=1; n=0; seen=1}
             /^"main"/ && !seen {p=1; n=0; seen=1}
             p && n<25 {print; n++}
             /^$/ {p=0}' "$f.threads" | cut -c1-200 | sed 's/^/gate-c-rig: │   /'
    fi
    echo "gate-c-rig: └──"
}

declare -A FIRST SECOND RUNS
: > "$OUT/round1.tsv"
for mode in "${FILMS[@]}"; do
    for ((n = 1; n <= REPEAT; n++)); do
        round=1; [ "$REPEAT" -gt 1 ] && round="r$n"
        echo "gate-c-rig: $mode …$([ "$REPEAT" -gt 1 ] && echo " (run $n of $REPEAT)")"
        IFS=$'\t' read -r rc secs verdict < <(attempt "$mode" "$round")
        [ "$n" = 1 ] && FIRST[$mode]="$rc"
        RUNS[$mode]="${RUNS[$mode]:-}$rc"
        printf '%s\t%s\t%s\t%s\n' "$mode" "$rc" "$secs" "$verdict" >> "$OUT/round1.tsv"
        echo "gate-c-rig: $mode rc=$rc in ${secs}s — ${verdict:-no result}"
        [ "$rc" = 0 ] || explain "$mode" "$round"
    done
done

if [ "$RETRY" = 1 ]; then
        : > "$OUT/round2.tsv"
    for mode in "${FILMS[@]}"; do
        [ "${FIRST[$mode]}" = 1 ] || continue
        echo "gate-c-rig: $mode failed — running it once more (flake policy)"
        IFS=$'\t' read -r rc secs verdict < <(attempt "$mode" 2)
        SECOND[$mode]="$rc"
        printf '%s\t%s\t%s\t%s\n' "$mode" "$rc" "$secs" "$verdict" >> "$OUT/round2.tsv"
        echo "gate-c-rig: $mode (again) rc=$rc in ${secs}s — ${verdict:-no result}"
        [ "$rc" = 0 ] || explain "$mode" 2
    done
fi

echo
echo "=== RIG FILMS on Minecraft $MC_T (commit ${COMMIT:0:8}$([ "$DIRTY" = true ] && echo ', DIRTY tree')) ==="
EXIT=0
for mode in "${FILMS[@]}"; do
    if [ "$REPEAT" -gt 1 ]; then
        runs="${RUNS[$mode]}"; ok="${runs//[!0]/}"
        if [ "${#ok}" = "$REPEAT" ]; then v="PASS $REPEAT of $REPEAT in a row"
        elif [ -n "${runs//[01]/}" ]; then v="COULD NOT RUN in some runs (rc per run: $runs) — see $OUT/$mode.*.log"; EXIT=2
        else v="FAIL — passed ${#ok} of $REPEAT (rc per run: $runs)"; [ "$EXIT" = 2 ] || EXIT=1; fi
        printf '  %-18s %s\n' "$mode" "$v"
        continue
    fi
    a="${FIRST[$mode]}"; b="${SECOND[$mode]:-}"
    case "$a:$b" in
        0:) v="PASS" ;;
        1:0) v="PASS, FLAKY — failed, then passed its retry (first attempt: $(head -1 "$OUT/$mode.1.result" 2>/dev/null | cut -c1-200))"
             # passes (the flake policy above), but never silently: a warning on the run, the explanation in the log
             [ -n "${GITHUB_ACTIONS:-}" ] && echo "::warning title=Gate C flaky film ${mode}::${mode} failed, then passed its retry: $(head -1 "$OUT/$mode.1.result" 2>/dev/null | cut -c1-200 | tr -d '\r')" ;;
        1:1|1:) v="FAIL"; [ "$EXIT" = 2 ] || EXIT=1 ;;
        *) v="COULD NOT RUN (rc $a${b:+/$b}) — see $OUT/$mode.*.log"; EXIT=2 ;;
    esac
    printf '  %-18s %s\n' "$mode" "$v"
done
echo "logs: $OUT"
exit "$EXIT"
