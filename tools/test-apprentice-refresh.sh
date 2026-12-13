#!/usr/bin/env bash
# test-apprentice-refresh.sh — the refresh's ORDER and its promise: the fingerprint is recorded LAST, so a
# refresh that stopped halfway leaves ApprenticeTreeFingerprintTest red; a re-run resumes and skips what finished.
# Free: every step is a stand-in (APPRENTICE_REFRESH_FAKE); no model, no Gradle. Run by tools/ratchet.sh and CI's
# static screen.
# shellcheck disable=SC2016,SC2034   # the checks are eval'd strings, on purpose
set -euo pipefail
cd "$(dirname "$0")/.."
T="$(mktemp -d)" || exit 1; trap 'rm -rf "$T"' EXIT
FAILED=0
check() { if eval "$2"; then echo "ok   $1"; else echo "FAIL $1"; FAILED=1; fi; }

cat > "$T/fake" <<'FAKE'
#!/usr/bin/env bash
# a stand-in step: logs its name; fails when told to; "fingerprint" records, as the real one does
echo "$1" >> "$T_LOG"
if [ "$1" = "${T_FAIL_AT:-}" ]; then exit 1; fi
if [ "$1" = fingerprint ]; then echo new > "$T_RECORDED"; fi
FAKE
chmod +x "$T/fake"
export T_LOG="$T/log" T_RECORDED="$T/tree-fingerprint.json"
export APPRENTICE_REFRESH_FAKE="$T/fake" APPRENTICE_REFRESH_STATE="$T/state" APPRENTICE_REFRESH_FAKE_HASH=abc123
echo old > "$T_RECORDED"

# 1. Interrupted at the retrain: non-zero, and the recorded fingerprint is untouched.
: > "$T_LOG"
if T_FAIL_AT=train ./tools/apprentice-refresh.sh >"$T/out1" 2>&1; then RC=0; else RC=$?; fi
check "a refresh that fails at a step exits non-zero" '[ "$RC" = 1 ]'
check "and the fingerprint is NOT recorded (Gate A stays red)" '[ "$(cat "$T_RECORDED")" = old ]'
check "it stopped AT that step" '[ "$(tr "\n" " " < "$T_LOG")" = "tree examples varied corpus train " ]'
check "and says so" 'grep -q "STOPPED at .train." "$T/out1" && grep -q "NOT recorded" "$T/out1"'

# 2. Run again: finished steps are skipped, the rest run, the fingerprint is last.
: > "$T_LOG"
./tools/apprentice-refresh.sh >"$T/out2" 2>&1
check "a re-run skips what finished and runs the rest, in order" '[ "$(tr "\n" " " < "$T_LOG")" = "tree train fixture standins measure fingerprint " ]'
check "the fingerprint is the LAST step" '[ "$(tail -n 1 "$T_LOG")" = fingerprint ]'
check "and only then is it recorded" '[ "$(cat "$T_RECORDED")" = new ]'
check "it says what the model calls cost" 'grep -q "Model calls cost" "$T/out2"'

# 3. A floor-rule block (the measure step fails) also leaves the fingerprint alone.
echo old > "$T_RECORDED"; rm -rf "$T/state"; : > "$T_LOG"
if T_FAIL_AT=measure ./tools/apprentice-refresh.sh >"$T/out3" 2>&1; then RC=0; else RC=$?; fi
check "a blocked measure stops before the fingerprint" '[ "$RC" = 1 ] && [ "$(cat "$T_RECORDED")" = old ] && ! grep -qx fingerprint "$T_LOG"'

# 4. --from runs that step and the later ones again; a different tree starts from nothing.
: > "$T_LOG"
./tools/apprentice-refresh.sh --from fixture >/dev/null 2>&1
check "--from STEP runs it and everything after it" '[ "$(tr "\n" " " < "$T_LOG")" = "tree fixture standins measure fingerprint " ]'
: > "$T_LOG"
APPRENTICE_REFRESH_FAKE_HASH=other ./tools/apprentice-refresh.sh >/dev/null 2>&1
check "another tree runs every step" '[ "$(wc -l < "$T_LOG")" = 9 ]'
check "an unknown step is refused" '! ./tools/apprentice-refresh.sh --from nope >/dev/null 2>&1'

# 5. A command that fails INSIDE a step fails the step, even when later commands of that step would succeed. (The
#    first real run recorded the fingerprint over a floor-rule block: the block was a middle command of `measure`.)
unset APPRENTICE_REFRESH_FAKE
cat > "$T/overrides" <<'OVR'
for s in tree examples varied corpus train fixture standins; do eval "step_$s() { echo $s >> \"\$T_LOG\"; }"; done
step_measure() { echo measure >> "$T_LOG"; false; echo after-the-block >> "$T_LOG"; }
step_fingerprint() { echo fingerprint >> "$T_LOG"; echo new > "$T_RECORDED"; }
OVR
echo old > "$T_RECORDED"; rm -rf "$T/state"; : > "$T_LOG"
if APPRENTICE_REFRESH_OVERRIDES="$T/overrides" ./tools/apprentice-refresh.sh >"$T/out5" 2>&1; then RC=0; else RC=$?; fi
check "a failing command in the MIDDLE of a step stops the refresh" '[ "$RC" = 1 ] && ! grep -q after-the-block "$T_LOG" && ! grep -qx fingerprint "$T_LOG"'
check "and the fingerprint is not recorded" '[ "$(cat "$T_RECORDED")" = old ]'

# 6. The examples step drops a clause that names an animal its pick is not about ("like a cheetah" on a
# speed pick), keeps one its pick IS about, and does not see "cat" inside "scatter".
NOA() { python3 -c 'import importlib.util,sys; s=importlib.util.spec_from_file_location("L","tools/apprentice-layer.py"); L=importlib.util.module_from_spec(s); s.loader.exec_module(L); print(",".join(L.names_other_animal(sys.argv[1], sys.argv[2])))' "$1" "$2"; }
check "an example comparing a speed to a cheetah is dropped" '[ "$(NOA "runs like a cheetah" "speed=3 Fast")" = cheetah ]'
check "a plural counts" '[ "$(NOA "as quick as rabbits" "speed=3 Fast")" = rabbit ]'
check "an example about the pick's own animal is kept" '[ -z "$(NOA "a pack of wolves with it" "from=species/wolf Wolf wolf")" ]'
check "a word that only contains an animal is not one" '[ -z "$(NOA "a scatter of leaves" "power:x Leaves")" ]'
check "the compare style no longer asks for an animal" 'grep -q "never to a real" tools/apprentice-layer.py && ! grep -q "comparing it to an animal" tools/apprentice-layer.py'

if [ "$FAILED" = 0 ]; then echo "all apprentice-refresh checks pass"; else echo "apprentice-refresh checks FAILED"; exit 1; fi
