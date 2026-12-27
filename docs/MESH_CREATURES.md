# Detailed (mesh) creatures: how they work, how to run them, and what not to break

**Read this before changing anything under `src/main/java/com/moddingfromamod/species/mesh/` (its `draw/` package
draws the creature: `MeshFollow`, `J4MapFrames`, `MeshAudience`), `meshpack/` or `mixin/UnsentDisplayMixin`, and before
proposing a speed-up.**

## What a player gets
A player who EXPLICITLY asks for detail ("a really detailed wolf", "a realistic dragon", the Builder's **Detail:
Detailed**, the Apprentice's "a really detailed fox") gets a creature drawn as a real 3D model of about 2,200-3,300 triangles
instead of boxes. The model is animated by a 6-10 bone skeleton: it walks, turns, attacks, is hurt and dies like any
wished creature. Every other creature wish stays the fast box sculpt. The detailed one takes about 90 s (fast: a few
seconds), and the wait bar names the real steps ("Imagining...", "Sculpting ... in 3D...", "Teaching ... to walk...",
"Bringing ... into Minecraft...").

It is made on the player's **own Muse Code subscription** (Ember and Muse Code's 3D tool), so it needs the Magician
on with Muse Code: the Magician setup's **Use my Muse Code subscription** (or any picks where the wish model or the
helper model is a Muse model paid by subscription). The 3D session itself always runs on that subscription (the job
removes `MUSE_API_KEY` from its processes), and it never calls Spark.

Its two smaller model calls are HELPER calls, so they follow the helper pick like every other helper job
(`config/HelperRoute`): the body description (`helper.route.meshDescribe`, `MeshDescribe`) and the reference-picture
search for a named character (`helper.route.meshPicture`, `MeshPictureRace`).
- With the Magician's picks in charge, they call only what the helper pick and `magician.cheapFallback` name: Ember on
  the Muse Code sign-in, Ember on `MUSE_API_KEY` (given to `muse exec --api-key-stdin` on its stdin, never on the
  command line), or the pinned Haiku on the Claude CLI.
- The picture search is Ember's alone (a web search and a contact-sheet pick inside `muse exec`), so it runs on the
  route's first Muse step it can use; a route with none (a Claude-only helper pick) skips it and the creature is made
  from the wish's words. The description runs on any step, Haiku included (the picture in its message).
- With no picks in charge (a dedicated server), both are Ember on the Muse Code sign-in and nothing else, as before;
  `helper.route.meshDescribe` / `meshPicture` in the server's file may set them otherwise.

Stock Java clients draw it, with no mod on the client and no pack reload mid-session:
- **J3**: the mesh as item models in a join pack, drawn by the client's own item shader with our code added. Used for
  every mesh that existed when the player joined.
- **J4**: the mesh as map pixels in invisible item frames, ray-cast by the client's own text shader with our code
  added. Used for a mesh made after the player joined (no new pack needed), until their next join.

`species/mesh/draw/MeshAudience` decides per player.

## Turning it on
- **Single-player and LAN:** the server runs inside the player's game, so the host's client is handed the shader pack
  and the bundles as LOCAL packs, by file, as a world's own pack is (`client/HostPacks`): no HTTP and no "this server
  needs a resource pack" prompt on his own world. ⚠ A prompt left open is a pause screen, and a paused world never
  draws the creature (the first single-player run did exactly that: the mesh was learned and never attached). A LAN
  guest is sent the packs over HTTP like any other player.
- **Turning it on in single-player and LAN:** on by itself when the Magician is on with a Muse model on its subscription
  (`MeshJob.decide`). Muse Code must be installed (`muse` on the PATH or `~/.local/bin/muse`) and signed in, which the
  Magician setup already checks. Detailed creatures turned on in a running world start the next time the world is
  opened: the shader pack is pushed when a player joins, so until then the maker answers "not now" and the creature is
  the fast one.
- **The switch:** `-Dmoddingfromamod.hqmesh=auto|on|off` (default `auto`). `on` makes detailed creatures whatever the
  picks say (a server operator who set Muse Code up for it); `off` never.
