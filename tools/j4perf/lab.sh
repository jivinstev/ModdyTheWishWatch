#!/usr/bin/env bash
# ─────────────────────────────────────────────────────────────────────────────
# tools/j4perf/lab.sh — what a detailed creature's J4 drawing costs a frame, counted with no client (docs/MESH_CREATURES.md,
# "Measuring J4's cost").
#
#   tools/j4perf/lab.sh build JOB OUT [-Dtris=FILE]   pack a kept job's creature into J3 + J4 in OUT, with this
#                                                     checkout's own triangle cut (or FILE's triangles)
#   tools/j4perf/lab.sh score OUT ARM IMGDIR [-D…]    one JSON line a view: map reads, tree nodes, triangle tests at 720p,
#                                                     holes and colour error against the exact mesh (-Dpose=head:15)
#   tools/j4perf/cmp.py A.jsonl B.jsonl               B against A, view by view
#
# JOB is a job folder kept by `MeshPipeline --keep` (it holds work/HQ-<id>/ and rig/out/ingame__mesh__<id>.json).
# MAPCOLOR (env, required for build and copied into OUT): a world's moddy-meshes/mapcolor.json, the client's map colours.
# Compiles the lab against build/classes/java/main, so run `./gradlew compileJava` first; an A/B of two cuts is the
# same JOB built from two checkouts (or with -Dtris).
# ─────────────────────────────────────────────────────────────────────────────
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
CLASSES="$ROOT/build/classes/java/main"
[ -d "$CLASSES" ] || { echo "lab.sh: no $CLASSES; run ./gradlew compileJava first" >&2; exit 2; }
GSON="$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2" -name 'gson-2.*.jar' 2>/dev/null | sort | tail -1)"
[ -n "$GSON" ] || { echo "lab.sh: no gson jar in the Gradle cache; run ./gradlew compileJava first" >&2; exit 2; }
LAB="$ROOT/build/j4perf/classes"
mkdir -p "$LAB"
javac -nowarn -d "$LAB" -cp "$CLASSES:$GSON" "$ROOT/tools/j4perf/J4Lab.java"
CP="$LAB:$CLASSES:$GSON"
cmd="${1:-}"; shift || true
case "$cmd" in
    build)
        job="$1"; out="$2"; shift 2
        [ -n "${MAPCOLOR:-}" ] || { echo "lab.sh: set MAPCOLOR=<world>/moddy-meshes/mapcolor.json" >&2; exit 2; }
        work="$(ls -d "$job"/work/HQ-* | head -1)"
        id="${work##*/HQ-}"
        java -Xmx4g "$@" -cp "$CP" com.moddingfromamod.species.mesh.J4Lab build "$work" \
            "$job/rig/out/ingame__mesh__$id.json" "$MAPCOLOR" "$out" "${LABEL:-HQ-$id}"
        cp "$MAPCOLOR" "$out/mapcolor.json" ;;
    score)
        out="$1"; arm="$2"; img="$3"; shift 3
        java -Xmx4g "$@" -cp "$CP" com.moddingfromamod.species.mesh.J4Lab score "$out" "$arm" "$img" ;;
    *) sed -n '3,16p' "$0" | sed 's/^# \{0,1\}//' >&2; exit 2 ;;
esac
