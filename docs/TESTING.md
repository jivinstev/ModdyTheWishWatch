# Writing tests that don't flake, and fixing one that does

Two parts. Read part 1 before you write a test: one screen, one line per rule, each naming the helper to use. Read
part 2 when a test is flaky. Rules marked ⚙ are enforced by a Gate A check.

Why it matters: in a month of flake fixes here and in the projects that build on this one, about half were one shape,
**a test (or the product) looking at more than this test made**: other tests' leftovers, a global count, a wish
another test left running. The rules that held were the ones a check enforces; prose alone was broken again and again
after it was written.

## How Gate B runs, in four facts

- **One world, one JVM, about an hour.** Every test's plot is a cell of one grid (14 blocks apart in X, 16 in Z, from a
  random origin up to about 15 million blocks out, so a far coordinate in a message is the plot, not a teleport).
- **Batches run one after another, in an order that changes every run; tests inside a batch run at once** and share
  every static.
- **Between batches the harness puts the shared world back** (`testing/CleanSlate`): live wishes, datapacks, creature
  and item designs, items, buildings, taught buttons, talked-about mobs, events still playing and loose mobs that a batch left are gone before
  the next one starts, and a `[gt-leftover]` line names the batch that left them. It does not clear blocks, scores,
  players' own settings or a static of yours, and it cannot help two tests of one batch.
- **Every timeout is also a wall-clock floor** (`GameTestWallClockMixin`: at least `timeoutTicks × 50 ms`, at most
  60 s). A test that fails at exactly that floor waited the whole time for something that never happened.

## The seven ways a test here goes flaky

From every recorded flake of a month (about 60 tests). The first theme is the biggest by far.

| theme | what it looked like | what stops it now |
|---|---|---|
| **Somebody else's leftovers** | a rule refused for a datapack another test made; 60 KB of other tests' creatures in a reply; "the wolf he was talking about is gone" | `CleanSlate` between batches; rules 1 to 6 within one |
| **A real bug that needs company** | a creature never came to its maker while another wish was in flight | stage the stranger (rule 2): a flake is a bug report until you know better |
| **A mob that cannot get there** | the foe stood in the plot's barrier wall | `PlotFit` (rule 9) |
| **Waiting for what never happens** | fails at exactly 30, 45 or 60 s | rules 7 and 8: say why it never happened |
| **Real terrain, real position** | landed 4 blocks off, "within 2" expected | assert what the product promises, not what one plot gave (rule 14) |
| **Too early** | the pack was not live yet | rule 13 |
| **Too late** | the cows were made, then a building landed on them, and a busy machine looked after that | check each thing while it is there and remember it was seen |

**A new test is born clean.** A pull request that adds or edits a GameTest class runs it on two more servers, and a test
there that fails once and passes once makes the pull request red, though the same flake in a class it did not touch does
not ([`docs/GATE_B.md`](GATE_B.md)). New tests used to be about five times as likely to flake as old ones.

## Part 1: writing a test

**Every test**

1. **Look only at what this test made.** Snapshot ids before the action and count only new ones; ask about your own
   id (`LiveFitWatch.indexes(uuid)`, not `watched() == 0`); count by your own plot or provenance, never "every X
   within N blocks" or "the index is empty". A decision about "his things" uses `WatchSnapshot.creationsMadeBy`,
   never the display list `creationsFor` ⚙ (`SourceRuleSweepTest`). (#251, #329, #347)
2. **Stage the stranger yourself, as a permanent control.** A cow you do not own, an ownerless thing, a block at a
   neighbour's offset, a wish you did not submit. Make it *newer* than your subject and past any cap, or it proves
   nothing. The leaky version of the assertion then goes red every run.
3. **Undo on every ending.** `MockPlayerNetwork.afterTest(helper, …)` runs on pass, fail and timeout; a test that changes shared state registers
   its cleanup there ⚙. Cleanup inside a `succeedWhen` lambda runs only on success. A reset restores the default, never
   `ForTest(null)` ⚙ (both `SourceRuleSweepTest`). A listener is a static nested class you can unregister, never an
   anonymous one ⚙ (`SourceRuleSweepTest`): an anonymous listener outlives its test and the heap grows until the run
   dies.
4. **Use the per-test seams.** Species `SpeciesForTest.put` ⚙ (`SpeciesCleanupRuleTest`); events
   `EventsForTest.endsWithTheTest`; builds `BuilderMakeGameTest.takeDownWhenDone`; your own wish `Marshal.forTest`;
   a make without the pillar's rise `NoRiseForTest.forPlayer` (per player: a global switch, saved and restored by
   overlapping tests, once stayed off and left every later reveal test waiting out its timeout).
   Never wipe a global ⚙ (`SourceRuleSweepTest`). A test that wants an empty table calls that table's test method
   (e.g. `EntityHandles.clearTable()`), not a `clear()` meant for world close.
