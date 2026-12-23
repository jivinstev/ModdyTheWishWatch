package com.moddingfromamod.vanilla;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.moddingfromamod.runtime.AnimationState;
import com.moddingfromamod.runtime.BedrockAnimation;
import com.moddingfromamod.runtime.CreatureSculpt;
import com.moddingfromamod.runtime.SculptBoxes;
import com.moddingfromamod.runtime.SculptHangers;

/**
 * <b>Does a creature come apart when it moves?</b> Every motion the rig gives it, posed with the rig's own classes,
 * and every joint checked.
 *
 * <p>A creature is drawn ({@link RigFit#intoRigSpace}), read ({@link RigAnatomy}), planned and posed
 * ({@link RigLocomotion}) in: its idle (four moments), a walk (eight phases of a full stride), a wing beat (eight
 * moments, when it has wings), a swim stroke (eight), the attack swing (six, when the attack clip moves a bone it
 * has), sitting, lying, asleep, and a jump (leaving the ground, at the top, landing). The clips are the creature's
 * own ({@link AnimationState}), as the rig plays them.
 *
 * <p>A JOINT is a part and its own chain, where they touch at rest (within {@link RigJoint#TOUCH}): the part and its
 * parent (so also the part and its children), and the part and what its root hangs from
 * ({@link RigAnatomy#hangsFrom}: the box the rig keeps its hinge in). A joint OPENS when, in some frame, the two
 * boxes are more than {@link RigJoint#TOUCH} apart and half a unit further than at rest: that is a failure. It
 * covers both faults the oracle was written for: a limb whose joint opens as it swings, and a decoration left
 * behind by the limb it sits on (hung from that limb, it is that limb's child). What hangs under a leg's end (a sock,
 * the shoe under it) is joined to that leg too, however it is parented, and opens when it is left behind
 * ({@link #hungUnder}).
 *
 * <p>A part also RESTS on something: the biggest box at least its size it touches, the carrier the sculpt checks
 * use. When that is not in its chain, the two touch by CHANCE, a wing tip on a hind leg, and parting in motion is
 * what they do (the wing lifts off the leg): at most a warning. Unless the part HANGS FROM NOTHING: it touches
 * neither its parent nor anything its root could hang from, so the chance contact is all that holds it, and its
 * parting is a failure. Never a contact at all: the two sides of a pair (left and right wings that meet over the
 * back, two legs side by side), which move apart by design; what a part rests on when the part hangs from a moving
 * limb (a hand its arm swings off the body); another moving limb a moving limb rests against; and an eye's (an eye
 * sinks into its head when it shuts).
 *
 * <p>Pure: no world, no client. {@code RigMotionOracleTest} holds the starter library and the committed creature
 * fixtures to it.
 */
public final class RigMotionOracle {

    private RigMotionOracle() {
    }

    /** What two touching parts are to each other ({@link RigMotionOracle}). */
    public enum Contact {
        /** A part and its own chain: opening is a failure. */
        JOINT,
        /** A chance contact of a part that touches nothing in its own chain: opening is a failure. */
        HANGS_FROM_NOTHING,
        /** Two parts that touch by chance: parting is at most a warning. */
        CHANCE
    }

    /**
     * One opened contact: the two parts, what they are to each other, the motion and frame where it is widest, and
     * how far apart they are.
     */
    public record Opening(String part, String from, Contact contact, String motion, String frame, float px) {
        @Override
        public String toString() {
            return switch (contact) {
                case JOINT -> String.format(Locale.ROOT, "%s opens %.1f px from %s (%s %s)",
                        part, px, from, motion, frame);
                case HANGS_FROM_NOTHING -> String.format(Locale.ROOT,
                        "%s hangs from nothing: comes %.1f px off %s, a chance contact and all that holds it (%s %s)",
                        part, px, from, motion, frame);
                case CHANCE -> String.format(Locale.ROOT, "%s parts %.1f px from %s, a chance contact (%s %s)",
                        part, px, from, motion, frame);
            };
        }

        /** Is this a failure (a joint that opens, or a part that hangs from nothing coming off)? */
        public boolean failure() {
            return contact != Contact.CHANCE;
        }
    }

    /** The oracle's verdict: the failures, and the chance contacts that part (warnings). */
    public record Review(List<Opening> failures, List<Opening> warnings) {
    }

    /** A posed frame: its name and the corners of every box. */
    record Frame(String motion, String label, Map<String, float[][]> corners) {
    }