- With the Magician off nothing starts and nothing is called (`MagicianOffTest`).

## The pieces, in the order a wish runs them
| step | where | what |
|---|---|---|
| 1 | `sculpt_creature quality:"high"` | the agent (or the Builder's Detail tile, or the Apprentice's words) asks; fast is the default |
| 2 | `species/DetailedCreatures` | the core calls the maker off the server thread (4 min cap, stop-aware); no maker or a failure = the fast creature, and the player is told. A plug-in's maker comes first; else Moddy's own, `species/mesh/MeshMaker`, when `MeshJob.enabled()` |
| 3 | `MeshMaker` + `MeshJob` | takes its place in line (`MeshQueue`: at most two jobs at once), runs the job (`MeshPipeline`) on a thread of its own and tails its progress file into the bar (0-97%); on stop or at 225 s ends it (its Muse processes killed, the job stopped at its next step) |
| 4 | `MeshPipeline` | picture (a named CHARACTER only: the picture race, `MeshPictureRace`; no clean picture = from the wish's words) → ONE Muse Code session, Ember + its 3D tool: a neutral redraw and a GLB (~45 s) → keep the main piece (`MeshClean`) → box fit (`MeshFit`) → parts (`MeshParts`: one Ember describe, `MeshDescribe`, then geometry and logic) → game steps (`MeshGameSteps`; the one-piece check runs the core's `SculptConnectivity` in process) and rig (`MeshRig`). Then motion (`rig/RigEval`, the core's own classes, the shape read uncapped) → triangles (`MeshTriangles`) → limb weights, axes and clips (`MeshCreature`) → J3 and J4 data (`MeshPacks`) |
| 5 | `MeshSkeleton` | one box per moving part (the rig that spawns); the full fit is returned as `full_shape`, which chooses the carrier |
| 6 | `MeshStore` | `<world>/moddy-meshes/<species>_<hex>/` (sculpt, skeleton, info, j4, j3, provenance with the step times) + `index.json` |
| 7 | `MeshLive` | learns the mesh (J4 maps, J3 attachment BY SPECIES), builds the shader pack at start (`MeshShaderPack`), republishes the join bundles |
| 8 | `draw/MeshFollow`, `draw/J4MapFrames`, `mixin/UnsentDisplayMixin` | each frame of the rig poses the J3 parts / J4 ring; each player is sent only their form |
| 9 | `MeshBundles`, `pack/BundlePolicy` | join packs: ONE constant shader pack + stable bundles of the meshes this world uses ("Join packs" below). Pushed at join through the core's pack host; the HOST of a single-player or LAN world is handed them as local packs instead (`client/HostPacks`), by file, with no prompt |

Each step is a Java port of the Python prototype it was proven in, held to that prototype's own output by its test
(`MeshCleanTest`, `MeshFitTest`, `MeshPartsTest`, `MeshGameStepsTest`, `MeshPacksTest`; fixtures under
`src/test/resources/mesh/`). The triangle cut is the exception: it no longer matches the prototype (below), and
`MeshTrianglesTest` holds it to its properties instead. Where the Python broke a TIE by its set order, the parts step and the rig take the
NEAREST PIVOT (`MeshRigTieTest`). `MeshPipelineTest` drives the whole job with a fake Muse.

## How the triangles are cut (`MeshTriangles.v9`)

Shape first, colour after. Small contrasting patches (eyes, buttons, quills: `MeshPlanes.features`) are kept whole; the
rest of the body is cut ONCE to `BODY` = 2,200 triangles with its outline kept, so the mesh stays closed against the
kept patches (where a model's patches meet its body along edges three or more triangles share, a few seams can
still open: 0-5 open edges on the test creatures, against 4-73 for the old cut, `MeshTrianglesTest`); then every triangle takes the colour of the nearest original surface. A creature is therefore 2,200
triangles plus its feature faces: about 2,200-2,600 for most, up to about 3,300 for one with many kept patches (quills,
gloves, a cap). Why not less: below about 2,000 body triangles a thin arm is cut to a
sliver. Why not by colour region (the cut until 2026-12): each region cut on its own to a share by surface area with its
outline locked gave a small rounded patch the 24-triangle floor (a hair tuft or a cap came out a cone) and spent a
speckled hide's budget tracing colour outlines. Measured on 18 creatures, side by side with the original model.

Known gap: a hide speckled with many tiny contrasting patches (a mossy shell) makes hundreds of feature patches, whose
kept outlines freeze the body around them, so it stays near 4,900 triangles and its legs come out thin. Letting the
outline move fixes the count and opens seams against the kept patches (hundreds of open edges), so it is not done.

## Join packs: only what this world uses, in stable bundles
The join bundles follow the core's ONE pack policy, `pack/BundlePolicy` (pure, Gate A: `BundlePolicyTest`); any other
platform's join packs plan with the same class and their own numbers (a pure library, not a hook).
`MeshBundles` holds Java's: 16 meshes a closed bundle (`-Dmoddingfromamod.meshBundle`), a 30-day window
(`-Dmoddingfromamod.meshWindowDays`).
- **What is offered: only the meshes this world uses.** A mesh is used when it is made, reused, or worn by a creature in
  a loaded part of the world (`MeshFollow` attaching it calls `MeshLive.used`). `<store>/used.txt` keeps each mesh's
  last day; a mesh not used for the window leaves the join packs (never the store: its files stay, so a creature that
  comes back is drawn, as J4 until the next join, and is offered again).
- **What must be in the pack, and what loads at runtime.** J3 is triangles as item models: it needs the pack. J4 is map
  pixels sent while the player plays: no pack, so it loads at once. So a mesh outside the bundles is never invisible,
  only J4 (`MeshAudience`). A mesh with no J3 pieces is J4 only and never bundled. (A platform with no runtime form
  bundles everything it offers.)
- **Stable bundles.** Closed bundles never change while anybody plays; one recent bundle takes new meshes and closes as
  it is when full; a closed bundle more than half of whose meshes are no longer offered is opened up only when nobody is
  on (at start, or a publish while the server is empty), and the folders no longer in the plan are deleted then. A
  bundle is named by its content (`packs/bundle-<key>/`, its pack UUID from the key, `packs/plan.txt` the plan), so a
  returning player's client keeps every bundle it already holds and downloads at most the recent one.
- The log says what it offered: `mesh join packs: N of M stored meshes offered (used in this world within 30 days) in
  C closed + R recent bundle(s)`.

## Reuse and forget (a named character)
A second wish for the same named character reuses its finished work, and anyone may make Moddy forget it.
- **What is kept, by a recorded link.** Each writer records what it wrote in the character's link,
  `<reference cache>/links/<key>.json` (`reference/CharacterLinks`): the looked-up facts (`<key>.json`), the checked
  description (`briefs/<mode>-<key>.txt`), the detailed job's reference picture (`pictures/<key>.png`, kept by
  `MeshKeptPicture` when the search finds a clean one) and, per world, the finished mesh a later wish may reuse.
