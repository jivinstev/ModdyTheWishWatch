package com.moddingfromamod.runtime;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * <b>What hangs under a leg's end goes where the leg goes.</b>
 *
 * <p>{@link SculptLimbAdoption} hangs a foot from the limb it rests on, but "rests on" asks for a carrier at least as
 * big as the part ({@link SculptBase#restsOn}), and a leg is often the thinnest box in its chain: a sock a little
 * wider than its leg, a shoe wider than the sock. Measured: a creature's sock overlapped its leg by 2 px, its shoe
 * sat flush under the sock, a toe and a stripe sat on the shoe; all of them hung from nothing, so in the walk the legs
 * swung and the feet stayed planted on the ground.
 *
 * <p>A part HANGS UNDER a carrier when:
 * <ul>
 *   <li>the carrier is a leg ({@link #isLeg}), or a part already hung under one, at any depth;</li>
 *   <li>the part's top meets the carrier's bottom: no more than {@link SculptRiders#FLUSH} below it, and no higher
 *       than the carrier's middle (a sock pulled over the leg's end), while the part's own bottom is lower than the
 *       carrier's;</li>
 *   <li>seen from above, the two footprints share at least {@link #MOSTLY} of the SMALLER one: a sock wider than its
 *       leg, and a shoe or a paw far wider than the ankle above it (the normal shape: measured, a shoe whose
 *       footprint was four times its sock's, so only a quarter of it lay under the sock), both meet their carrier
 *       over most of the narrower part;</li>
 *   <li>it hangs under ONE leg. A part under two legs (a board both feet stand on) stays where it is;</li>
 *   <li>it touches no arm, nor anything hung from or resting on an arm or another limb that is no leg: a hand or a
 *       claw at a thigh's bottom stays with its arm.</li>
 * </ul>
 * What sits ON a part once it hangs (a toe, a stripe on the shoe) then follows by the rules that were there
 * ({@link SculptLimbAdoption#adoptions}' "a second claw on the first", and {@link SculptRiders}).
 *
 * <p>Boxes are read at rest, every rotation applied ({@link SculptLimbAdoption#restCorners}), axis-aligned. Pure and
 * Minecraft-free.
 */
public final class SculptHangers {

    private SculptHangers() {
    }

    /** At least this share of the smaller footprint (x by z), shared with the other, makes a part hang under it. */
    static final float MOSTLY = 0.5f;

    /** A leg: a limb by name ({@link SculptLimbAdoption#isLimb}) that is no arm; arms are swung, not stood on. */
    static boolean isLeg(CreatureSculpt.Part p) {
        if (p == null || !SculptLimbAdoption.isLimb(p)) {
            return false;
        }
        String n = p.name().toLowerCase(Locale.ROOT);
        return !n.contains("arm") || n.contains("leg");
    }

    /**
     * The one carrier {@code name} hangs under, or null. {@code adopted} holds what is already hung (part to new
     * parent), {@code box} every part's rest corners (y up; any fixed x and z). {@code RigMotionOracle} asks it too,
     * so a part a leg leaves behind is a joint there.
     */
    public static String under(String name, Map<String, CreatureSculpt.Part> byName, Map<String, String> adopted,
                        Map<String, float[][]> box) {
        float[] me = bounds(box.get(name));
        if (me == null) {
            return null;
        }
        Set<String> legs = new LinkedHashSet<>();
        String best = null;
        float bestGap = Float.MAX_VALUE;
        for (CreatureSculpt.Part c : byName.values()) {
            String on = c.name();
            if (on.equals(name) || above(on, name, byName, adopted)) {
                continue;
            }
            String leg = legOf(on, byName, adopted);
            if (leg == null) {
                continue;
            }
            float[] it = bounds(box.get(on));
            if (it == null) {
                continue;
            }
            float bottom = it[1];
            float middle = (it[1] + it[4]) / 2f;
            float top = me[4];
            if (top < bottom - SculptRiders.FLUSH || top > middle || me[1] >= bottom) {
                continue;
            }
            if (footprintShare(me, it) < MOSTLY) {   // of the smaller of the two
                continue;
            }
            legs.add(leg);
            float gap = Math.abs(top - bottom);
            if (gap < bestGap) {
                bestGap = gap;
                best = on;
            }
        }
        if (legs.size() != 1 || touchesAnotherLimb(name, byName, adopted, box)) {
            return null;
        }
        return best;
    }

    /**
     * Does {@code name} touch (within {@link SculptRiders#FLUSH}) an arm, or any part whose chain leads up to a limb
     * that is no leg: by an adoption already made, its stored parent, or else what it rests on, the box the arm
     * attachment would hang it from? Such a part belongs to that limb: measured, hands and claws hanging from a biped's
     * arms with their tops at a thigh's bottom were taken from the arm and hung under the leg, and the sit dragged
     * them 10 to 19 px off the arm. Two shoes side by side, each under its own leg, touch only leg chains, and pass.
     */
    private static boolean touchesAnotherLimb(String name, Map<String, CreatureSculpt.Part> byName,
                                              Map<String, String> adopted, Map<String, float[][]> box) {
        float[][] mine = box.get(name);
        java.util.List<CreatureSculpt.Part> parts = new java.util.ArrayList<>(byName.values());
        for (CreatureSculpt.Part o : parts) {
            if (o.name().equals(name) || box.get(o.name()) == null
                    || SculptBoxes.distance(mine, box.get(o.name())) > SculptRiders.FLUSH) {
                continue;
            }
            if (leadsToAnotherLimb(o.name(), name, byName, adopted, parts)) {
                return true;
            }
        }
        return false;
    }

    /** Is {@code start}, or what it hangs from or rests on (never {@code from} itself), a limb that is no leg? */
    private static boolean leadsToAnotherLimb(String start, String from, Map<String, CreatureSculpt.Part> byName,
                                              Map<String, String> adopted, java.util.List<CreatureSculpt.Part> parts) {
        Set<String> seen = new LinkedHashSet<>();
        seen.add(from);
        String at = start;
        while (at != null && seen.add(at)) {
            CreatureSculpt.Part p = byName.get(at);
            if (p == null) {
                return false;
            }
            if (SculptLimbAdoption.isLimb(p)) {
                return !isLeg(p);
            }
            if (adopted.containsKey(at)) {
                at = adopted.get(at);
            } else if (p.parent() != null && byName.containsKey(p.parent())) {
                at = p.parent();
            } else {
                CreatureSculpt.Part on = SculptBase.restsOn(p, parts);
                at = on == null ? null : on.name();
            }
        }
        return false;
    }

    /** The leg {@code name} is, or hangs under (by its parent, or by an adoption already made), or null. */
    private static String legOf(String name, Map<String, CreatureSculpt.Part> byName, Map<String, String> adopted) {
        Set<String> seen = new LinkedHashSet<>();
        String at = name;
        String leg = null;
        while (at != null && seen.add(at)) {
            CreatureSculpt.Part p = byName.get(at);
            if (p == null) {
                break;
            }
            if (isLeg(p)) {
                leg = at;   // the topmost leg of the chain: an upper and a lower leg are one leg
            } else if (!adopted.containsKey(at)) {
                break;      // the leg's own carrier (the body), or no leg at all
            }
            at = adopted.containsKey(at) ? adopted.get(at) : p.parent();
        }
        return leg;
    }

    /** Does {@code carrier} hang (at any depth) from {@code name}? Hanging {@code name} under it would make a cycle. */
    private static boolean above(String carrier, String name, Map<String, CreatureSculpt.Part> byName,
                                 Map<String, String> adopted) {
        Set<String> seen = new LinkedHashSet<>();
        String at = carrier;
        while (at != null && seen.add(at)) {
            if (at.equals(name)) {
                return true;
            }
            CreatureSculpt.Part p = byName.get(at);
            at = adopted.containsKey(at) ? adopted.get(at) : p == null ? null : p.parent();
        }
        return false;
    }

    /** min x, y, z then max x, y, z of eight corners; null for none. */
    private static float[] bounds(float[][] corners) {
        if (corners == null || corners.length == 0) {
            return null;
        }
        float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE,
                -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        for (float[] c : corners) {
            for (int k = 0; k < 3; k++) {
                b[k] = Math.min(b[k], c[k]);
                b[k + 3] = Math.max(b[k + 3], c[k]);
            }
        }
        return b;
    }

    /** How much of the smaller of two footprints (x by z) the two share; 0 when either has none. */
    private static float footprintShare(float[] me, float[] it) {
        float mine = (me[3] - me[0]) * (me[5] - me[2]);
        float its = (it[3] - it[0]) * (it[5] - it[2]);
        float area = Math.min(mine, its);
        if (area <= 0f) {
            return 0f;
        }
        float x = Math.min(me[3], it[3]) - Math.max(me[0], it[0]);
        float z = Math.min(me[5], it[5]) - Math.max(me[2], it[2]);
        return x <= 0f || z <= 0f ? 0f : x * z / area;
    }
}