    /** Every joint of the creature that opens in some motion, widest frame each, in part order: the failures. */
    public static List<Opening> check(List<CreatureSculpt.Part> drawn, Map<String, BedrockAnimation> clips) {
        return review(drawn, clips).failures();
    }

    /** Every contact of the creature that opens in some motion, widest frame each, in part order. */
    public static Review review(List<CreatureSculpt.Part> drawn, Map<String, BedrockAnimation> clips) {
        List<Opening> out = new ArrayList<>();
        if (drawn == null || drawn.size() < 2) {
            return new Review(out, List.of());
        }
        List<CreatureSculpt.Part> rig = RigFit.intoRigSpace(drawn);
        RigAnatomy a = RigAnatomy.of(rig);
        Map<String, float[][]> rest = RigLocomotion.corners(rig, Map.of(), null);
        Set<String> clipBones = new LinkedHashSet<>();
        Set<String> names = new LinkedHashSet<>();
        rig.forEach(p -> names.add(p.name()));
        for (BedrockAnimation c : (clips == null ? Map.<String, BedrockAnimation>of() : clips).values()) {
            for (String b : c.bones()) {
                if (names.contains(b)) {
                    clipBones.add(b);
                }
            }
        }
        Map<String, Contact> joints = joints(rig, rest, a, clipBones);
        Set<String> under = hungUnder(rig, rest, a, clipBones);
        Map<String, Float> restGap = new LinkedHashMap<>();
        for (Map.Entry<String, Contact> j : joints.entrySet()) {
            String[] pq = j.getKey().split("\u0000");
            restGap.put(j.getKey(), under.contains(j.getKey()) ? 0f
                    : SculptBoxes.distance(rest.get(pq[0]), rest.get(pq[1])));
        }
        Map<String, Opening> worst = new LinkedHashMap<>();
        for (Frame f : frames(rig, a, clips == null ? Map.of() : clips)) {
            for (Map.Entry<String, Contact> j : joints.entrySet()) {
                String[] pq = j.getKey().split("\u0000");
                float d = under.contains(j.getKey())
                        ? leftBehind(rest.get(pq[0]), rest.get(pq[1]), f.corners().get(pq[0]), f.corners().get(pq[1]))
                        : SculptBoxes.distance(f.corners().get(pq[0]), f.corners().get(pq[1]));
                if (d > RigJoint.TOUCH && d - restGap.get(j.getKey()) >= 0.5f) {
                    Opening was = worst.get(j.getKey());
                    if (was == null || d > was.px()) {
                        worst.put(j.getKey(), new Opening(pq[0], pq[1], j.getValue(), f.motion(), f.label(), d));
                    }
                }
            }
        }
        List<Opening> warnings = new ArrayList<>();
        for (Opening o : worst.values()) {
            (o.failure() ? out : warnings).add(o);
        }
        return new Review(out, warnings);
    }

