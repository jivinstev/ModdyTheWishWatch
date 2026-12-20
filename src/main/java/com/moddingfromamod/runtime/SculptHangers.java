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
 *   <li>seen from above, at least {@link #MOSTLY} of the part's own footprint lies within the carrier's;</li>
 *   <li>it hangs under ONE leg. A part under two legs (a board both feet stand on) stays where it is.</li>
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

    /** At least this share of a part's footprint (x by z) within its carrier's makes it hang under that carrier. */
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
            if (footprintShare(me, it) < MOSTLY) {
                continue;
            }
            legs.add(leg);
            float gap = Math.abs(top - bottom);
            if (gap < bestGap) {
                bestGap = gap;
                best = on;
            }
        }
        return legs.size() == 1 ? best : null;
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

    /** How much of {@code me}'s footprint (x by z) lies within {@code it}'s; 0 for a part with no footprint. */
    private static float footprintShare(float[] me, float[] it) {
        float area = (me[3] - me[0]) * (me[5] - me[2]);
        if (area <= 0f) {
            return 0f;
        }
        float x = Math.min(me[3], it[3]) - Math.max(me[0], it[0]);
        float z = Math.min(me[5], it[5]) - Math.max(me[2], it[2]);
        return x <= 0f || z <= 0f ? 0f : x * z / area;
    }
}
