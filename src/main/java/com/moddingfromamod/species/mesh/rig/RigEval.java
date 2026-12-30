package com.moddingfromamod.species.mesh.rig;

/*
 * RigEval -- runs the GAME'S OWN rig code (the public core, moddingfromamod, pinned commit
 * 254c67ab84f5) over stored creature sculpts, and measures whether the animation keeps them in one
 * piece. Nothing here re-implements an animation rule: every pose comes out of the core's compiled
 * classes. What this file adds is only (a) the scripted inputs a live game would feed them and
 * (b) the geometry checks on what comes back.
 *
 * Paths below are relative to the core's src/main/java/com/moddingfromamod/.
 *
 * ============================== THE PATH, STORED FILE -> DRAWN BOXES ==============================
 *  1. A creature in the world is a WishMobEntity whose join is cancelled and replaced by a display rig:
 *     vanilla/VanillaRigBridge.java:124  sculpted = ModelRepository.drawnParts(species.modelKey())
 *     vanilla/VanillaRigBridge.java:126  parts = StandInSculpt.manifest(species, sculpted)   (identity unless empty)
 *  2. runtime/ModelRepository.java:447  drawnParts = SculptLimbAdoption.adopt(SculptOrientation.faceForward(sculptedParts(key)))
 *     runtime/ModelRepository.java:466  sculptedParts = CreatureSculpt.parseParts(spec.parts)
 *     runtime/ModelRepository.java:480    + SculptKits.expand(spec.kits, parts)            (when the spec has kits)
 *     NOT applied at load: SculptHeadAdoption (only agent/tools/SculptCreatureTool.java:460/509, sculpt time),
 *     SculptReshape (only with start_from, SculptCreatureTool.java:341), the spec's "base" (a behaviour key).
 *     So a stored spec that is the agent's raw arguments reaches the rig WITHOUT head adoption. We reproduce
 *     that, and list what head adoption would have adopted as `info.head_adoption_not_applied`.
 *  3. Clips: vanilla/VanillaRigBridge.java:182 ModelRepository.animations(key) ->
 *     runtime/ModelRepository.java:356-359 AttackClipMigration.migrate(root); BedrockAnimation.parseAll(root)
 *     on the creature's animations.json. Every sculpted creature's animations.json is written from
 *     runtime/CreatureFiles.java:56 CreatureFiles.animations(). We read the file beside an in-game sculpt when
 *     there is one, else use CreatureFiles.animations() (what CreatureFiles.write would have written).
 *  4. Rig space: vanilla/VanillaRigBridge.java:233-234 VanillaRigAnimator.drive(rig, RigFit.intoRigSpace(parts), clips);
 *     vanilla/RigFit.java:378  intoRigSpace = centreFootprint(RigTransform.mirrorIntoWorldSpace(raw))
 *       (x -> -x, rotations NOT conjugated, RigTransform.java:82-94; then X/Z shifted so the volume-weighted
 *        mass centre is over the carrier's feet, RigFit.java:383-389, 424-442). Displays are planned from the same
 *        list (vanilla/DisplayRig.java:790-793, 874: RigPlan.atoms(rigSpace), one display per box).
 *  5. Plan: vanilla/VanillaRigAnimator.java:170  RigLocomotion.plan(RigAnatomy.of(mirrored)).
 *
 * ============================== THE PATH, GAME STATE -> POSE EACH WRITE ==============================
 *  vanilla/VanillaRigAnimator.java driveOne (940-1100), every tick:
 *   - 1001: gait weights: live.gait.tick(sense(...)) -- RigGait, a state machine on the carrier's ground/water/
 *     flying/staying/naps/night/velocity. We drive the SAME RigGait with scripted Senses (see MOTIONS).
 *   - 1040-1053: the swing clock: attackProgress = swing/6 for swing 1..5 (SWING_TICKS = 6).
 *   - 1082: Motion(attacking, attackProgress, walkSpeed (0 for a hopper), walkPosition, age/20, talking...)
 *   - 1086: a RIGID archetype (vehicle) is drawn at rest: no clips, no locomotion. Honoured here.
 *   - 1095 -> vanilla/RigAnimator.java:212 clip = AnimationState.pose(clips, AnimationState.select(...))
 *     RigAnimator.java:216 out = RigLocomotion.pose(plan, clip, weights, ticks, Stride.of(walkSpeed, walkPosition))
 *     RigAnimator.java:224 RigDriver.animate(rig, mirrored, out.pose(), look, out.root(), ease)
 *   - vanilla/RigDriver.java:191 frame = RigPose.compose(mirrored, pose, look, headChanged, root);
 *     RigDriver.java:218 each display = RigTransform.place(withChain(g, frame), scale, rest, poseRot, posePos, poseScale, look)
 *     then atomise; vanilla/DisplayRig.java:1638 written as a vanilla Transformation(translation, leftRot, scale, rightRot).
 *   - The box each display draws = RigLocomotion.corners(parts, pose, root) (vanilla/RigLocomotion.java:936), the
 *     function the core's own plan and tests measure with. We compute the per-part affine from the frame's chains
 *     exactly as corners() does, assert it equals corners() every frame, and (replay check) compare it with the
 *     display Transformation that RigPlan.atoms + RigTransform.place + atomise produce.
 *
 * ============================== WHAT IS NOT REPRODUCED, AND WHY ==============================
 *  - Head look (yaw/pitch toward a target): look = null. It needs a live Mob's yHeadRot/xRot
 *    (VanillaRigAnimator.java:1064); the head subtree turns rigidly with it, so it cannot open a joint below the head
 *    but it can open the head/neck joint. Only the idle clip's own head keys are measured.
 *  - The client's tween between writes (every 3 ticks): vanilla Display interpolates translation linearly and
 *    rotation by slerp per display (net.minecraft Display/Transformation, not on this classpath). Mid-tween a rotating
 *    limb's centre follows a chord, so in-between frames can differ slightly from both written poses. Frames here are
 *    the written poses.
 *  - Flap/swim/idle sampling: the game writes on game ticks divisible by 3, so a 15-tick flap is only ever SENT at 5
 *    phases. We sample 8 evenly spaced ticks as asked and mark each frame `written_by_game` (tick % 3 == 0).
 *  - Talk and directed gestures (RigTalk, RigGesture), the death flop, the hurt tint, RigTurn body yaw, the carrier's
 *    own movement: whole-body or cosmetic, none moves one box relative to another except the talk clip (none in the
 *    standard clip set).
 *  - Atom separation growth / pattern overlay lift and `inflate` change a display's SIZE by fractions of a unit
 *    (RigTransform.atomise); checks use the box from/to as corners() does.
 *
 * ============================== MOTIONS (the scripted inputs) ==============================
 *  rest   : no pose, no root.
 *  idle   : 4 frames, clip IDLE at age 0, .75, 1.5, 2.25 s; gait standing still, not staying, no naps -> all weights 0.
 *  walk   : 8 frames, walkSpeed FULL_STRIDE_SPEED (Stride amount 1 = a full walk; a run steps longer),
 *           walkPosition = (k/8)/WALK_CYCLE_SCALE, so stride phase = k/8 and the WALK clip is at k/8 s. Gait: on ground, wants to move, vx 0.1 (moving -> 1).
 *  fly    : 8 frames over one 15-tick flap; gait airborne, flies, winged, vx 0.1; IDLE clip (walkSpeed 0).
 *           Omitted when RigAnatomy finds no wings.
 *  swim   : 8 frames over one 18-tick stroke; gait in water, under water, vx 0.1; IDLE clip.
 *  attack : 6 frames, attackProgress k/6 (k = 0..5; the game reaches k = 1..5); gait standing. Omitted when the attack
 *           clip moves no bone this creature has.
 *  sit    : gait staying + still for 40 ticks (sit -> 1). lie: naps, daytime, still 700 ticks (lie -> 1).
 *  sleep  : naps, night, still 100 ticks (sleep -> 1). These are produced for every creature (the generator always
 *           has an answer); a creature without the staying/NAPS state never shows them in play.
 *  jump   : 3 frames: real RigGait take-off from standing (vy 0.42, vanilla gravity vy = (vy - 0.08) * 0.98), sampled where its
 *           jumpProgress is nearest 0.15, 0.5 and 0.85.
 *
 * ============================== CHECKS AND THRESHOLDS (units = sculpt units = 1 px at scale 1) ==============================
 *  Distances are exact box-to-box distances between the posed oriented boxes (alternating projection, converged).
 *  "Articulated" = a bone with its own non-identity bone pose in that frame (clip key or generated layer move).
 *  JOINED AT REST  : two boxes within 1.0 unit. 1.0 is the game's own hairline: SculptConnectivity.SNAP_PX closes a
 *                    gap of <= 1 px as unmeant and refuses a bigger one at sculpt time.
 *  FLOATING LIMB   : an articulated bone whose subtree touches nothing outside itself at rest. (problem)
 *  DETACHED        : the articulated subtree ends > 1.0 from EVERY box it touched at rest, opened by >= 0.5. For an eye
 *                    (whose sleep sink is meant to bury it in the head) only if it then touches no box at all. (problem)
 *  JOINT GAP       : the bone's JOINT = the end third of its own box (longest axis) that meets its ANCHOR at rest
 *                    (anchor = its parent if touching, else the game's own SculptBase.carrier if touching, else the
 *                    biggest part it touches; the end nearer the anchor, a tie to the higher end). Problem when that
 *                    third ends > 1.0 from the anchor and opened by >= 0.5 over rest. This is what catches a limb turned
 *                    about the wrong point (an arm about its fist keeps touching the body at the fist). Eyes: warning.
 *  LEFT BEHIND     : a part whose carrier (SculptBase.carrier: its parent, else the BIGGER part it touches most -- the
 *                    rule SculptLimbAdoption uses) is in an articulated subtree while the part is not, and is not itself
 *                    articulated that frame. Measured as the largest distance between its corners and where its
 *                    carrier's motion would have carried them. Problem > 1.0. A bone the generator hinges in its own
 *                    right (anatomy legs/wings/tails/fins/tentacles/eyes, clip bones) is exempt while it stays on
 *                    something that did not move (a fanned tail feather beside the one that swings).
 *  THROUGH FLOOR   : how far any corner goes below the rest ground (RigAnatomy.groundY). Problem in WALK above 2.0;
 *                    the game's own reference species dip a long foot's toe up to 1.51 px (t_rex) on the standard 25°
 *                    stride, which is the generator's design rather than a sculpt fault. In SIT it is a warning: the
 *                    plan lowers a legless creature by 12% of its height and leaves a tail out of the sit drop
 *                    (RigLocomotion.plan), so the references go through the floor there too.
 *  THROUGH BODY    : (warning) penetration depth (separating-axis minimum translation) of an articulated limb subtree
 *                    into the body box, minus its depth at rest, above 2.0. A warning only: sit (80°), lie (90°), swim
 *                    paddle and jump fold legs into the body by design on the reference species, and a limb deeper
 *                    INSIDE the body is hidden by it -- it does not come apart.
 *
 * Coordinates in the output: STORED space, i.e. the coordinates of the sculpt.json as the game parsed it (parseParts
 * rounds from/to to whole units and clamps them). `boxes` gives each part's from/to in that space; each frame gives
 * per part a 3x4 row-major affine A, posed corner = A * [corner;1]. A = S P S^-1 where P is the rig-space transform
 * and S is `rig_to_stored`. NOTE: because the rig mirrors x without conjugating rotations (RigTransform.java:86-89),
 * a box tilted about Y or Z is drawn with those two angles negated relative to a naive reading of the stored file;
 * the rest frame shows it (see `replay`).
 */