    /**
     * The contacts at rest, keyed {@code part \0 other}: each part with its parent and with what its root hangs
     * from (joints), and with its carrier (a joint when that is one of those, else a chance contact), where they
     * touch; and with the leg end it hangs under ({@link #hungUnder}), a joint too.
     */
    static Map<String, Contact> joints(List<CreatureSculpt.Part> rig, Map<String, float[][]> rest, RigAnatomy a,
                                      Set<String> clipBones) {
        Map<String, CreatureSculpt.Part> byName = new LinkedHashMap<>();
        for (CreatureSculpt.Part p : rig) {
            byName.putIfAbsent(p.name(), p);
        }
        Map<String, String> pairOf = pairs(a);
        Set<String> movers = new LinkedHashSet<>(a.movable());
        movers.addAll(clipBones);
        if (a.body() != null) {
            movers.remove(a.body());
        }
        Set<String> eyes = new LinkedHashSet<>();
        a.eyes().forEach(e -> eyes.add(e.bone()));
        Map<String, Contact> out = new LinkedHashMap<>();
        for (CreatureSculpt.Part p : byName.values()) {
            if (eyes.contains(p.name())) {
                continue;   // an eye sinks into its head when it closes: that is the eye shutting, not coming off
            }
            float[][] mine = rest.get(p.name());
            boolean onParent = p.parent() != null && byName.containsKey(p.parent()) && !p.parent().equals(p.name())
                    && SculptBoxes.distance(mine, rest.get(p.parent())) <= RigJoint.TOUCH;
            if (onParent && !eyes.contains(p.parent())) {
                out.put(p.name() + "\u0000" + p.parent(), Contact.JOINT);
            }
            // what its root hangs from, where the rig keeps its hinge: its parent, else the body, else (a tail
            // segment) the segment before it
            String root = a.hangsFrom(p.name());
            if (root != null && !root.equals(p.name()) && byName.containsKey(root) && !eyes.contains(root)) {
                out.putIfAbsent(p.name() + "\u0000" + root, Contact.JOINT);
            }
            boolean hangsFromNothing = !onParent && root == null && !p.name().equals(a.body());
            // what a part RESTS on is a joint unless the part rides a moving limb (it goes where that limb goes,
            // a hand swung off the body by its arm), and never an eye (a brow stays when the eye under it shuts)
            String c = carrier(p, byName, rest);
            boolean rides = !movers.contains(p.name()) && ridesAMover(p.name(), movers, byName);
            // nor, for a moving limb, another moving limb it happens to rest against (an arm at a leg's side)
            boolean otherLimb = c != null && movers.contains(p.name())
                    && (movers.contains(c) || ridesAMover(c, movers, byName));
            if (c != null && !c.equals(p.parent()) && !rides && !otherLimb && !eyes.contains(c)
                    && !paired(p.name(), c, pairOf, byName)) {
                out.putIfAbsent(p.name() + "\u0000" + c,
                        hangsFromNothing ? Contact.HANGS_FROM_NOTHING : Contact.CHANCE);
            }
        }
        for (String k : hungUnder(rig, rest, a, clipBones)) {
            out.put(k, Contact.JOINT);
        }
        return out;
    }

    /**
     * The joints of what hangs under a leg's end (a sock, the shoe under it), keyed as {@link #joints}: joined to it
     * however it is parented and however big ({@link SculptHangers#under}), and judged by {@link #leftBehind}, whether
     * it goes where the leg goes. A sock pulled 2 px over its leg still TOUCHES the leg as the leg swings away, so
     * the gap between the boxes never opened and feet left on the ground passed.
     */
    static Set<String> hungUnder(List<CreatureSculpt.Part> rig, Map<String, float[][]> rest, RigAnatomy a,
                                 Set<String> clipBones) {
        Map<String, CreatureSculpt.Part> byName = new LinkedHashMap<>();
        for (CreatureSculpt.Part p : rig) {
            byName.putIfAbsent(p.name(), p);
        }
        Set<String> movers = new LinkedHashSet<>(a.movable());
        movers.addAll(clipBones);
        if (a.body() != null) {
            movers.remove(a.body());
        }
        Set<String> eyes = new LinkedHashSet<>();
        a.eyes().forEach(e -> eyes.add(e.bone()));
        Map<String, String> under = new LinkedHashMap<>();
        Set<String> out = new LinkedHashSet<>();
        boolean grew = true;
        while (grew) {
            grew = false;
            for (CreatureSculpt.Part p : byName.values()) {
                if (!under.containsKey(p.name()) && !eyes.contains(p.name()) && !movers.contains(p.name())) {
                    String c = SculptHangers.under(p.name(), byName, under, rest);
                    if (c != null) {
                        under.put(p.name(), c);
                        out.add(p.name() + "\u0000" + c);
                        grew = true;
                    }
                }
            }
        }
        return out;
    }

    /**
     * How far (units) a part is from where its carrier would have taken it: the carrier's move from rest to this
     * frame (a rigid turn and shift, read from its corners) applied to the part's rest corners, against the part's
     * own corners in the frame; the farthest corner. 0 when the part goes where the carrier goes.
     */
    static float leftBehind(float[][] partRest, float[][] carrierRest, float[][] partNow, float[][] carrierNow) {
        org.joml.Matrix3f r = basis(carrierNow).mul(basis(carrierRest).invert());
        float worst = 0f;
        for (int i = 0; i < 8; i++) {
            org.joml.Vector3f v = new org.joml.Vector3f(partRest[i][0] - carrierRest[0][0],
                    partRest[i][1] - carrierRest[0][1], partRest[i][2] - carrierRest[0][2]).mul(r)
                    .add(carrierNow[0][0], carrierNow[0][1], carrierNow[0][2]);
            float dx = v.x - partNow[i][0];
            float dy = v.y - partNow[i][1];
            float dz = v.z - partNow[i][2];
            worst = Math.max(worst, (float) Math.sqrt(dx * dx + dy * dy + dz * dz));
        }
        return worst;
    }

