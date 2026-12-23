package com.moddingfromamod.runtime;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * <b>What is worn on a moving limb moves with it.</b>
 *
 * <p>{@link SculptLimbAdoption} hangs a foot, a hand or a claw from the limb it sits under. A band round an upper
 * arm, a stud on a forearm, a cuff, a stripe across a tail, a smile on a snout is none of those: it sits ON the limb,
 * part way along it, and a sculpt often hangs it from the body or from nothing. The limb then swings away from it:
 * a band round an upper arm hung from the body is left 1.9 px behind its arm at the top of the attack
 * ({@code RigMotionSculptsTest}), and a smile hung beside a snout stays where the snout was when the head nods.
 *
 * <p>A part RIDES a moving limb when:
 * <ul>
 *   <li>it moves on its own with nothing: it is no limb, wing, tail, fin, neck or trunk itself, it is in no moving
 *       limb's chain already, and nothing that moves hangs from it;</li>
 *   <li>it is smaller than the limb box it rides on;</li>
 *   <li>it touches that box (within {@link #FLUSH} units) and at least half of it lies ON it (inside it, or within
 *       {@link #NEAR} unit of it: a band a little wider than its arm), more of it than on any still part it
 *       touches;</li>
 *   <li>it rides ONE limb. A part that two limbs share (a buckle between both arms, a plate where a head meets a
 *       jaw) stays where it is: hung from either, the other would leave it.</li>
 * </ul>
 * The moving limbs are the bones the clips and the rig turn: the swung arms and legs, every limb the rig walks, the
 * tail, the head and a jaw, and every box that already hangs from one of them (a forearm, a snout). A part that
 * rides is hung from the box it rides on, re-expressed so the creature at rest is exactly as it was
 * ({@link SculptLimbAdoption#reexpress}); riders are found to a fixed point, so a stud on a band rides the band once
 * the band rides the arm.
 *
 * <p>Applied with {@link SculptLimbAdoption} wherever a creature is sculpted or placed, so saved creatures get it
 * too; {@link SculptLimbAdoption#adoptions} reports both. Pure and Minecraft-free.
 */
public final class SculptRiders {

    private SculptRiders() {
    }

    /** Flush: the gap (units) at which a part still lies ON another. */
    static final float FLUSH = 0.25f;

    /** At least this share of a part's volume on a limb box (within {@link #NEAR}) makes it ride that box. */
    static final float MOSTLY = 0.5f;

    /** "On" a box: inside it or within this many units of it, so a band a little wider than its arm is on it. */
    static final float NEAR = 1f;

    /** Name words of a part the rig turns in its own right, so never a rider: beyond the limbs and the head. */
    private static final List<String> MOVERS = List.of("tail", "fluke", "jaw");

    /** Name words of something WORN: an "armBand" or a "legStud" is no arm or leg of its own. */
    private static final List<String> WORN = List.of("band", "stud", "cuff", "bracelet", "bangle", "ring",
            "strap", "stripe", "spot", "patch", "gem", "jewel", "bead", "trim", "wrap", "sleeve", "guard");

    /** Is this a bone the clips or the rig turn: an arm or leg, a tail, a head or a jaw? */
    static boolean moves(String name) {
        if (name == null) {
            return false;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        if (!SculptLimbAdoption.SWUNG.contains(name)) {
            for (String w : WORN) {
                if (lower.contains(w)) {
                    return false;
                }
            }
        }
        if (SculptLimbAdoption.SWUNG.contains(name) || SculptLimbAdoption.isLimbName(name)
                || SculptHeadAdoption.isHeadBone(name)) {
            return true;
        }
        String n = name.toLowerCase(Locale.ROOT);
        for (String w : MOVERS) {
            if (n.contains(w)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Which parts ride a moving limb, and the box each is hung from. {@code already} holds the adoptions made
     * before this pass (name to new parent; to null for a part that pass left with the trunk on purpose); a part
     * in it is not looked at again.
     */
    public static Map<String, String> riders(List<CreatureSculpt.Part> parts, Map<String, String> already) {
        Map<String, String> out = new LinkedHashMap<>();
        if (parts == null || parts.size() < 2) {
            return out;
        }
        Map<String, CreatureSculpt.Part> byName = new LinkedHashMap<>();
        for (CreatureSculpt.Part p : parts) {
            byName.putIfAbsent(p.name(), p);
        }
        Map<String, String> parent = new HashMap<>();
        for (CreatureSculpt.Part p : byName.values()) {
            String to = already.containsKey(p.name()) && already.get(p.name()) != null ? already.get(p.name())
                    : p.parent();
            if (to != null && byName.containsKey(to) && !to.equals(p.name())) {
                parent.put(p.name(), to);
            }
        }
        Map<String, float[][]> box = SculptLimbAdoption.restCorners(parts);
        boolean grew = true;
        while (grew) {
            grew = false;
            for (CreatureSculpt.Part d : byName.values()) {
                String name = d.name();
                if (out.containsKey(name) || already.containsKey(name) || moves(name)
                        || SculptLimbAdoption.movesOnItsOwn(name) || limbOf(name, parent) != null
                        || carriesAMover(name, parent, byName) || somethingStillRestsOn(d, parts, parent)) {
                    continue;
                }
                String target = rides(name, byName, parent, box);
                if (target != null) {
                    out.put(name, target);
                    parent.put(name, target);
                    grew = true;
                }
            }
        }
        return out;
    }

    /** The one limb box {@code name} rides, or null: none, or two limbs share it. */
    private static String rides(String name, Map<String, CreatureSculpt.Part> byName, Map<String, String> parent,
                                Map<String, float[][]> box) {
        float[][] mine = box.get(name);
        float myVolume = SculptBoxes.volume(mine);
        Set<String> limbs = new LinkedHashSet<>();
        String best = null;
        float bestShare = -1f;
        float bestStill = 0f;
        float bestInside = 0f;
        float stillInside = 0f;
        for (CreatureSculpt.Part o : byName.values()) {
            String on = o.name();
            if (on.equals(name) || hangsFrom(on, name, parent)) {
                continue;
            }
            float[][] other = box.get(on);
            if (SculptBoxes.distance(mine, other) > FLUSH) {
                continue;
            }
            float share = SculptBoxes.shareNear(mine, other, NEAR);
            float inside = SculptBoxes.shareInside(mine, other);
            String limb = limbOf(on, parent);
            if (limb == null) {
                bestStill = Math.max(bestStill, share);
                stillInside = Math.max(stillInside, inside);
                continue;
            }
            if (SculptBoxes.volume(other) <= myVolume) {
                continue;
            }
            limbs.add(limb);
            if (share > bestShare || (share == bestShare && inside > bestInside)) {
                bestShare = share;
                bestInside = inside;
                best = on;
            }
        }
        if (limbs.size() != 1 || best == null) {
            return null;
        }
        // on the limb more than on anything still; as much on both, then more of it INSIDE the limb (a stud sunk
        // in the arm beside a band that stays with the body)
        boolean more = bestShare > bestStill || (bestShare == bestStill && bestInside > stillInside);
        return bestShare >= MOSTLY && more ? best : null;
    }

    /** The moving limb {@code name} is (or hangs from, at any depth), or null. */
    static String limbOf(String name, Map<String, String> parent) {
        Set<String> seen = new LinkedHashSet<>();
        String at = name;
        while (at != null && seen.add(at)) {
            if (moves(at)) {
                return at;
            }
            at = parent.get(at);
        }
        return null;
    }

    private static boolean hangsFrom(String name, String ancestor, Map<String, String> parent) {
        Set<String> seen = new LinkedHashSet<>();
        String at = name;
        while (at != null && seen.add(at)) {
            if (at.equals(ancestor)) {
                return true;
            }
            at = parent.get(at);
        }
        return false;
    }

    /** Does a limb, tail, wing or the like hang from {@code name}? Moving it would drag that along. */
    private static boolean carriesAMover(String name, Map<String, String> parent,
                                         Map<String, CreatureSculpt.Part> byName) {
        for (String n : byName.keySet()) {
            if (!n.equals(name) && hangsFrom(n, name, parent)
                    && (moves(n) || SculptLimbAdoption.movesOnItsOwn(n))) {
                return true;
            }
        }
        return false;
    }

    /** Does a still part rest on {@code d} (hangs from nothing else that moves)? It would be left in the air. */
    private static boolean somethingStillRestsOn(CreatureSculpt.Part d, List<CreatureSculpt.Part> parts,
                                                 Map<String, String> parent) {
        float[] mine = {Math.abs(d.to()[0] - d.from()[0]), Math.abs(d.to()[1] - d.from()[1]),
                Math.abs(d.to()[2] - d.from()[2])};
        for (CreatureSculpt.Part q : parts) {
            if (q == d || hangsFrom(q.name(), d.name(), parent) || limbOf(q.name(), parent) != null) {
                continue;
            }
            float[] its = {Math.abs(q.to()[0] - q.from()[0]), Math.abs(q.to()[1] - q.from()[1]),
                    Math.abs(q.to()[2] - q.from()[2])};
            if (its[0] * its[1] * its[2] < mine[0] * mine[1] * mine[2]) {
                continue;   // a smaller thing on it (a stud on a band) rides along with it, as a rider itself
            }
            CreatureSculpt.Part on = SculptBase.restsOn(q, parts);
            if (on == d && !parent.containsKey(q.name())) {
                return true;
            }
        }
        return false;
    }
}