- **Reuse.** `MeshMaker` gives a wish for a character whose link names a mesh this world's store holds that mesh at once:
  no job and no place in line; the new creature's species is a second row for the same mesh (`MeshStore.addSpecies`).
  A character whose picture is kept skips the picture search.
- **Forget: `/moddy forget <character>`** (anyone; bare, it lists the characters Moddy remembers). It deletes exactly
  the files the link names, the link (and so the reuse link), and the name's in-memory classifications
  (`CharacterResolver`, by their recorded answer). The next wish for it runs every step again. It never deletes a mesh:
  a creature already standing keeps drawing (`MeshForgetGameTest`), and the mesh leaves the join packs only once nothing
  in the world has used it for the window.
- **"Make him again" is forget and remake**: when the player's own recent wish named the character, the forget's answer
  carries a link that wishes those words again, made from scratch.
- Tests: `CharacterLinksTest` (linked as written; forget leaves nothing and never deletes outside the cache),
  `MeshPipelineTest.aCharactersPictureIsKeptUntilItIsForgottenThenEveryStepRunsAgain`,
  `MeshBundlesTest.aSecondWishReusesTheMeshUntilTheCharacterIsForgotten`, `CharacterForgetTest`.

## The shader pack: only our code, on the client's own shaders
A detailed creature is drawn by two of the client's own shaders with sections of ours added (`meshpack/j3.glsl`,
`j4.vsh.glsl`, `j4.fsh.glsl`). `MeshShaderPack.patchJ3`/`patchJ4` rename the vanilla `main` and add one that runs it
first, then ours; every vertex and pixel that is not a detailed creature's is drawn exactly as vanilla draws it.
Mojang's shaders are never committed here.
- **Single-player / a LAN host:** the vanilla shaders come from the installed client
  (`species/mesh/client/InstalledShaders`, its built-in resources, never a resource pack): no network.