    /** A box's three edges from corner 0, as the columns of a matrix (corner i takes {@code to} on axis k by bit k). */
    private static org.joml.Matrix3f basis(float[][] c) {
        float[][] e = new float[3][3];
        int[] corner = {1, 2, 4};
        for (int k = 0; k < 3; k++) {
            for (int a = 0; a < 3; a++) {
                e[k][a] = c[corner[k]][a] - c[0][a];
            }
        }
        return new org.joml.Matrix3f(e[0][0], e[0][1], e[0][2], e[1][0], e[1][1], e[1][2], e[2][0], e[2][1], e[2][2]);
    }

    /** The biggest box at least as big as {@code p} that it shares the most of itself with, touching; or null. */
    private static String carrier(CreatureSculpt.Part p, Map<String, CreatureSculpt.Part> byName,
                                  Map<String, float[][]> rest) {
        float[][] mine = rest.get(p.name());
        float v = SculptBoxes.volume(mine);
        String best = null;
        float bestShare = -1f;
        float bestGap = Float.MAX_VALUE;
        for (CreatureSculpt.Part o : byName.values()) {
            if (o == p || hangsFrom(o.name(), p.name(), byName)) {
                continue;
            }
            float[][] other = rest.get(o.name());
            if (SculptBoxes.volume(other) < v) {
                continue;
            }
            float gap = SculptBoxes.distance(mine, other);
            if (gap > RigJoint.TOUCH) {
                continue;
            }
            float share = SculptBoxes.shareInside(mine, other);
            if (share > bestShare + 1e-6f || (Math.abs(share - bestShare) <= 1e-6f && gap < bestGap)) {
                best = o.name();
                bestShare = share;
                bestGap = gap;
            }
        }
        return best;
    }

    /** Each bone of a left/right or side-by-side pair the rig moves apart on purpose, to the group it is in. */
    private static Map<String, String> pairs(RigAnatomy a) {
        Map<String, String> out = new LinkedHashMap<>();
        for (RigAnatomy.Wing w : a.wings()) {
            out.put(w.bone(), "wing" + w.side());
        }
        for (RigAnatomy.Leg l : a.legs()) {
            out.put(l.bone(), "leg:" + l.bone());
        }
        for (RigAnatomy.Fin f : a.fins()) {
            out.put(f.bone(), "fin:" + f.bone());
        }
        for (RigAnatomy.Tentacle t : a.tentacles()) {
            out.put(t.bone(), "tentacle:" + t.bone());
        }
        return out;
    }

    /** Are the two in different members of a pair (a left and a right wing, two legs)? */
    private static boolean paired(String p, String q, Map<String, String> pairOf,
                                  Map<String, CreatureSculpt.Part> byName) {
        String gp = groupOf(p, pairOf, byName);
        String gq = groupOf(q, pairOf, byName);
        return gp != null && gq != null && !gp.equals(gq);
    }

    private static String groupOf(String name, Map<String, String> pairOf, Map<String, CreatureSculpt.Part> byName) {
        Set<String> seen = new LinkedHashSet<>();
        String at = name;
        while (at != null && seen.add(at)) {
            String g = pairOf.get(at);
            if (g != null) {
                return g;
            }
            CreatureSculpt.Part p = byName.get(at);
            at = p == null ? null : p.parent();
        }
        return null;
    }

    /** Does {@code name} hang (at any depth below itself) from a bone the rig or the clips move? */
    private static boolean ridesAMover(String name, Set<String> movers, Map<String, CreatureSculpt.Part> byName) {
        Set<String> seen = new LinkedHashSet<>();
        CreatureSculpt.Part p = byName.get(name);
        String at = p == null ? null : p.parent();
        while (at != null && seen.add(at)) {
            if (movers.contains(at)) {
                return true;
            }
            CreatureSculpt.Part up = byName.get(at);
            at = up == null ? null : up.parent();
        }
        return false;
    }

    private static boolean hangsFrom(String name, String ancestor, Map<String, CreatureSculpt.Part> byName) {
        Set<String> seen = new LinkedHashSet<>();
        String at = name;
        while (at != null && seen.add(at)) {
            if (at.equals(ancestor)) {
                return true;
            }
            CreatureSculpt.Part p = byName.get(at);
            at = p == null ? null : p.parent();
        }
        return false;
    }