5. **Bind the player and the wish explicitly.** "The current wish", "the child" and "the first player" fall back to
   whatever another test left. Use your own `marshal.submit` + `assign`, or
   `MockPlayerNetwork.inLevel(helper, name)` with a name of your own.
6. **Ids never come from world values or clocks.** Not game time, not a position, not `nanoTime() % N`: a fixed
   prefix plus a counter, `testing/TestIds.id(prefix)` ⚙ (`SourceRuleSweepTest`). (A `…_<gameTime>` id once read as a
   product suffix and was stripped.)
7. **Wait on the thing, not on tick N.** `startSequence().thenWaitUntil(...)` or `RealTime.succeedWhen` ⚙
   (`runAfterDelay` must not wait for a job). Wait for setup to have APPLIED (a function loaded, chunks ticking, a
   pose settled) before you act. Evidence that lives a few ticks (a bolt, a fire) is watched on every tick with
   `testing/Witness`, not by a poller that may look too late.
8. **Fail fast once the verdict is final.** A check that can no longer pass polls to the wall-clock floor and reports
   only its last tick. Record the first failing clause and fail then, naming every value.

**GameTests with entities or AI**

9. **Pin what you only move, with margins wider than the slack.** Strip random spawn gear; set the time of day. A
   distance band's margin must exceed the hold's tolerance (#346). To stop a mob wandering, remove its goals and keep
   `FloatGoal`: on 1.21.8 a `NoAI` mob is not moved by velocity either. Never poll an AI mob for thousands of ticks.
   A mob you put beside another goes through `testing/PlotFit`: 3 blocks east of a creature that wandered is often inside
   the plot's barrier wall, where it can be seen and never reached.
10. **Re-resolve a sampled entity every sample.** A rebuild (a species edit, a rig rebuild) replaces the entity; the
    object you held is sampled forever.
11. **Judge the product's own decision through a seam, not your guess at the scene.** The level and AI tick first,
    then your `onEachTick`/`succeedWhen`, then `ServerTickEvent.Post`. "Moving" is velocity or travel, never a
    pending path (#346).

**Wish and pipeline GameTests**

12. **Every wish you start ends with your test.** `TestHygiene` finishes runs your body's thread submitted; anything a
    driver thread, listener or `runAfterDelay` submits is yours to finish. A wish still live when your test ends is
    logged `[gt-hygiene]` and recorded as `leakedLiveWish` in the run record, naming your test. Start an async make once
    (`AtomicBoolean.compareAndSet`), never on "not busy and no result yet" (#251).

**Datapack-dependent GameTests**

13. **Act only once your pack is live.** Before you throw, place or trigger, wait for
    `server.getFunctions().get(fn).isPresent()`. A one-shot that fires early is lost; no timeout recovers it (#344).

**Tests that build or place things in the world**

14. **Stay inside your 9×9×9, or own a site.** A search or count wider than about 7 blocks reaches a neighbour. Use a
    `TestPlots` site ⚙ (`TestPlotsTest`), or clear the box and **assert the premise** ("nothing near is safe", "no
    water within 4") naming what was found. Everything you place outside the structure, fluids included, comes down in
    `afterTest`. Staging outside the structure may land in an unloaded chunk.

**Gate A unit tests with time or concurrency**

15. **Inject the clock; measure CPU time or a count, never a wall-clock budget.** Prove a race with latches or fake
    futures and a queue you run by hand (`DatapackReloadFollowUpTest`, `MakeFactsReadersRaceTest`), not with reruns.
    A coalesced or deferred action carries the union of every waiting request, computed when it runs.

**Gate C rig films**

16. **Shoot only when the client agrees with the server**: light (#257), chunk meshes (#213) and pose. Drive a look in
    `ServerTickEvent.Pre`. Judge after two readings agree. A control that reads zero is INDETERMINATE, never a FAIL
    (#253). Every reference frame (the empty stage, a pose the later frames are measured against) is taken through
    `ClientHarness.settledStage` / `settledFrame`, never after a fixed number of ticks ⚙ (`ReferenceFrameRuleTest`): a
    camera that sees ground at the edge of its view keeps drawing far chunks after the subject has spawned, later on a
    slower runner or a newer Minecraft.

## Part 2: fixing a flaky test in one pass

The first guess was usually "load" or "the tick budget", and it was usually wrong: a busy run changes *which* test ran
before yours, not how fast your subject works. Work in this order.

### 1. Collect the evidence (minutes, nothing re-run)

- `python3 tools/gate/gate.py report --data <gate-data checkout>`: flaky (passed and failed at one tree), how often,
  since when. A test that failed twice in one pull request and then changed is not a flake.
- **Split the failures by message.** One test can carry two mechanisms.
- Each run record (`runs/…json.gz`) has, per test: the full failure message, `seconds` (compare with the wall-clock
  floor), `batch`, `batchIndex` and plot origin, and `retries[]`.
- The job console carries the server-log excerpt of every failed or flaky test, with the `[gt-batch]` lines of the
  batches before it (`gh api repos/<owner>/<repo>/actions/jobs/<id>/logs`); the full `run.log` is in the run's
  artifact. Markers: `[gt-hygiene]` (a leaked wish), `[gt-leftover]` (what a batch left; `cleanslate=off` in
  `-Ptestprops` keeps it, to reproduce a leftover flake), `[gt-wallclock]` (held to the floor), `GATE B STALL:`,
  `rig animator failed for`.

### 2. Read the signature

| signature | likely cause | first check |
|---|---|---|
| the message names something you never made (another test's words, extra UUIDs, `grass_block`) | a leftover or a global read | stage that leftover in the test: red every time? |
| another test's wish text in your message; many unrelated reds in one run | a leaked live wish read as "the current run" | sort the run's failures by time; the first is the leaker; grep `[gt-hygiene]` |
| fails at exactly 30.00 / 45.00 / 60.0 s | the thing never happened; not short of ticks | find why it never happened; do not raise `timeoutTicks` |
| fails within a tick or two of its own delay | a verdict before the event or before setup applied | does it wait on the event, or on N ticks? |
| off by exactly one product step (10°, 24°) | tick phase: the test and the product read at different moments | which event writes the value, which reads it? |
| a list of exactly 64 or 500; everything refused late in a run | a capped collection or a drifting tally | count the collection; compare a counter with a census |
| a datapack action never happens; "switched off again" | a pack not live when it fired | was the function present at that moment? |
| a distance or count just past a threshold, AI mob involved | drift, or a margin thinner than the hold | per-tick trace; pin the subject |
| fails only in long runs; a 6-digit number in an id | an id derived from game time | recompute at that game time |
| a rig film's "floor" (the same frame shot twice) above 0, or a subject box larger than the subject; one version or one runner only | the world still drawing (far chunks at the frame's edge) when the reference was shot | diff the reference against the next frame and look where the changed pixels sit; take the reference settled (rule 16) |

Two misreadings that cost whole sessions: vanilla's `Expected X to be A, was B` (check against the call which side is
the actual value), and "passes alone" (the retry runs alone in a fresh world, so every leftover flake passes there).

### 3. Prove it red, then fix it in place

- **A fix comes with a test that is red without it, every time, for the stated reason.** Plant the polluter or force
  the race (latches, fake futures, a one-shot hook in the exact tick phase). Read the failure text and the run counts
  to confirm the test ran and failed for that reason. "It passed 20 times" is not a red reproduction.
- **Fix the cause in place**: scope the assertion, own the space, bind the identity, wait on the condition, undo in
  `afterTest`. When the flake exposed a product bug, fix the product, then run the other tests that measure the same
  quantity.
- Run only the affected classes, a bounded number of times:
  `python3 tools/gate/gate.py run --classes A,B --repeat N --no-retry --out DIR`. Never loop the whole tier.
- Remove the register row in the fixing pull request and say in it what was run and how many times.

### 4. Last resort: a longer timeout or an own batch

Allowed only with a written justification in the pull request: why the subject genuinely needs that much real time,
or which shared slot forces isolation. Evidence that widening does not fix "never": #255 raised two tests' timeouts
whose failures sat at exactly their 30 s and 45 s floors; the cause was a datapack reload race (#344), and with it
fixed the measured activation was under 3 s and the original timeouts were restored. When you cannot reproduce, make
the failure message name its cause next time (the subject's state, what else stood there, which path decided), and
leave the test in the gate.
