package com.moddingfromamod.runtime;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * <b>A limb reaches into what it hangs from, so a turn cannot pull its root out.</b>
 *
 * <p>The rig turns a leg, a wing, a tail, a head or an arm about a hinge where it meets the part it hangs from
 * ({@code vanilla/RigJoint}). When the limb only just reaches that part, flush on its surface or a pixel into it,
 * the turn opens a wedge between them as soon as it starts: the far edge of the limb's root lifts off by its width
 * times the sine of the angle. A limb whose root goes a little way INTO its parent keeps that wedge filled.
 *
 * <p>So each moving limb ({@link #moving}: an arm, a tail, a head, a jaw or a wing) whose root reaches less than {@link #REACH}
 * units into what it hangs from (its parent when they touch, else the biggest part it touches) has the end of its
 * box that meets that part pushed further in, along the box's own axis, until it reaches {@link #REACH} -- and only
 * as far as the parent HIDES it: every corner of the new end must lie inside the parent. A limb wider than what it
 * meets, or one whose parent is too thin, is left as it is, because lengthening it would show. Nothing else
 * changes: the limb keeps its pivot and its turn, and what hangs from it stays where it was.
 *
 * <p>Applied with {@link SculptLimbAdoption#adopt} wherever a creature is sculpted or placed; {@link #extensions}
 * says what it lengthened, for the sculpt tool's reply and the logs. Pure and Minecraft-free.
 */
public final class SculptJoints {

    private SculptJoints() {
    }

    /** How far (units) a limb's root should reach into what it hangs from. */
    public static final float REACH = 2f;

    /** Two boxes this far apart (units) or closer touch: the sculpt check's own hairline. */
    static final float TOUCH = 1f;

    /** A root that reaches less than this into its parent sits flush on it. */
    static final float FLUSH_SEATED = 0.25f;

    /** A lengthening shorter than this is not worth a change. */
    static final float LEAST = 0.05f;

    /** Each moving limb whose root was lengthened, and by how many units. */
    public static Map<String, Float> extensions(List<CreatureSculpt.Part> parts) {
        Map<String, Float> out = new LinkedHashMap<>();
        for (Reach r : reaches(parts)) {
            out.put(r.name(), r.by());
        }
        return out;
    }

    /** The creature with every moving limb's root reaching into what it hangs from; the SAME list if none. */
    public static List<CreatureSculpt.Part> close(List<CreatureSculpt.Part> parts) {
        List<Reach> rs = reaches(parts);
        if (rs.isEmpty()) {
            return parts;
        }
        List<CreatureSculpt.Part> out = new ArrayList<>(parts);
        for (Reach r : rs) {
            for (int i = 0; i < out.size(); i++) {
                CreatureSculpt.Part p = out.get(i);
                if (p.name().equals(r.name())) {
                    out.set(i, lengthened(p, r.axis(), r.atTo(), r.by()));
                    break;
                }
            }
        }
        return out;
    }

    /** One lengthening: which end of which axis of the limb's own box, and by how much. */
    record Reach(String name, int axis, boolean atTo, float by) {
    }

    static List<Reach> reaches(List<CreatureSculpt.Part> parts) {
        List<Reach> out = new ArrayList<>();
        if (parts == null || parts.size() < 2) {
            return out;
        }
        Map<String, CreatureSculpt.Part> byName = new LinkedHashMap<>();
        for (CreatureSculpt.Part p : parts) {
            byName.putIfAbsent(p.name(), p);
        }
        Map<String, float[][]> box = SculptLimbAdoption.restCorners(parts);
        for (CreatureSculpt.Part p : byName.values()) {
            if (!moving(p.name())) {
                continue;
            }
            float[][] mine = box.get(p.name());
            String on = anchor(p, byName, box);
            if (on == null) {
                continue;
            }
            Reach r = reach(p.name(), mine, box.get(on));
            if (r != null) {
                out.add(r);
            }
        }
        return out;
    }

    /**
     * A bone the rig turns in its own right whose hinge does not ride on the end this pass lengthens: an arm, a
     * tail, a head, a jaw or a wing. NOT a leg the rig walks: its hip is the top of its box where that meets the
     * body ({@code RigAnatomy}), always on the joint already, and a longer leg would be hinged higher and step
     * differently.
     */
    static boolean moving(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (SculptLimbAdoption.isLimbName(name) && !n.contains("arm")) {
            return false;
        }
        return SculptRiders.moves(name) || n.contains("wing");
    }

    /** What the limb hangs from: its parent when they touch, else the biggest part bigger than it that it touches. */
    private static String anchor(CreatureSculpt.Part p, Map<String, CreatureSculpt.Part> byName,
                                 Map<String, float[][]> box) {
        float[][] mine = box.get(p.name());
        if (p.parent() != null && byName.containsKey(p.parent()) && !p.parent().equals(p.name())
                && SculptBoxes.distance(mine, box.get(p.parent())) <= TOUCH) {
            return p.parent();
        }
        float myVolume = SculptBoxes.volume(mine);
        String best = null;
        float bestVolume = myVolume;
        for (CreatureSculpt.Part o : byName.values()) {
            if (o == p || hangsFrom(o, p, byName)) {
                continue;
            }
            float[][] other = box.get(o.name());
            float v = SculptBoxes.volume(other);
            if (v > bestVolume && SculptBoxes.distance(mine, other) <= TOUCH) {
                best = o.name();
                bestVolume = v;
            }
        }
        return best;
    }

    /**
     * The lengthening of {@code limb}'s root into {@code anchor}, or null. The root is the end face nearest the
     * anchor; how far the limb already reaches in is measured along its own axis from the middle of that face.
     */
    static Reach reach(String name, float[][] limb, float[][] anchor) {
        int bestAxis = -1;
        boolean bestTo = false;
        float bestGap = Float.MAX_VALUE;
        float bestDepth = -Float.MAX_VALUE;
        for (int k = 0; k < 3; k++) {
            float len = SculptBoxes.length(SculptBoxes.edge(limb, k));
            if (len < 1e-3f) {
                continue;
            }
            for (boolean atTo : new boolean[]{false, true}) {
                float[][] face = face(limb, k, atTo);
                float gap = SculptBoxes.distance(face, anchor);
                float depth = depth(limb, k, atTo, anchor);
                // the end nearest the anchor; between two ends that both touch it, the one deeper in
                if (gap < bestGap - 0.25f || (Math.abs(gap - bestGap) <= 0.25f && depth > bestDepth)) {
                    bestAxis = k;
                    bestTo = atTo;
                    bestGap = gap;
                    bestDepth = depth;
                }
            }
        }
        if (bestAxis < 0 || bestGap > TOUCH) {
            return null;
        }
        float already = bestGap > 0f ? -bestGap : bestDepth;
        if (already >= REACH || (bestGap == 0f && already < FLUSH_SEATED)) {
            // a limb seated flush on its parent is how most creatures are built, and the rig hinges it on that
            // face (RigJoint), where turning cannot open it: lengthened, its hinge would move and every step with it
            return null;
        }
        // as far as REACH asks, but only while the parent hides the new end
        float want = REACH - already;
        float lo = 0f;
        float hi = want;
        if (!hidden(limb, bestAxis, bestTo, anchor, hi)) {
            for (int i = 0; i < 20; i++) {
                float mid = (lo + hi) / 2f;
                if (hidden(limb, bestAxis, bestTo, anchor, mid)) {
                    lo = mid;
                } else {
                    hi = mid;
                }
            }
            hi = lo;
        }
        // a lengthening that does not even reach the parent's surface would show in the gap
        if (hi < LEAST || hi + already < 0f) {
            return null;
        }
        return new Reach(name, bestAxis, bestTo, Math.round(hi * 100f) / 100f);
    }

    /** How far (units) the limb goes into the anchor from the middle of its end face, along its own axis. */
    private static float depth(float[][] limb, int axis, boolean atTo, float[][] anchor) {
        float[] c = SculptBoxes.centre(face(limb, axis, atTo));
        float[] e = SculptBoxes.edge(limb, axis);
        float len = SculptBoxes.length(e);
        float[] in = {e[0] / len, e[1] / len, e[2] / len};
        float sign = atTo ? -1f : 1f;   // inwards from that end
        if (!SculptBoxes.inside(c, anchor, 0.05f)) {
            return 0f;
        }
        float d = 0f;
        for (float s = 0.1f; s <= len; s += 0.1f) {
            float[] p = {c[0] + sign * s * in[0], c[1] + sign * s * in[1], c[2] + sign * s * in[2]};
            if (!SculptBoxes.inside(p, anchor, 0.05f)) {
                break;
            }
            d = s;
        }
        return d;
    }

    /** Would the end, pushed {@code by} units outwards along its axis, have all four corners inside the anchor? */
    private static boolean hidden(float[][] limb, int axis, boolean atTo, float[][] anchor, float by) {
        float[] e = SculptBoxes.edge(limb, axis);
        float len = SculptBoxes.length(e);
        float sign = atTo ? 1f : -1f;   // outwards from that end
        for (float[] c : face(limb, axis, atTo)) {
            float[] p = {c[0] + sign * by * e[0] / len, c[1] + sign * by * e[1] / len, c[2] + sign * by * e[2] / len};
            if (!SculptBoxes.inside(p, anchor, 0.01f)) {
                return false;
            }
        }
        return true;
    }

    /** The end face of the box on {@code axis}, as a flat box of eight corners. */
    private static float[][] face(float[][] box, int axis, boolean atTo) {
        float[][] out = new float[8][];
        for (int i = 0; i < 8; i++) {
            int j = atTo ? (i | (1 << axis)) : (i & ~(1 << axis));
            out[i] = box[j];
        }
        return out;
    }

    /** The part with its box lengthened at one end of one axis. */
    private static CreatureSculpt.Part lengthened(CreatureSculpt.Part p, int axis, boolean atTo, float by) {
        float[] from = p.from().clone();
        float[] to = p.to().clone();
        float out = Math.signum(atTo ? to[axis] - from[axis] : from[axis] - to[axis]);
        if (out == 0f) {
            out = atTo ? 1f : -1f;
        }
        if (atTo) {
            to[axis] += out * by;
        } else {
            from[axis] += out * by;
        }
        return new CreatureSculpt.Part(p.name(), p.parent(), p.pivot(), from, to, p.colour(), p.rotation(),
                p.inflate(), p.pattern(), p.patternColour());
    }

    private static boolean hangsFrom(CreatureSculpt.Part p, CreatureSculpt.Part ancestor,
                                     Map<String, CreatureSculpt.Part> byName) {
        Set<String> seen = new LinkedHashSet<>();
        CreatureSculpt.Part at = p;
        while (at != null && seen.add(at.name())) {
            if (at.name().equals(ancestor.name())) {
                return true;
            }
            at = at.parent() == null ? null : byName.get(at.parent());
        }
        return false;
    }
}