import com.google.gson.*;
import com.moddingfromamod.runtime.*;
import com.moddingfromamod.vanilla.*;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class RigEval {

    static final float TOUCH = 1.0f, GAP = 1.0f, GAP_OPEN = 0.5f, LEFT = 1.0f, FLOOR = 2.0f, BODY = 2.0f;
    static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    static Method CARRIER, SANITIZE;

    /** CreatureSculpt.sanitize, the game's own name cleaning (package-private, called reflectively). */
    static String sanitize(String s) {
        try { return (String) SANITIZE.invoke(null, s); } catch (Exception e) { throw new RuntimeException(e); }
    }

    // ---------------------------------------------------------------- oriented boxes
    record OBB(Vector3f c, Vector3f[] ax, float[] h) { }

    static OBB obb(CreatureSculpt.Part p, Quaternionf q, Vector3f t) {
        Vector3f lc = new Vector3f((p.from()[0] + p.to()[0]) / 2f, (p.from()[1] + p.to()[1]) / 2f,
                (p.from()[2] + p.to()[2]) / 2f);
        Vector3f c = new Vector3f(lc).rotate(q).add(t);
        Vector3f[] ax = {new Vector3f(1, 0, 0).rotate(q), new Vector3f(0, 1, 0).rotate(q), new Vector3f(0, 0, 1).rotate(q)};
        float[] h = {(p.to()[0] - p.from()[0]) / 2f, (p.to()[1] - p.from()[1]) / 2f, (p.to()[2] - p.from()[2]) / 2f};
        return new OBB(c, ax, h);
    }

    static Vector3f closest(OBB b, Vector3f p) {
        Vector3f d = new Vector3f(p).sub(b.c);
        Vector3f out = new Vector3f(b.c);
        for (int i = 0; i < 3; i++) {
            float s = d.dot(b.ax[i]);
            s = Math.max(-b.h[i], Math.min(b.h[i], s));
            out.fma(s, b.ax[i]);
        }
        return out;
    }

    /** Exact distance between two convex boxes by alternating projection (converges; 0 when they meet). */
    static float dist(OBB a, OBB b) {
        Vector3f p = closest(a, b.c);
        Vector3f q = closest(b, p);
        float last = Float.MAX_VALUE;
        for (int i = 0; i < 200; i++) {
            p = closest(a, q);
            q = closest(b, p);
            float d = p.distance(q);
            if (d < 1e-4f) return 0f;
            if (last - d < 1e-6f) return d;
            last = d;
        }
        return p.distance(q);
    }

    /** Penetration depth along the separating axis of least overlap (0 when separated). */
    static float depth(OBB a, OBB b) {
        List<Vector3f> axes = new ArrayList<>();
        for (Vector3f v : a.ax) axes.add(v);
        for (Vector3f v : b.ax) axes.add(v);
        for (Vector3f u : a.ax) for (Vector3f v : b.ax) {
            Vector3f c = new Vector3f(u).cross(v);
            if (c.lengthSquared() > 1e-6f) axes.add(c.normalize());
        }
        float best = Float.MAX_VALUE;
        Vector3f d = new Vector3f(b.c).sub(a.c);
        for (Vector3f L : axes) {
            float ra = 0, rb = 0;
            for (int i = 0; i < 3; i++) {
                ra += a.h[i] * Math.abs(a.ax[i].dot(L));
                rb += b.h[i] * Math.abs(b.ax[i].dot(L));
            }
            float o = ra + rb - Math.abs(d.dot(L));
            if (o <= 0) return 0f;
            best = Math.min(best, o);
        }
        return best;
    }

    // ---------------------------------------------------------------- a posed frame
    record Posed(Map<String, Quaternionf> q, Map<String, Vector3f> t) { }

    /** Per-part rig-space affine, computed EXACTLY as RigLocomotion.corners does (RigLocomotion.java:936-956). */
    static Posed pose(List<CreatureSculpt.Part> parts, Map<String, BedrockAnimation.BonePose> pose, RigPose.Chain root) {
        RigPose.Frame frame = RigPose.compose(parts, pose, null, false, root);
        Map<String, Quaternionf> qs = new LinkedHashMap<>();
        Map<String, Vector3f> ts = new LinkedHashMap<>();
        for (CreatureSculpt.Part p : parts) {
            RigPose.Chain c = frame.chains().get(p.name());
            if (c == null) c = new RigPose.Chain(new float[]{0, 0, 0, 1}, new float[]{0, 0, 0});
            Quaternionf chainR = new Quaternionf(c.rotationXyzw()[0], c.rotationXyzw()[1], c.rotationXyzw()[2], c.rotationXyzw()[3]);
            Vector3f chainT = new Vector3f(c.translation()[0], c.translation()[1], c.translation()[2]);
            BedrockAnimation.BonePose bp = pose == null ? null : pose.get(p.name());
            Quaternionf own = RigTransform.rotation(p.rotation());
            Vector3f pivot = new Vector3f(p.pivot()[0], p.pivot()[1], p.pivot()[2]);
            if (bp != null && bp.rotation() != null) own = RigTransform.rotation(bp.rotation()).mul(own);
            Vector3f dOwn = new Vector3f(pivot).sub(new Vector3f(pivot).rotate(own));
            if (bp != null && bp.position() != null) dOwn.add(-bp.position()[0], bp.position()[1], bp.position()[2]);
            qs.put(p.name(), new Quaternionf(chainR).mul(own));
            ts.put(p.name(), new Vector3f(dOwn).rotate(chainR).add(chainT));
        }
        // the corners() cross-check: our affine must be the function the core measures with
        Map<String, float[][]> ref = RigLocomotion.corners(parts, pose, root);
        for (CreatureSculpt.Part p : parts) {
            float[][] cs = ref.get(p.name());
            for (int i = 0; i < 8; i++) {
                Vector3f v = new Vector3f((i & 1) == 0 ? p.from()[0] : p.to()[0], (i & 2) == 0 ? p.from()[1] : p.to()[1],
                        (i & 4) == 0 ? p.from()[2] : p.to()[2]).rotate(qs.get(p.name())).add(ts.get(p.name()));
                if (v.distance(cs[i][0], cs[i][1], cs[i][2]) > 1e-3f)
                    throw new IllegalStateException("affine disagrees with RigLocomotion.corners on " + p.name());
            }
        }
        return new Posed(qs, ts);
    }

    // ---------------------------------------------------------------- scripted gait
    static RigGait.Sense sense(boolean ground, boolean water, boolean under, boolean flies, boolean winged,
                               boolean hops, boolean naps, boolean staying, boolean wants, boolean night,
                               double vx, double vy) {
        return new RigGait.Sense(ground, water, under, flies, winged, hops, naps, staying, wants, night, false,
                false, vx, vy, 0);
    }

    static RigLocomotion.Weights run(RigGait g, RigGait.Sense s, int ticks) {
        for (int i = 0; i < ticks; i++) g.tick(s);
        return g.weights();
    }

    record Shot(String label, Map<String, BedrockAnimation.BonePose> pose, RigPose.Chain root, Map<String, Object> meta) { }

    // ---------------------------------------------------------------- one sculpt
    static Map<String, Object> evaluate(String set, String arm, String creature, Path path, Path outDir,
                                        JsonObject override) throws Exception {
        JsonObject spec = override != null ? override
                : JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("set", set); out.put("arm", arm); out.put("creature", creature); out.put("path", path.toString());
        JsonArray rawArr = spec.has("parts") && spec.get("parts").isJsonArray() ? spec.getAsJsonArray("parts") : new JsonArray();

        // ---- load path (ModelRepository.sculptedParts / drawnParts)
        List<CreatureSculpt.Part> parsed = CreatureSculpt.parseShapeParts(rawArr);   // uncapped (the server: no class swap)
        List<CreatureSculpt.Part> sculpted = new ArrayList<>(parsed);
        if (spec.has("kits") && spec.get("kits").isJsonArray())
            sculpted.addAll(SculptKits.expand(spec.getAsJsonArray("kits"), parsed));
        out.put("game_valid", gameValid(rawArr, parsed, sculpted));
        if (sculpted.isEmpty()) {
            out.put("verdict", Map.of("ok", false, "problems", List.of("nothing drawable: parseParts kept no part")));
            return out;
        }
        boolean flipped = SculptOrientation.facesBackwards(sculpted);
        List<CreatureSculpt.Part> drawn = SculptLimbAdoption.adopt(SculptOrientation.faceForward(sculpted));
        List<CreatureSculpt.Part> mirrored = RigTransform.mirrorIntoWorldSpace(drawn);
        float[] mc = RigFit.massCentreUnits(mirrored);
        List<CreatureSculpt.Part> rig = RigFit.intoRigSpace(drawn);
        // S: rig -> stored.  stored = Fz(Mx(rig + c))
        float fz = flipped ? -1f : 1f;
        float[] L = {-1f, 1f, fz};
        Vector3f c = new Vector3f(mc[0], 0, mc[1]);
        for (int i = 0; i < rig.size(); i++) {   // verify the shift we invert is the one RigFit applied
            if (Math.abs(rig.get(i).from()[0] - (mirrored.get(i).from()[0] - mc[0])) > 1e-4f)
                throw new IllegalStateException("rig-space shift mismatch");
        }
        Map<String, Object> s2 = new LinkedHashMap<>();
        s2.put("matrix_3x4", new float[]{L[0], 0, 0, L[0] * c.x, 0, 1, 0, 0, 0, 0, L[2], L[2] * c.z});
        s2.put("note", "stored = Fz(Mx(rig + c)); Mx mirrors x (RigTransform.mirrorIntoWorldSpace), c = RigFit mass-centre shift"
                + (flipped ? ", Fz mirrors z because SculptOrientation.faceForward turned this sculpt round" : ""));
        out.put("rig_to_stored", s2);
        Map<String, String> adopted = SculptLimbAdoption.adoptions(SculptOrientation.faceForward(sculpted));
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("faced_forward_mirrored_z", flipped);
        info.put("limb_adoption_applied", adopted);
        info.put("head_adoption_not_applied", SculptHeadAdoption.adoptions(drawn));
        out.put("info", info);

        Map<String, CreatureSculpt.Part> byName = new LinkedHashMap<>();
        for (CreatureSculpt.Part p : rig) byName.put(p.name(), p);

        // ---- clips
        Map<String, BedrockAnimation> clips;
        String clipSource;
        Path animFile = path.getParent().resolve("animations.json");
        if (override == null && path.getFileName().toString().equals("sculpt.json") && Files.isRegularFile(animFile)) {
            JsonObject root = JsonParser.parseString(Files.readString(animFile)).getAsJsonObject();
            boolean mig = AttackClipMigration.migrate(root);
            clips = BedrockAnimation.parseAll(root);
            clipSource = "animations.json beside the sculpt" + (mig ? " (attack clip migrated)" : "");
        } else {
            clips = BedrockAnimation.parseAll(CreatureFiles.animations());
            clipSource = "CreatureFiles.animations() (no animations.json beside this file)";
        }
        info.put("clips", clipSource);

        // ---- the CORE's own motion oracle (#509, judging joints since #513), when the core has it: one rule for the
        // core and this harness, so evals23 never judges by a second copy. Reflection, so an older core still runs.
        try {
            Class<?> oc = Class.forName("com.moddingfromamod.vanilla.RigMotionOracle");
            Object review = oc.getMethod("review", List.class, Map.class).invoke(null, rig, clips);
            List<?> fails = (List<?>) review.getClass().getMethod("failures").invoke(review);
            List<?> warns = (List<?>) review.getClass().getMethod("warnings").invoke(review);
            Map<String, Object> or = new LinkedHashMap<>();
            or.put("failures", fails.stream().map(String::valueOf).toList());
            or.put("warnings", warns.stream().map(String::valueOf).toList());
            out.put("oracle", or);
        } catch (ClassNotFoundException e) {
            out.put("oracle", null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            out.put("oracle", Map.of("error", String.valueOf(e)));
        }

        // ---- rigid archetype?
        String behaves = null;
        Path speciesJson = path.getParent().resolve("species.json");
        if (Files.isRegularFile(speciesJson)) {
            JsonObject sj = JsonParser.parseString(Files.readString(speciesJson)).getAsJsonObject();
            if (sj.has("behaves")) behaves = sj.get("behaves").getAsString();
        }
        if (behaves == null && spec.has("behaves_like") && spec.get("behaves_like").isJsonPrimitive())
            behaves = spec.get("behaves_like").getAsString();
        boolean rigid = false;
        try {
            var a = com.moddingfromamod.species.Archetype.byKey(behaves);
            rigid = a != null && a.rigid();
        } catch (Throwable e) {
            info.put("archetype_error", e.toString());
        }
        info.put("behaves", behaves);
        info.put("rigid", rigid);

        // ---- anatomy + plan (VanillaRigAnimator.planFor)
        RigAnatomy an = RigAnatomy.of(rig);
        RigLocomotion.Plan plan = RigLocomotion.plan(an);
        Set<String> legBones = new LinkedHashSet<>();
        an.legs().forEach(l -> legBones.add(l.bone()));
        Map<String, Object> anat = new LinkedHashMap<>();
        anat.put("body", an.body()); anat.put("head", an.head()); anat.put("front", an.front());
        anat.put("groundY", an.groundY()); anat.put("quadruped", an.quadruped());
        List<Object> legs = new ArrayList<>();
        for (RigAnatomy.Leg l : an.legs()) legs.add(mapOf("bone", l.bone(), "front", l.front(), "sprawl", l.sprawl(),
                "hip", toStored(l.hip(), L, c), "length", l.length()));
        anat.put("legs", legs);
        List<Object> wings = new ArrayList<>();
        for (RigAnatomy.Wing w : an.wings()) wings.add(mapOf("bone", w.bone(), "side_rig", w.side(), "hinge", toStored(w.hinge(), L, c),
                "rank", w.rank(), "upright", w.upright(), "hanging", w.hanging()));
        anat.put("wings", wings);
        List<Object> tails = new ArrayList<>();
        for (RigAnatomy.Tail t : an.tails()) tails.add(mapOf("bone", t.bone(), "index", t.index(), "joint", toStored(t.joint(), L, c)));
        anat.put("tails", tails);
        List<Object> fins = new ArrayList<>();
        for (RigAnatomy.Fin f : an.fins()) fins.add(mapOf("bone", f.bone(), "side_rig", f.side()));
        anat.put("fins", fins);
        List<Object> tents = new ArrayList<>();
        for (RigAnatomy.Tentacle t : an.tentacles()) tents.add(t.bone());
        anat.put("tentacles", tents);
        List<Object> eyes = new ArrayList<>();
        for (RigAnatomy.Eye e : an.eyes()) eyes.add(e.bone());
        anat.put("eyes", eyes);
        Set<String> clipBones = new TreeSet<>();
        for (BedrockAnimation a : clips.values()) for (String b : a.bones()) if (byName.containsKey(b) && !legBones.contains(b)) clipBones.add(b);
        anat.put("clip_bones", clipBones);
        out.put("anatomy", anat);

        // ---- motions
        Map<String, List<Shot>> motions = new LinkedHashMap<>();
        Map<String, String> omitted = new LinkedHashMap<>();
        motions.put("rest", List.of(new Shot("rest", Map.of(), null, mapOf())));
        boolean winged = !an.wings().isEmpty();
        if (rigid) {
            for (String m : List.of("idle", "walk", "fly", "swim", "attack", "sit", "lie", "sleep", "jump"))
                omitted.put(m, "rigid archetype (" + behaves + "): VanillaRigAnimator.java:1086 draws it at rest, no clips, no locomotion");
        } else {
            // idle
            List<Shot> idle = new ArrayList<>();
            RigLocomotion.Weights still = run(new RigGait(), sense(true, false, false, false, winged, false, false, false, false, false, 0, 0), 40);
            for (int k = 0; k < 4; k++) {
                float age = k * 0.75f;
                var sel = AnimationState.select(false, 0, 0, 0, age);
                var clip = AnimationState.pose(clips, sel);
                var o = RigLocomotion.pose(plan, clip, still, age * 20f, RigLocomotion.Stride.of(0, 0));
                idle.add(new Shot("age " + age + " s", o.pose(), o.root(), mapOf("age_s", age, "ticks", age * 20, "written_by_game", ((int) (age * 20)) % 3 == 0)));
            }
            motions.put("idle", idle);
            // walk
            boolean walkClipMoves = false;
            BedrockAnimation wc = BedrockAnimation.find(clips, BedrockAnimation.Clip.WALK);
            if (wc != null) for (String b : wc.bones()) if (byName.containsKey(b)) walkClipMoves = true;
            if (an.legs().isEmpty() && !walkClipMoves) {
                omitted.put("walk", "no legs (RigAnatomy found none) and the walk clip names no bone it has: it glides at rest");
            } else {
                RigLocomotion.Weights ww = run(new RigGait(), sense(true, false, false, false, winged, false, false, false, true, false, 0.1, 0), 40);
                List<Shot> walk = new ArrayList<>();
                for (int k = 0; k < 8; k++) {
                    float pos = (k / 8f) / AnimationState.WALK_CYCLE_SCALE;
                    var sel = AnimationState.select(false, 0, 1.0f, pos, 0);
                    var clip = AnimationState.pose(clips, sel);
                    var st = RigLocomotion.Stride.of(RigLocomotion.FULL_STRIDE_SPEED, pos);
                    var o = RigLocomotion.pose(plan, clip, ww, k * 2.5f, st);
                    walk.add(new Shot("phase " + k + "/8", o.pose(), o.root(), mapOf("stride_phase", st.phase(), "stride_amount", st.amount())));
                }
                motions.put("walk", walk);
                if (an.legs().isEmpty()) omitted.put("walk_note", "no legs: the walk moves only clip bones " + clipBones);
            }
            // fly
            if (!winged) {
                omitted.put("fly", "no wings (RigAnatomy found none): nothing to flap");
            } else {
                RigGait g = new RigGait();
                RigLocomotion.Weights fw = run(g, sense(false, false, false, true, true, false, false, false, true, false, 0.1, 0), 40);
                var clip = AnimationState.pose(clips, AnimationState.select(false, 0, 0, 0, 2f));
                List<Shot> fly = new ArrayList<>();
                for (int k = 0; k < 8; k++) {
                    float t = k * RigLocomotion.FLAP_TICKS / 8f;
                    var o = RigLocomotion.pose(plan, clip, fw, t, RigLocomotion.Stride.NONE);
                    fly.add(new Shot("tick " + fmt(t), o.pose(), o.root(), mapOf("ticks", t, "written_by_game", Math.abs(t - Math.round(t)) < 1e-4 && Math.round(t) % 3 == 0, "fly_weight", fw.fly())));
                }
                motions.put("fly", fly);
            }
            // swim
            {
                RigLocomotion.Weights sw = run(new RigGait(), sense(false, true, true, false, winged, false, false, false, true, false, 0.1, 0), 40);
                var clip = AnimationState.pose(clips, AnimationState.select(false, 0, 0, 0, 2f));
                List<Shot> swim = new ArrayList<>();
                for (int k = 0; k < 8; k++) {
                    float t = k * RigLocomotion.SWIM_TICKS / 8f;
                    var o = RigLocomotion.pose(plan, clip, sw, t, RigLocomotion.Stride.NONE);
                    swim.add(new Shot("tick " + fmt(t), o.pose(), o.root(), mapOf("ticks", t, "swim_weight", sw.swim())));
                }
                motions.put("swim", swim);
            }
            // attack
            BedrockAnimation ac = BedrockAnimation.find(clips, BedrockAnimation.Clip.ATTACK);
            Set<String> attackBones = new TreeSet<>();
            if (ac != null) for (String b : ac.bones()) if (byName.containsKey(b)) attackBones.add(b);
            if (attackBones.isEmpty()) {
                omitted.put("attack", "the attack clip moves " + (ac == null ? "nothing" : ac.bones()) + ", none of which this creature has");
            } else {
                List<Shot> atk = new ArrayList<>();
                for (int k = 0; k < 6; k++) {
                    float pr = k / 6f;
                    var clip = AnimationState.pose(clips, AnimationState.select(true, pr, 0, 0, 0));
                    var o = RigLocomotion.pose(plan, clip, still, 0, RigLocomotion.Stride.of(0, 0));
                    atk.add(new Shot("progress " + k + "/6", o.pose(), o.root(), mapOf("attack_progress", pr, "reached_in_game", k >= 1)));
                }
                motions.put("attack", atk);
            }
            var idleClip = AnimationState.pose(clips, AnimationState.select(false, 0, 0, 0, 0));
            RigLocomotion.Weights sitW = run(new RigGait(), sense(true, false, false, false, winged, false, false, true, false, false, 0, 0), 40);
            var so = RigLocomotion.pose(plan, idleClip, sitW, 0, RigLocomotion.Stride.NONE);
            motions.put("sit", List.of(new Shot("sat", so.pose(), so.root(), mapOf("sit_weight", sitW.sit()))));
            RigLocomotion.Weights lieW = run(new RigGait(), sense(true, false, false, false, winged, false, true, false, false, false, 0, 0), 700);
            var lo = RigLocomotion.pose(plan, idleClip, lieW, 0, RigLocomotion.Stride.NONE);
            motions.put("lie", List.of(new Shot("lying", lo.pose(), lo.root(), mapOf("lie_weight", lieW.lie()))));
            RigLocomotion.Weights slW = run(new RigGait(), sense(true, false, false, false, winged, false, true, false, false, true, 0, 0), 100);
            var sl = RigLocomotion.pose(plan, idleClip, slW, 20, RigLocomotion.Stride.NONE);
            motions.put("sleep", List.of(new Shot("asleep", sl.pose(), sl.root(), mapOf("sleep_weight", slW.sleep()))));
            // jump: the real gait through a take-off, from standing (one on the move is a step up a block, no tuck)
            {
                RigGait g = new RigGait();
                run(g, sense(true, false, false, false, winged, false, false, false, false, false, 0, 0), 10);
                double vy = 0.42;
                List<RigLocomotion.Weights> seen = new ArrayList<>();
                for (int i = 0; i < 40; i++) {
                    g.tick(sense(false, false, false, false, winged, false, false, false, false, false, 0, vy));
                    seen.add(g.weights());
                    vy = (vy - 0.08) * 0.98;
                    if (vy < -0.42) break;
                }
                List<Shot> jump = new ArrayList<>();
                for (float target : new float[]{0.15f, 0.5f, 0.85f}) {
                    RigLocomotion.Weights best = null;
                    for (RigLocomotion.Weights w : seen)
                        if (best == null || Math.abs(w.jumpProgress() - target) < Math.abs(best.jumpProgress() - target)) best = w;
                    var o = RigLocomotion.pose(plan, idleClip, best, 0, RigLocomotion.Stride.NONE);
                    jump.add(new Shot("progress " + fmt(best.jumpProgress()), o.pose(), o.root(), mapOf("jump_progress", best.jumpProgress(), "jump_weight", best.jump())));
                }
                motions.put("jump", jump);
            }
        }
        out.put("motions_omitted", omitted);

        // ---- rest geometry and relations
        Posed rest = pose(rig, Map.of(), null);
        List<String> names = new ArrayList<>(byName.keySet());
        int n = names.size();
        Map<String, OBB> restBox = new HashMap<>();
        for (String nm : names) restBox.put(nm, obb(byName.get(nm), rest.q.get(nm), rest.t.get(nm)));
        float[][] restD = new float[n][n];
        for (int i = 0; i < n; i++) for (int j = i + 1; j < n; j++) {
            float d = dist(restBox.get(names.get(i)), restBox.get(names.get(j)));
            restD[i][j] = restD[j][i] = d;
        }
        Map<String, Integer> idx = new HashMap<>();
        for (int i = 0; i < n; i++) idx.put(names.get(i), i);
        Map<String, Set<String>> subtree = new HashMap<>();
        for (String nm : names) subtree.put(nm, RigLocomotion.subtree(rig, nm));
        // carriers: the game's own rule, asked of the drawn (stored-orientation) parts
        Map<String, String> carrier = new HashMap<>();
        Map<String, CreatureSculpt.Part> lowerByName = new LinkedHashMap<>();
        for (CreatureSculpt.Part p : drawn) lowerByName.putIfAbsent(p.name().toLowerCase(Locale.ROOT), p);
        for (CreatureSculpt.Part p : drawn) {
            CreatureSculpt.Part cp = (CreatureSculpt.Part) CARRIER.invoke(null, p, drawn, lowerByName);
            if (cp != null) carrier.put(p.name(), cp.name());
        }
        String body = an.body();

        // ---- frames + checks
        Map<String, Object> framesOut = new LinkedHashMap<>();
        Map<String, Object> checksOut = new LinkedHashMap<>();
        Map<String, Problem> problems = new LinkedHashMap<>();
        Set<String> everArticulated = new HashSet<>();   // union of articulated subtrees
        Map<String, Joint> joints = new HashMap<>();
        Set<String> ownHinge = new HashSet<>(an.movable());
        ownHinge.addAll(clipBones);
        ownHinge.remove(body);
        for (var e : motions.entrySet()) {
            String motion = e.getKey();
            List<Object> fl = new ArrayList<>();
            List<Object> cl = new ArrayList<>();
            for (Shot shot : e.getValue()) {
                Posed P = pose(rig, shot.pose, shot.root);
                Map<String, Object> mats = new LinkedHashMap<>();
                Map<String, OBB> box = new HashMap<>();
                for (String nm : names) {
                    mats.put(nm, toStoredAffine(P.q.get(nm), P.t.get(nm), L, c));
                    box.put(nm, obb(byName.get(nm), P.q.get(nm), P.t.get(nm)));
                }
                Map<String, Object> fr = new LinkedHashMap<>();
                fr.put("label", shot.label); fr.putAll(shot.meta);
                fr.put("articulated", articulated(shot.pose, byName));
                fr.put("root_moved", shot.root != null && !RigPose.isIdentity(shot.root));
                fr.put("parts", mats);
                fl.add(fr);

                // checks
                Map<String, Object> ck = new LinkedHashMap<>();
                ck.put("label", shot.label);
                List<Object> gaps = new ArrayList<>();
                List<Object> left = new ArrayList<>();
                List<Object> thru = new ArrayList<>();
                List<String> art = articulated(shot.pose, byName);
                Set<String> animatedNow = new HashSet<>();
                for (String b : art) animatedNow.addAll(subtree.get(b));
                for (String b : art) {
                    Set<String> sub = subtree.get(b);
                    everArticulated.addAll(sub);
                    String role = role(b, an, clipBones);
                    // joint gap
                    float restGap = Float.MAX_VALUE, posedGap = Float.MAX_VALUE;
                    String with = null;
                    float nearestRest = Float.MAX_VALUE; String nearestName = null;
                    for (String y : sub) for (String x : names) {
                        if (sub.contains(x)) continue;
                        float rd = restD[idx.get(y)][idx.get(x)];
                        if (rd < nearestRest) { nearestRest = rd; nearestName = x; }
                        if (rd <= TOUCH) {
                            float pd = dist(box.get(y), box.get(x));
                            if (pd < posedGap) { posedGap = pd; with = x; restGap = rd; }
                        }
                    }
                    if (with == null) {
                        gaps.add(mapOf("bone", b, "role", role, "attached_at_rest", false, "nearest", nearestName, "rest_gap", r2(nearestRest)));
                        problems.computeIfAbsent("floating_limb|" + b, k -> new Problem("floating_limb", role, b))
                                .see(nearestRest, motion, shot.label, nearestName);
                    } else {
                        // (1) detached: the whole subtree off everything it touched at rest
                        // (2) the JOINT POINT: the material point of the bone where it meets its anchor
                        Joint j = joints.computeIfAbsent(b, k -> joint(k, byName, rest, restBox, restD, idx, names, sub, carrier));
                        float jGap = Float.NaN;
                        if (j != null) {
                            jGap = dist(obb(j.end, P.q.get(b), P.t.get(b)), box.get(j.anchor));
                        }
                        gaps.add(mapOf("bone", b, "role", role, "with", with, "rest_gap", r2(restGap), "gap", r2(posedGap),
                                "anchor", j == null ? null : j.anchor, "joint_rest_gap", j == null ? null : r2(j.restGap),
                                "joint_gap", Float.isNaN(jGap) ? null : r2(jGap)));
                        if (role.equals("eye") && posedGap > GAP) {
                            // a closing eye is SUNK into the head on purpose (RigAnatomy.Eye.sink): it may leave what it
                            // touched for the inside of another box. Detached only if it now touches nothing at all.
                            for (String x : names) if (!sub.contains(x)) {
                                for (String y : sub) {
                                    float d = dist(box.get(y), box.get(x));
                                    if (d < posedGap) { posedGap = d; with = x; }
                                }
                            }
                        }
                        if (posedGap > GAP && posedGap - restGap >= GAP_OPEN)
                            problems.computeIfAbsent("detached|" + motion + "|" + b, k -> new Problem("detached", role, b))
                                    .see(posedGap, motion, shot.label, with);
                        else if (j != null && jGap > GAP && jGap - j.restGap >= GAP_OPEN)
                            problems.computeIfAbsent("joint_gap|" + motion + "|" + b, k -> new Problem("joint_gap", role, b))
                                    .see(jGap, motion, shot.label, j.anchor);
                    }
                    // through the body
                    if (body != null && !sub.contains(body) && !b.equals(an.head())) {
                        float worst = 0, worstRest = 0; String wy = null;
                        for (String y : sub) {
                            if (an.eyes().stream().anyMatch(ey -> ey.bone().equals(y))) continue;
                            float d0 = depth(restBox.get(y), restBox.get(body));
                            float d1 = depth(box.get(y), box.get(body));
                            if (d1 - d0 > worst - worstRest) { worst = d1; worstRest = d0; wy = y; }
                        }
                        if (wy != null) {
                            thru.add(mapOf("bone", b, "part", wy, "rest_depth", r2(worstRest), "depth", r2(worst)));
                            if (worst - worstRest > BODY)
                                problems.computeIfAbsent("through_body|" + motion + "|" + b, k -> new Problem("through_body", role, b))
                                        .see(worst - worstRest, motion, shot.label, wy);
                        }
                    }
                    // left behind: parts carried by something in sub, not in sub themselves
                    for (String l : names) {
                        // not: what the bone carries, what moves on its own this frame (it is measured by its own
                        // joint), the body, or anything the bone hangs from
                        if (sub.contains(l) || animatedNow.contains(l) || l.equals(body) || ancestors(b, byName).contains(l)) continue;
                        String cr = carrier.get(l);
                        if (cr == null || !sub.contains(cr)) continue;
                        // how far l's corners are from where its carrier's motion would have taken them
                        float behind = behind(byName.get(l), P, rest, l, cr);
                        if (behind < 1e-3f) continue;
                        // a bone the generator hinges in its own right (a fanned tail feather beside the one that
                        // swings) is not riding its carrier if it is still on something that did not move with it
                        if (ownHinge.contains(l)) {
                            boolean stillOn = false;
                            for (String x : names) {
                                if (x.equals(l) || sub.contains(x) || sub.contains(carrier.get(x))) continue;
                                if (restD[idx.get(l)][idx.get(x)] <= TOUCH && dist(box.get(l), box.get(x)) <= TOUCH) { stillOn = true; break; }
                            }
                            if (stillOn) continue;
                        }
                        float d0 = restD[idx.get(l)][idx.get(cr)];
                        float d1 = dist(box.get(l), box.get(cr));
                        left.add(mapOf("part", l, "carrier", cr, "moving_bone", b, "behind", r2(behind), "rest_gap", r2(d0), "gap", r2(d1)));
                        if (behind > LEFT)
                            problems.computeIfAbsent("left_behind|" + motion + "|" + l, k -> new Problem("left_behind", role, l))
                                    .see(behind, motion, shot.label, cr);
                    }
                }
                ck.put("joint_gaps", gaps);
                if (!left.isEmpty()) ck.put("left_behind", left);
                if (!thru.isEmpty()) ck.put("through_body", thru);
                // floor
                float lowest = Float.MAX_VALUE; String lowName = null;
                for (String nm : names) {
                    OBB o = box.get(nm);
                    float y = o.c.y;
                    for (int i = 0; i < 3; i++) y -= o.h[i] * Math.abs(o.ax[i].y);
                    if (y < lowest) { lowest = y; lowName = nm; }
                }
                float below = an.groundY() - lowest;
                ck.put("below_ground", mapOf("depth", r2(Math.max(0, below)), "part", lowName));
                final String low = lowName;
                if ((motion.equals("walk") || motion.equals("sit")) && below > FLOOR)
                    problems.computeIfAbsent("through_floor|" + motion + "|" + low, k -> new Problem("through_floor", "floor", low))
                            .see(below, motion, shot.label, "ground");
                cl.add(ck);
            }
            framesOut.put(motion, fl);
            checksOut.put(motion, cl);
        }

        // boxes in stored space
        Map<String, Object> boxes = new LinkedHashMap<>();
        for (CreatureSculpt.Part p : rig) {
            float[] a = toStored(p.from(), L, c), b = toStored(p.to(), L, c);
            boxes.put(p.name(), mapOf("from", new float[]{Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.min(a[2], b[2])},
                    "to", new float[]{Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.max(a[2], b[2])},
                    "parent", p.parent(), "colour", String.format("#%06X", p.colour() & 0xFFFFFF)));
        }
        out.put("boxes", boxes);

        // unmoved suspects
        List<Object> suspects = new ArrayList<>();
        for (String nm : names) {
            if (everArticulated.contains(nm)) continue;
            String lw = nm.toLowerCase(Locale.ROOT);
            if (lw.contains("armor") || lw.contains("armour")) continue;
            for (String w : new String[]{"leg", "arm", "paw", "foot", "feet", "hoof", "thigh", "shin", "limb", "hand",
                    "wing", "tail", "fluke", "fin", "flipper", "tentacle", "tendril", "claw"}) {
                if (lw.contains(w) && !(w.equals("fin") && lw.contains("finger"))) {
                    suspects.add(mapOf("part", nm, "word", w, "carrier", carrier.get(nm)));
                    break;
                }
            }
        }
        anat.put("unmoved_suspects", suspects);

        out.put("replay", replay(rawArr, sculpted, rig, rest, L, c, flipped));
        out.put("checks", checksOut);
        out.put("frames", framesOut);

        List<String> words = new ArrayList<>();
        List<Object> plist = new ArrayList<>();
        List<Problem> ps = new ArrayList<>(problems.values());
        ps.sort((a, b) -> Float.compare(b.worst, a.worst));
        List<String> warn = new ArrayList<>();
        List<Object> wlist = new ArrayList<>();
        for (Problem p : ps) {
            if (p.warningOnly()) { warn.add(p.words()); wlist.add(p.json()); }
            else { words.add(p.words()); plist.add(p.json()); }
        }
        Map<String, Object> verdict = new LinkedHashMap<>();
        verdict.put("ok", words.isEmpty());
        verdict.put("problems", words);
        verdict.put("problem_records", plist);
        verdict.put("warnings", warn);
        verdict.put("warning_records", wlist);
        // put the verdict first for a human reader
        Map<String, Object> ordered = new LinkedHashMap<>();
        ordered.put("thresholds", mapOf("touch_at_rest", TOUCH, "joint_gap", GAP, "joint_gap_opened_by", GAP_OPEN,
                "left_behind", LEFT, "through_floor", FLOOR, "through_body_extra_depth", BODY,
                "why", "1 unit = 1 px at scale 1 = SculptConnectivity.SNAP_PX, the game's own hairline; body depth is extra over rest, 2 px, because authored overlap is common"));
        ordered.put("verdict", verdict);
        ordered.putAll(out);
        Files.writeString(outDir.resolve(set + "__" + arm + "__" + creature + ".json"), GSON.toJson(ordered));
        return ordered;
    }

    static Set<String> ancestors(String b, Map<String, CreatureSculpt.Part> byName) {
        Set<String> out = new HashSet<>();
        CreatureSculpt.Part p = byName.get(b);
        while (p != null && p.parent() != null && out.add(p.parent())) p = byName.get(p.parent());
        return out;
    }

    /**
     * A bone's joint: the END THIRD of the bone's own box (along its longest axis) that meets its anchor at rest,
     * as a box in the bone's own (unposed rig) coordinates.
     */
    record Joint(String anchor, CreatureSculpt.Part end, float restGap) { }

    /**
     * The anchor is the part the bone hangs from: its parent if it touches it at rest, else the game's own carrier
     * (SculptBase.carrier), else the nearest part it touches. The joint is the third of the bone at one end of its
     * longest axis -- the end nearer the anchor; a tie within 0.25 goes to the higher end (a hanging arm's shoulder).
     * A third, not a point: a wing that overlaps the body is hinged at the body's side (RigAnatomy), so its inner
     * third still crosses the body surface at the hinge; an arm turned about its shoulder keeps its top third on the
     * body; an arm turned about its fist (or its elbow) swings its top third away -- caught.
     */
    static Joint joint(String b, Map<String, CreatureSculpt.Part> byName, Posed rest, Map<String, OBB> restBox,
                       float[][] restD, Map<String, Integer> idx, List<String> names, Set<String> sub, Map<String, String> carrier) {
        String anchor = null;
        CreatureSculpt.Part p = byName.get(b);
        for (String cand : new String[]{p.parent(), carrier.get(b)}) {
            if (cand != null && idx.containsKey(cand) && !sub.contains(cand) && restD[idx.get(b)][idx.get(cand)] <= TOUCH) {
                anchor = cand;
                break;
            }
        }
        if (anchor == null) {
            // the BIGGEST part it touches (what it most plausibly hangs from), as SculptBase.carrier prefers bigger
            float bestVol = -1;
            for (String x : names) {
                if (sub.contains(x) || restD[idx.get(b)][idx.get(x)] > TOUCH) continue;
                CreatureSculpt.Part xp = byName.get(x);
                float vol = (xp.to()[0] - xp.from()[0]) * (xp.to()[1] - xp.from()[1]) * (xp.to()[2] - xp.from()[2]);
                if (vol > bestVol) { bestVol = vol; anchor = x; }
            }
        }
        if (anchor == null) return null;
        float[] ext = {p.to()[0] - p.from()[0], p.to()[1] - p.from()[1], p.to()[2] - p.from()[2]};
        int k = 1;
        if (ext[0] > ext[k]) k = 0;
        if (ext[2] > ext[k]) k = 2;
        Quaternionf q = rest.q.get(b);
        Vector3f t = rest.t.get(b);
        OBB ab = restBox.get(anchor);
        CreatureSculpt.Part best = null; float bestD = Float.MAX_VALUE, bestY = 0;
        float third = ext[k] / 3f;
        for (int end = 0; end < 2; end++) {
            float[] lo = p.from().clone(), hi = p.to().clone();
            if (end == 0) hi[k] = lo[k] + third; else lo[k] = hi[k] - third;
            CreatureSculpt.Part piece = new CreatureSculpt.Part(b, null, p.pivot(), lo, hi, 0);
            OBB fb = obb(piece, q, t);
            float d = dist(fb, ab);
            boolean better = best == null || d < bestD - 0.25f || (Math.abs(d - bestD) <= 0.25f && fb.c.y > bestY);
            if (better) { best = piece; bestD = d; bestY = fb.c.y; }
        }
        if (bestD > TOUCH) return null;   // only the bone's middle touches: no end to call a joint
        return new Joint(anchor, best, bestD);
    }

    /** Max distance between l's posed corners and where its carrier's motion would have put them. */
    static float behind(CreatureSculpt.Part p, Posed P, Posed R, String l, String cr) {
        Quaternionf dq = new Quaternionf(P.q.get(cr)).mul(new Quaternionf(R.q.get(cr)).invert());
        float worst = 0;
        for (int i = 0; i < 8; i++) {
            Vector3f x = new Vector3f((i & 1) == 0 ? p.from()[0] : p.to()[0], (i & 2) == 0 ? p.from()[1] : p.to()[1],
                    (i & 4) == 0 ? p.from()[2] : p.to()[2]);
            Vector3f restW = new Vector3f(x).rotate(R.q.get(l)).add(R.t.get(l));
            // carried: x_w -> P_cr( R_cr^-1 (x_w) )
            Vector3f carried = new Vector3f(restW).sub(R.t.get(cr)).rotate(new Quaternionf(R.q.get(cr)).invert())
                    .rotate(P.q.get(cr)).add(P.t.get(cr));
            Vector3f actual = new Vector3f(x).rotate(P.q.get(l)).add(P.t.get(l));
            worst = Math.max(worst, carried.distance(actual));
        }
        return worst;
    }

    static float qAngle(Quaternionf a, Quaternionf b) {
        float d = Math.abs(new Quaternionf(a).normalize().dot(new Quaternionf(b).normalize()));
        return (float) (2 * Math.acos(Math.min(1f, d)));
    }

    static boolean moved(Posed P, Posed R, String n) {
        return qAngle(P.q.get(n), R.q.get(n)) > 1e-4f || P.t.get(n).distance(R.t.get(n)) > 1e-4f;
    }

    /** Did part l move by the same rigid motion as part cr (it is carried along)? */
    static boolean sameMotion(Posed P, Posed R, String l, String cr) {
        Quaternionf dl = new Quaternionf(P.q.get(l)).mul(new Quaternionf(R.q.get(l)).invert());
        Quaternionf dc = new Quaternionf(P.q.get(cr)).mul(new Quaternionf(R.q.get(cr)).invert());
        return Math.abs(dl.dot(dc)) > 0.99999f;
    }

    static List<String> articulated(Map<String, BedrockAnimation.BonePose> pose, Map<String, CreatureSculpt.Part> byName) {
        List<String> out = new ArrayList<>();
        if (pose == null) return out;
        for (var e : pose.entrySet()) {
            if (!byName.containsKey(e.getKey()) || e.getValue() == null) continue;
            var bp = e.getValue();
            boolean id = true;
            for (int i = 0; i < 3; i++) {
                if (Math.abs(bp.rotation()[i]) > 1e-4f || Math.abs(bp.position()[i]) > 1e-4f) id = false;
            }
            if (!id) out.add(e.getKey());
        }
        return out;
    }

    static String role(String b, RigAnatomy an, Set<String> clipBones) {
        if (an.legs().stream().anyMatch(l -> l.bone().equals(b))) return "leg";
        if (an.wings().stream().anyMatch(l -> l.bone().equals(b))) return "wing";
        if (an.tails().stream().anyMatch(l -> l.bone().equals(b))) return "tail";
        if (an.fins().stream().anyMatch(l -> l.bone().equals(b))) return "fin";
        if (an.tentacles().stream().anyMatch(l -> l.bone().equals(b))) return "tentacle";
        if (an.eyes().stream().anyMatch(l -> l.bone().equals(b))) return "eye";
        if (b.equals(an.head())) return "head";
        if (clipBones.contains(b)) return "clip:" + b;
        return "other";
    }

    static final class Problem {
        final String kind, role, bone;
        float worst = -1; String motion, frame, other;
        Problem(String kind, String role, String bone) { this.kind = kind; this.role = role; this.bone = bone; }
        /** Measured and reported, but not a verdict failure: see WARNING KINDS in the header. */
        boolean warningOnly() {
            return kind.equals("through_body") || (kind.equals("through_floor") && !"walk".equals(motion))
                    || (kind.equals("joint_gap") && role.equals("eye"));
        }
        Problem see(float v, String m, String f, String o) {
            if (v > worst) { worst = v; motion = m; frame = f; other = o; }
            return this;
        }
        String words() {
            return switch (kind) {
                case "joint_gap" -> bone + " (" + role + ") opens " + fmt(worst) + " px from " + other + " at " + motion + " " + frame;
                case "detached" -> bone + " (" + role + ") comes right off everything it touched, " + fmt(worst) + " px from " + other + " at " + motion + " " + frame;
                case "floating_limb" -> bone + " (" + role + ") touches nothing at rest (" + fmt(worst) + " px from " + other + ") and moves detached";
                case "left_behind" -> bone + " left behind " + fmt(worst) + " px when " + other + " moves (" + motion + " " + frame + ")";
                case "through_floor" -> bone + " goes " + fmt(worst) + " px through the floor at " + motion + " " + frame;
                case "through_body" -> bone + " (" + role + ") goes " + fmt(worst) + " px deeper into the body at " + motion + " " + frame;
                default -> kind + " " + bone;
            };
        }
        Map<String, Object> json() {
            return mapOf("kind", kind, "role", role, "bone", bone, "worst_px", r2(worst), "motion", motion, "frame", frame, "other", other);
        }
    }

    // ---------------------------------------------------------------- game validation (the game's own refusals)
    static Map<String, Object> gameValid(JsonArray raw, List<CreatureSculpt.Part> parsed, List<CreatureSculpt.Part> sculpted) {
        List<String> refusals = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        Set<String> kept = new HashSet<>();
        for (CreatureSculpt.Part p : parsed) kept.add(p.name());
        Set<String> seenNames = new HashSet<>();
        int keptSoFar = 0;
        int i = 0;
        for (JsonElement el : raw) {
            i++;
            if (!el.isJsonObject()) { refusals.add("parseParts dropped entry " + i + ": not an object"); continue; }
            JsonObject o = el.getAsJsonObject();
            String nm = sanitize(o.has("name") && o.get("name").isJsonPrimitive() ? o.get("name").getAsString() : "");
            if (!kept.contains(nm)) {
                // why: the reasons parseParts has (CreatureSculpt.java:204-226), told apart here only to NAME the one
                String why;
                float[] f = vec(o, "from", null), t = vec(o, "to", null);
                if (nm.isEmpty()) why = "unnamed";
                else if (f == null || t == null) why = "no from/to";
                else if (seenNames.contains(nm)) why = "duplicate name";
                else if (keptSoFar >= CreatureSculpt.MAX_SHAPE_PARTS) why = "past MAX_SHAPE_PARTS (" + CreatureSculpt.MAX_SHAPE_PARTS + ")";
                else {
                    StringBuilder ax = new StringBuilder();
                    for (int a = 0; a < 3; a++) {
                        float lo = gameRound(Math.min(f[a], t[a])), hi = gameRound(Math.max(f[a], t[a]));
                        if (hi - lo < 1) ax.append("xyz".charAt(a)).append(" ").append(fmtv(Math.abs(t[a] - f[a]))).append("->").append(fmtv(hi - lo)).append(' ');
                    }
                    why = ax.length() > 0 ? "thinner than 1 unit after rounding to whole units (" + ax.toString().trim() + ")" : "dropped (reason not identified)";
                }
                refusals.add("parseParts dropped '" + nm + "': " + why);
            } else {
                keptSoFar++;
            }
            seenNames.add(nm);
            for (String k : new String[]{"from", "to"}) {
                if (o.has(k) && o.get(k).isJsonArray()) for (JsonElement v : o.getAsJsonArray(k)) {
                    double d = v.getAsDouble();
                    if (d < CreatureSculpt.MIN_COORD || d > CreatureSculpt.MAX_COORD)
                        refusals.add("coordinate clamp: '" + nm + "'." + k + " " + d + " outside [" + CreatureSculpt.MIN_COORD + "," + CreatureSculpt.MAX_COORD + "]");
                }
            }
            if (o.has("rotation") && o.get("rotation").isJsonArray()) for (JsonElement v : o.getAsJsonArray("rotation")) {
                if (Math.abs(v.getAsDouble()) > CreatureSculpt.MAX_ROTATION)
                    refusals.add("rotation clamp: '" + nm + "' " + v.getAsDouble() + " beyond +-" + CreatureSculpt.MAX_ROTATION);
            }
        }
        try {
            if (CreatureSculpt.bake(sculpted) == null) refusals.add("CreatureSculpt.bake returned null: nothing drawable / texture does not pack");
        } catch (Throwable e) {
            refusals.add("CreatureSculpt.bake threw " + e);
        }
        try {
            var r = SculptConnectivity.check(sculpted);
            for (var s : r.snapped()) notes.add("SculptConnectivity snapped (hairline closed at sculpt time): " + s.describe());
            for (var isl : r.islands()) refusals.add("SculptConnectivity island (refused once at sculpt time): " + isl.describe());
        } catch (Throwable e) {
            refusals.add("SculptConnectivity threw " + e);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", refusals.isEmpty());
        m.put("refusals", refusals);
        if (!notes.isEmpty()) m.put("notes", notes);
        m.put("parts_raw", raw.size());
        m.put("parts_kept", parsed.size());
        m.put("parts_with_kits", sculpted.size());
        return m;
    }

    // ---------------------------------------------------------------- replay check
    /**
     * The rest frame mapped back to stored space against (a) the stored file read naively (corner = pivot +
     * R(corner - pivot) composed down parents, raw floats, raw rotations) and (b) the display transform the game
     * writes for each box (RigPlan.atoms + RigPose.withChain + RigTransform.place + atomise).
     */
    static Map<String, Object> replay(JsonArray raw, List<CreatureSculpt.Part> sculpted, List<CreatureSculpt.Part> rig,
                                      Posed rest, float[] L, Vector3f c, boolean flipped) {
        Map<String, Object> m = new LinkedHashMap<>();
        // (a) what parseParts changed: raw floats against the boxes the game kept (rounding, keepProud, clamp)
        Map<String, JsonObject> rawBy = new HashMap<>();
        for (JsonElement e : raw) if (e.isJsonObject() && e.getAsJsonObject().has("name")) rawBy.putIfAbsent(e.getAsJsonObject().get("name").getAsString(), e.getAsJsonObject());
        float worstParse = 0; String wParse = null;
        for (CreatureSculpt.Part p : sculpted) {
            JsonObject o = rawBy.get(p.name());
            float[] f = o == null ? null : vec(o, "from", null), tt = o == null ? null : vec(o, "to", null);
            if (f == null || tt == null) continue;
            for (int a = 0; a < 3; a++) {
                float d = Math.max(Math.abs(Math.min(f[a], tt[a]) - p.from()[a]), Math.abs(Math.max(f[a], tt[a]) - p.to()[a]));
                if (d > worstParse) { worstParse = d; wParse = p.name(); }
            }
        }
        m.put("parse_changes", mapOf("max_axis_change", r2(worstParse), "worst", wParse,
                "explain", "CreatureSculpt.parseParts rounds from/to to whole units (<= 0.5), keepProud pushes a coplanar detail out one unit, and coordinates clamp to [-64,128]"));
        // (b) the drawn rest frame against the parsed parts read naively in stored space
        Map<String, CreatureSculpt.Part> by = new HashMap<>();
        for (CreatureSculpt.Part p : sculpted) by.putIfAbsent(p.name(), p);
        float worstPlain = 0, worstX = 0, worstYZ = 0;
        String wPlain = null, wYZ = null;
        int nPlain = 0, nX = 0, nYZ = 0, nKitOrAdopted = 0;
        for (CreatureSculpt.Part p : rig) {
            CreatureSculpt.Part o = by.get(p.name());
            if (o == null) { nKitOrAdopted++; continue; }
            // naive chain over the PARSED parts' own parent links (adoption only re-parents onto an untilted carrier,
            // which leaves rest geometry unchanged)
            Quaternionf q = new Quaternionf(); Vector3f t = new Vector3f();
            List<CreatureSculpt.Part> chain = new ArrayList<>();
            CreatureSculpt.Part at = o; Set<String> seen = new HashSet<>();
            while (at != null && seen.add(at.name())) {
                chain.add(0, at);
                at = at.parent() == null ? null : by.get(at.parent());
            }
            boolean anyYZ = false, anyX = false;
            for (CreatureSculpt.Part b : chain) {
                float[] rot = b.rotation();
                anyX |= rot[0] != 0; anyYZ |= rot[1] != 0 || rot[2] != 0;
                Quaternionf own = RigTransform.rotation(rot);
                Vector3f pv = new Vector3f(b.pivot()[0], b.pivot()[1], b.pivot()[2]);
                Vector3f d = new Vector3f(pv).sub(new Vector3f(pv).rotate(own));
                t = new Vector3f(d).rotate(q).add(t);
                q = new Quaternionf(q).mul(own);
            }
            float[] f = o.from(), tt = o.to();
            float worst = 0;
            for (int i = 0; i < 8; i++) {
                Vector3f naive = new Vector3f((i & 1) == 0 ? f[0] : tt[0], (i & 2) == 0 ? f[1] : tt[1],
                        (i & 4) == 0 ? f[2] : tt[2]).rotate(q).add(t);
                // the drawn corner that came from the same stored corner: the x mirror swaps from/to in x, the
                // face-forward mirror (if any) in z
                int ri = i ^ 1 ^ (flipped ? 4 : 0);
                Vector3f rc = new Vector3f((ri & 1) == 0 ? p.from()[0] : p.to()[0], (ri & 2) == 0 ? p.from()[1] : p.to()[1],
                        (ri & 4) == 0 ? p.from()[2] : p.to()[2]).rotate(rest.q.get(p.name())).add(rest.t.get(p.name()));
                float[] s = toStored(new float[]{rc.x, rc.y, rc.z}, L, c);
                worst = Math.max(worst, naive.distance(s[0], s[1], s[2]));
            }
            if (anyYZ) { nYZ++; if (worst > worstYZ) { worstYZ = worst; wYZ = p.name(); } }
            else if (anyX) { nX++; worstX = Math.max(worstX, worst); }
            else { nPlain++; if (worst > worstPlain) { worstPlain = worst; wPlain = p.name(); } }
        }
        m.put("vs_stored_file", mapOf(
                "untilted_chain_parts", nPlain, "max_dev_untilted", r2(worstPlain), "worst_untilted", wPlain,
                "x_tilt_only_parts", nX, "max_dev_x_tilt", r2(worstX),
                "yz_tilted_parts", nYZ, "max_dev_yz_tilt", r2(worstYZ), "worst_yz", wYZ,
                "not_compared", nKitOrAdopted,
                "explain", "the rest frame against the parsed parts read naively (corner = pivot + R(corner - pivot), composed "
                        + "down parents) in stored space. Untilted and X-only chains must coincide exactly. A Y/Z tilt is drawn with "
                        + "those angles negated (the rig mirrors x without conjugating rotations, RigTransform.java:86-89), so it "
                        + "does not coincide with a naive reading; the frames carry what the game draws."));
        // display transforms
        try {
            List<RigPlan.Group> groups = RigPlan.atoms(rig, false);
            RigPose.Frame frame = RigPose.compose(rig, Map.of(), null, false, null);
            float worstT = 0, worstR = 0;
            for (RigPlan.Group g : groups) {
                RigTransform.Placed pl = RigTransform.atomise(RigTransform.place(RigPose.withChain(g, frame), 1.0,
                        g.restRotation(), null, null, null, null), g, 1.0);
                CreatureSculpt.Part p = g.parts().get(0);
                Vector3f centre = new Vector3f((p.from()[0] + p.to()[0]) / 2f, (p.from()[1] + p.to()[1]) / 2f, (p.from()[2] + p.to()[2]) / 2f)
                        .rotate(rest.q.get(g.boneName())).add(rest.t.get(g.boneName()));
                worstT = Math.max(worstT, new Vector3f(pl.translation()).mul(16f).distance(centre));
                worstR = Math.max(worstR, (float) Math.toDegrees(qAngle(pl.leftRotation(), rest.q.get(g.boneName()))));
            }
            m.put("vs_display_transform", mapOf("displays", groups.size(), "max_centre_dev_units", r4(worstT), "max_rotation_dev_deg", r4(worstR),
                    "explain", "each box's centre and turn against the vanilla Transformation the rig writes for it at rest"));
        } catch (Throwable e) {
            m.put("vs_display_transform", "not run: " + e);
        }
        return m;
    }

    /** CreatureSculpt.clamp's rounding (CreatureSculpt.java:592-595), to NAME why a part was dropped. */
    static float gameRound(float v) {
        float r = Math.signum(v) * Math.round(Math.abs(v));
        return Math.max(CreatureSculpt.MIN_COORD, Math.min(CreatureSculpt.MAX_COORD, r));
    }

    static String fmtv(float v) { return String.format(Locale.ROOT, "%.2f", v); }

    static float[] vec(JsonObject o, String k, float[] dflt) {
        if (!o.has(k) || !o.get(k).isJsonArray() || o.getAsJsonArray(k).size() < 3) return dflt;
        JsonArray a = o.getAsJsonArray(k);
        return new float[]{a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat()};
    }

    // ---------------------------------------------------------------- space conversion
    static float[] toStored(float[] v, float[] L, Vector3f c) {
        return new float[]{L[0] * (v[0] + c.x), L[1] * v[1], L[2] * (v[2] + c.z)};
    }

    /** A' = S P S^-1, as a 3x4 row-major affine in stored space. */
    static float[] toStoredAffine(Quaternionf q, Vector3f t, float[] L, Vector3f c) {
        org.joml.Matrix3f R = new org.joml.Matrix3f().set(q);
        float[] out = new float[12];
        // linear: L R L ; translation: L(t + c - R c)
        Vector3f rc = new Vector3f(c);
        R.transform(rc);
        Vector3f tr = new Vector3f(t).add(c).sub(rc);
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) out[i * 4 + j] = r4(L[i] * R.get(j, i) * L[j]);
            out[i * 4 + 3] = r4(L[i] * (i == 0 ? tr.x : i == 1 ? tr.y : tr.z));
        }
        return out;
    }

    // ---------------------------------------------------------------- helpers
    static Map<String, Object> mapOf(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }
    static float r2(float v) { return Math.round(v * 100f) / 100f; }
    static float r4(float v) { return Math.round(v * 10000f) / 10000f; }
    static String fmt(float v) { return String.format(Locale.ROOT, "%.1f", v); }

    // ---------------------------------------------------------------- main
    public static void main(String[] args) throws Exception {
        Map<String, Object> summary = run(Paths.get(args[0]), Paths.get(args[1]));
        System.out.println(new GsonBuilder().setPrettyPrinting().create().toJson(summary.get("report")));
    }

    /**
     * Evaluate every sculpt the manifest names: {@code outRoot/out/<set>__<arm>__<creature>.json} (each one's frames,
     * anatomy and verdict) and {@code outRoot/summary.json}, which is also returned. The server calls this in its own
     * process for a detailed creature's motion step; {@link #main} is the same for a developer's command line.
     */
    public static synchronized Map<String, Object> run(Path manifest, Path outRoot) throws Exception {
        if (CARRIER == null) {
            CARRIER = SculptBase.class.getDeclaredMethod("carrier", CreatureSculpt.Part.class, List.class, Map.class);
            CARRIER.setAccessible(true);
            SANITIZE = CreatureSculpt.class.getDeclaredMethod("sanitize", String.class);
            SANITIZE.setAccessible(true);
        }
        Path outDir = outRoot.resolve("out");
        Files.createDirectories(outDir);
        Path ctlDir = outRoot.resolve("controls");
        Files.createDirectories(ctlDir);
        JsonArray rows = JsonParser.parseString(Files.readString(manifest)).getAsJsonArray();
        List<Map<String, Object>> results = new ArrayList<>();
        long t0 = System.currentTimeMillis();
        for (JsonElement el : rows) {
            JsonObject r = el.getAsJsonObject();
            String set = r.get("set").getAsString(), arm = r.get("arm").getAsString(), cr = r.get("creature").getAsString();
            try {
                Map<String, Object> res = evaluate(set, arm, cr, Paths.get(r.get("path").getAsString()), outDir, null);
                results.add(summaryRow(res, r));
            } catch (Throwable e) {
                e.printStackTrace();
                results.add(mapOf("set", set, "arm", arm, "creature", cr, "error", e.toString()));
            }
        }
        List<Map<String, Object>> controls = Controls.run(rows, ctlDir);
        Map<String, Object> summary = Summary.build(results, controls);
        summary.put("seconds", (System.currentTimeMillis() - t0) / 1000.0);
        Files.writeString(outRoot.resolve("summary.json"), new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(summary));
        return summary;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> summaryRow(Map<String, Object> res, JsonObject r) {
        Map<String, Object> v = (Map<String, Object>) res.get("verdict");
        Map<String, Object> row = mapOf("set", res.get("set"), "arm", res.get("arm"), "creature", res.get("creature"),
                "ok", v.get("ok"), "problems", v.get("problems"), "problem_records", v.get("problem_records"),
                "warnings", v.get("warnings"), "warning_records", v.get("warning_records"),
                "game_valid", res.get("game_valid"));
        if (r != null && r.has("drawn_by_ember")) row.put("drawn_by_ember", r.get("drawn_by_ember").getAsBoolean());
        Map<String, Object> an = (Map<String, Object>) res.get("anatomy");
        if (an != null) row.put("unmoved_suspects", an.get("unmoved_suspects"));
        row.put("motions_omitted", res.get("motions_omitted"));
        row.put("replay", res.get("replay"));
        return row;
    }
}