    // ===================== the motions =====================

    /** Every frame the oracle checks, in motion order. */
    static List<Frame> frames(List<CreatureSculpt.Part> rig, RigAnatomy a, Map<String, BedrockAnimation> clips) {
        RigLocomotion.Plan plan = RigLocomotion.plan(a);
        List<Frame> out = new ArrayList<>();
        Set<String> names = new LinkedHashSet<>();
        rig.forEach(p -> names.add(p.name()));
        for (int k = 0; k < 4; k++) {
            float age = k * 0.75f;
            var clip = AnimationState.pose(clips, AnimationState.select(false, 0, 0, 0, age));
            out.add(frame(rig, "idle", "age " + age + " s",
                    RigLocomotion.pose(plan, clip, RigLocomotion.Weights.NONE, age * 20f, RigLocomotion.Stride.of(0, 0))));
        }
        for (int k = 0; k < 8; k++) {
            float pos = (k / 8f) / AnimationState.WALK_CYCLE_SCALE;
            var clip = AnimationState.pose(clips, AnimationState.select(false, 0, 1f, pos, 0));
            out.add(frame(rig, "walk", "phase " + k + "/8", RigLocomotion.pose(plan, clip,
                    weights(0, 0, 0, 0, 0, 0, 0, 1), k * 2.5f, RigLocomotion.Stride.of(1f, pos))));
        }
        var idle = AnimationState.pose(clips, AnimationState.select(false, 0, 0, 0, 0));
        if (!a.wings().isEmpty()) {
            for (int k = 0; k < 8; k++) {
                float t = k * RigLocomotion.FLAP_TICKS / 8f;
                out.add(frame(rig, "fly", "tick " + t, RigLocomotion.pose(plan, idle,
                        weights(1, 0, 0, 0, 0, 0, 0, 1), t, RigLocomotion.Stride.NONE)));
            }
        }
        for (int k = 0; k < 8; k++) {
            float t = k * RigLocomotion.SWIM_TICKS / 8f;
            out.add(frame(rig, "swim", "tick " + t, RigLocomotion.pose(plan, idle,
                    weights(0, 1, 0, 0, 0, 0, 0, 1), t, RigLocomotion.Stride.NONE)));
        }
        BedrockAnimation attack = BedrockAnimation.find(clips, BedrockAnimation.Clip.ATTACK);
        if (attack != null && attack.bones().stream().anyMatch(names::contains)) {
            for (int k = 1; k < 6; k++) {
                var clip = AnimationState.pose(clips, AnimationState.select(true, k / 6f, 0, 0, 0));
                out.add(frame(rig, "attack", "swing " + k + "/6", RigLocomotion.pose(plan, clip,
                        RigLocomotion.Weights.NONE, 0, RigLocomotion.Stride.of(0, 0))));
            }
        }
        out.add(frame(rig, "sit", "sat", RigLocomotion.pose(plan, idle, weights(0, 0, 1, 0, 0, 0, 0, 0), 0,
                RigLocomotion.Stride.NONE)));
        out.add(frame(rig, "lie", "lying", RigLocomotion.pose(plan, idle, weights(0, 0, 0, 1, 0, 0, 0, 0), 0,
                RigLocomotion.Stride.NONE)));
        out.add(frame(rig, "sleep", "asleep", RigLocomotion.pose(plan, idle, weights(0, 0, 0, 0, 1, 0, 0, 0), 20,
                RigLocomotion.Stride.NONE)));
        for (float jp : new float[]{0.15f, 0.5f, 0.85f}) {
            out.add(frame(rig, "jump", "progress " + jp, RigLocomotion.pose(plan, idle,
                    new RigLocomotion.Weights(0, 0, 0, 0, 0, 0, 1, jp, 0, 1), 0, RigLocomotion.Stride.NONE)));
        }
        return out;
    }

    private static RigLocomotion.Weights weights(float fly, float swim, float sit, float lie, float sleep,
                                                 float crouch, float jump, float moving) {
        return new RigLocomotion.Weights(fly, swim, sit, lie, sleep, crouch, jump, 0, 0, moving);
    }

    private static Frame frame(List<CreatureSculpt.Part> rig, String motion, String label, RigLocomotion.Out o) {
        return new Frame(motion, label, RigLocomotion.corners(rig, o.pose(), o.root()));
    }
}