- **A dedicated server** (no client files): each client version's two shaders are fetched from Mojang once (the
  client jar read by byte ranges, each entry checked against its CRC-32, else the whole jar against Mojang's sha1) and
  cached in `~/.cache/moddy/vanilla-core/<version>/` (`-Dmoddingfromamod.meshVanillaCore`). The server's own version
  and the newer clients a version proxy may bring (26.2, 26.3) are fetched; `-Dmoddingfromamod.meshClients=` names
  them. A version it could not fetch is an ERROR in the log (`built the mesh shader pack … WITHOUT [26.2]`), because
  those clients would see flat maps.
- **Every client version is a shader dialect** (`MeshShaderPack.Dialect`): the base (1.21.x) and an overlay per newer
  one (`v26_2`, `v26_3`): what its shaders are called, `#moj_import` or `#include`, whether varyings need locations,
  how it reads the light map. Adding a version means a dialect, checked by eye on that client (J3 and J4), with no
  shader errors in its log.

## Run the job by hand (the fastest loop for any improvement)
```bash
./gradlew compileJava
CP="build/classes/java/main:build/resources/main:<gson>:<joml>:<slf4j-api>"   # the jars from ~/.gradle/caches
java -Dmoddingfromamod.hqmesh.sessions=/tmp/hq-sessions -cp "$CP" com.moddingfromamod.species.mesh.MeshPipeline \
  --wish "a really detailed fox" --id fox1 --progress /tmp/fox.p --quota-stop 75 /tmp/out
```
Look at `/tmp/out/<id>/times.json` (seconds per step) and `work/HQ-<id>/`. `--keep` reuses a finished step's files
(`mesh.glb`, `describe.json`), so a change to a late step does not pay for the mesh again. `--named <character>` takes
the picture path. The sessions folder must have no `CLAUDE.md` or `.git` above it, or the job refuses (the Muse
session would load it as rules). `--quota-stop` (stop at that % of the 5-hour window, `MeshQuota`) is for a
development run only; a player's game never sets it, so it makes no extra Muse calls.

In the game: `./gradlew runClient` with the Magician on with Muse Code (or `-Ptestprops="hqmesh=on"`), then wish for "a
really detailed red panda" (a creature the game has no mob for: "a detailed fox" may be granted as the game's own fox).

**The film** (Gate C, run by hand: it costs a real wish and a detailed-creature job): `./tools/client-test.sh
detailedfilm` with `TESTPROPS="agent=on,hqmesh=on,wishb64=<base64 wish>"` wishes in a fresh world, waits for the mesh
and films the creature as the camera circles it (it follows its player, so it walks and turns), then a close-up:
`<sigdir>/frames/` and `closeup.png`. That first film is J4 (made after the player joined). `openworld=<save id>`
(printed in the result) opens that world again with no wish and films it as J3, from the join packs. With
`forget=<character>` the player runs `/moddy forget <character>` once the creature wearing that character's linked
mesh is found, and the film and close-up are shot after it (FAILS if the creature lost its mesh); both modes note the
join packs (`N pack(s) … carrying K of M stored meshes`) at the join and for the next join.

## The drawing code and its tests (`species/mesh/draw/`)
`MeshFollow` learns stored meshes by species and poses the J3 part displays and the J4 pose from the rig every tick;
`J4MapFrames` sends the J4 maps, frames and pose ring to the creature's J4 trackers; `MeshAudience` records each
player's join packs and decides his form. The rules are pure, in `MeshForms` (which form, a part's tag, what a save
brings back stale) and `J4Ring` (the ring's encoding and layout), with Gate A tests (`MeshFormsTest`, `J4RingTest`).
Gate B: `MeshAttachGameTest` (attach by species, a re-made creature's bones) and `MeshDrawGameTest` (a J3 player gets
no maps while a J4 tracker gets the full maps and ring; a new tracker, and one coming back after logging out, gets the
full maps; the join packs decide J3 or J4 until the next join; a save's mesh parts are dropped as they load).
`MeshLive.onLearned` is an internal seam (`docs/EXTENDING.md`): a server that draws meshes for another kind of client
is told of each one learned.

## Guardrails (each one cost a day once)
- **Judge by the game's own code, never a re-implementation.** The motion verdict and the carrier come from the core's
  classes (`rig/RigEval`, `SculptConnectivity` in `MeshGameSteps`). A Python re-implementation of the rig agreed with
  itself and was wrong.
- **Judge a part-finder change by what MOVES.** Ember only DESCRIBES the body (legs, arms, wings, tail, how it stands);
  geometry and logic assign the parts. After ANY rule change in `MeshParts`, re-run the creatures and the motion check
  and compare voxel for voxel; a rule that fixes one creature has broken another more than once.
- **No part cap.** The fitted shape (hundreds of boxes) is read uncapped (`CreatureSculpt.parseShapeParts`); a 64-part
  cut chose a cow as a character's carrier. A cap is a constant to lift, never a limit to design around.
- **No resource-pack push per creature mid-session.** A reload screen in front of a child is not acceptable. Only the
  constant shader pack and full-or-open bundles, at join. A new mesh mid-session is J4.
- **Film as a CREATIVE player, from the side.** A spectator sees the invisible carrier and hit proxies as ghosts, which
  read as a see-through, tilted creature. A top-down camera made a correct wolf look tilted.
- **The 3D session is subscription only; the helper calls follow the helper pick.** The session removes
  `MUSE_API_KEY`/`META_API_KEY`; the describe and picture calls use a key only when their route says so, and only on
  stdin. Never Spark.
- **No Python.** The whole job is Java in the game's own process: a player installs nothing for it.
- **A creature that fell back is not a template.** A stand-in fast creature must never be learned as the button for
  "detailed wolf"; a real animal is a CREATURE, not a named character (only a CHARACTER gets a web picture).
- **Never commit a generated named-character mesh.** Generated meshes live in the world's store.
- **Check J4 CLOSE UP (one to two blocks), not only that it appears.** From 26.x on, the game reverses depth (nearer is
  LARGER). J4 once built each pixel's ray by un-projecting clip z -1 and +1, which that reversal swaps, so every ray
  started behind the creature and each map's "nearest" hit was its far side. The ray now starts at the eye (the game
  draws camera-relative, so the origin) and is turned forward; the written depth follows the client's own mapping,
  read back from a quad drawn at a known depth. A one-map creature would not show it: the mess needs two maps
  overlapping.
- **A shader that writes `gl_FragDepth` on one path writes it on every path**, or ordinary text drawn by the same
  shader loses the depth test to its own background (`MeshShaderPackTest`).
- **The J4 map format (`FORMAT` 3 at pixel 95):** per map, segments (one part each, at most 4) with their tree (leaves
  of at most 4 triangles), then one BLOCK a leaf: its corner count, its corners (x, y, z at 12 bits in the segment's
  box, 2 pixels each; on a limb also its weight at 6 bits), then its triangles (three 4-bit corner numbers in 2 pixels,
  and a palette colour). A corner two leaves share is in both at the same 12-bit value, so no seam opens. The palette
  is 64 k-means colours. The shader also reads the two older formats.
  ⚠ **A turning HEAD is J4's most expensive pose**: a 15-degree head turn about triples a close-up's map reads, because
  nearly every head corner is blended with the neck.
- **Spawned skeleton, carrier from the shape.** The rig is 6-10 bones, but the carrier mob and movement class are chosen
  from the full fitted shape. A skeleton alone chose a frog for a gorilla, and it did not walk.

## Performance (measured; re-measure before quoting)
- **Generation:** 83-115 s wall (a fox 92 s: mesh session 42, parts 8, game steps 11, triangles 19). 4-5 Ember calls
  and one 3D job, on the player's subscription. **At most two jobs run at once and the rest wait in line, first come
  first served** (`MeshQueue`; `-Dmoddingfromamod.hqmesh.maxJobs`, default 2). A waiting wish's bar says *"Your fox is
  waiting its turn at the 3D workshop (1 creature ahead)..."*; a stopped wish leaves the line at once; a job's own
  timeout (`hqmesh.timeoutS`, 225 s) counts from when it STARTS; and a wish still in line after `hqmesh.queueWaitS`
  (default 150 s) gets the fast creature.
- **Server:** a skeleton poses 6-10 bones, not 159-587 boxes (~30x less posing per creature). J4 map and pose packets go
  only to players TRACKING the creature and shown J4; a J3 player gets none.
- **Network:** J4 ~2 MB per player per ~2 min for 4 creatures (the first maps dominate). J3 costs nothing after the join.
- **Join:** a bundle is ~150 KB a creature × 16, and only meshes this world used in the last 30 days are offered; a
  closed bundle never changes while anybody plays, so it is downloaded once.
- **Client:** J3 ~0.3 µs per triangle per frame; J4 2.5-3x J3 per creature (ray-cast). J4 is meant for the few made since
  a player joined, not a crowd. Measured on one Mac GPU only.

## Measuring J4's cost (`tools/j4perf/`)

Ask what a change costs a frame BEFORE shipping it, with the lab, and quote it per view, never per triangle: J4 is
ray-cast per pixel, so its cost is set by how many map reads each covered pixel makes, which follows tree depth and how
many maps overlap, not the triangle total. Close up is where it matters.

1. Keep a real job: `MeshPipeline --wish "…" --keep` (a job folder with `work/HQ-<id>/` and `rig/out/`). A named
   character's mesh is never committed; keep the job outside the repository.
2. `MAPCOLOR=<world>/moddy-meshes/mapcolor.json tools/j4perf/lab.sh build JOB OUT` in each checkout (or once with
   `-Dtris=FILE`), then `tools/j4perf/lab.sh score OUT shipped IMG > A.jsonl`, again with `-Dpose=head:15` (a turned
   head is J4's most expensive pose).
3. `python3 tools/j4perf/cmp.py A.jsonl B.jsonl`: map reads, nodes and triangle tests B/A for front, side, back and
   three-quarter at 0.25 to 7 blocks, plus holes and colour error (a cheaper drawing that drops pixels is not cheaper).
4. Read a ratio as an upper bound: on one Mac a 30% cut in map reads gave 5-11% more frames up close. Anything that
   claims a frame-rate change confirms it in a client with the FPS line on, held at fixed spots (front at 4, 2.5, 1.6
   and 0.9 blocks, side, three-quarter, back) and filmed, the same scene before and after.

Last measured (2026-12, the shape-first cut against the region cut, a spiky hedgehog-like creature of 3,382 → 3,642 triangles, 6 maps both):
map reads 0.90-1.03× at 0.9 blocks and beyond, 0.98-1.13× at 0.25 blocks; with the head turned 0.88-1.04×; no holes.
In a client (a stock 26.2 client on one Mac, uncapped, filmed A B A B): the shape-first cut was never slower than the
region cut — at 0.9 blocks from the front 11 / 11 fps against 8 / 9.5, at 1.6 blocks 17 / 17 against 13 / 16 — and four
takes of one packing spread about ±1.5 fps and drift down across takes, which is why the arms alternate. J4 up close is
slow with either cut (about 8-17 fps at 0.9-1.6 blocks); J3 is about 120.

## Known issues
- **No distance ladder** (fewer triangles far away) for J3 or J4.
- **Ember's describe call sometimes answers empty**: it is asked up to three times, then the job fails to fast with the
  reason.
- **One GPU**: every film so far was on one Mac. Other GPUs and Windows drivers are unmeasured.
