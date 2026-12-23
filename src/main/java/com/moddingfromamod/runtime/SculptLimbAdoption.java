package com.moddingfromamod.runtime;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Hang what rides on a moving limb FROM that limb.</b>
 *
 * <p>The standard clips ({@link CreatureFiles}) swing the bones named {@link #SWUNG}, and the rig's
 * own walk, sit, lie and jump turn every leg it finds by name ({@code RigAnatomy}: any part named for a
 * {@link #LIMB_WORDS limb} at the top of its chain). A foot, a hand, a claw or a paw pad sculpted
 * beside its limb rather than under it does not move with it, so every stride, swipe or lie-down
 * leaves it in the air. Measured over 57 archived creatures once the body stopped bobbing: 7 still
 * came apart when posed, every one this — Spikor's claws and Chucko's glove left behind by the
 * attack, the starter cat's back paws by its own hind legs.
 *
 * <p>A part that hangs under a leg's end, though wider than the leg (a sock, the shoe under it), is adopted by
 * {@link SculptHangers}' rule. Otherwise a part is adopted by limb {@code L} when:
 * <ul>
 *   <li>it is not itself in a limb chain: it is a root, or it hangs from a carrier that is no limb and
 *       hangs from none (the body, the torso) — generated creatures hang their feet from {@code body};</li>
 *   <li>{@code L} is the part it rests on most, of those at least as big as it (the carrier rule
 *       {@link SculptBase} uses for an edit, asked of the boxes whatever the part's parent says);</li>
 *   <li>{@code L} is a limb ({@link #isLimb}), or a part already adopted (a second claw on the first);</li>
 *   <li>a part named as a limb itself (a foot) is adopted only BELOW the limb it rests on, so an upper
 *       leg box is never hung from the lower one, which would move the leg's hip.</li>
 * </ul>
 *
 * <p><b>It never changes what the creature looks like at rest.</b> A child inherits everything above
 * it, so where the new parent chain differs from the old one at rest (a tilted limb, a tilted body)
 * the part is re-expressed in the limb's rest frame ({@link #reexpress}): its rotation becomes
 * {@code G·R} and its pivot {@code G(pivot)}, and its box moves with its pivot, where {@code G} is the
 * rest transform from the old parent's frame into the limb's. Untilted, {@code G} is the identity and
 * the part is copied as it was. A part's own children come with it unchanged.
 *
 * <p>Pure and Minecraft-free.
 */
public final class SculptLimbAdoption {

    /** The bones the standard clips swing. {@code SculptLimbAdoptionTest} holds this to the clips. */
    public static final Set<String> SWUNG = Set.of("armL", "armR", "legL", "legR");

    /**
     * Name words of a limb: what the rig's anatomy reads as a leg when it reaches the ground
     * ({@code RigAnatomy.limb} asks {@link #isLimbName}, so the two never disagree).
     */
    public static final List<String> LIMB_WORDS = List.of("leg", "arm", "paw", "foot", "feet", "hoof", "thigh",
            "shin", "limb");

    private SculptLimbAdoption() {
    }

    /**
     * Is this a limb by NAME, as the rig reads one: a limb word, but not armour, a finger or a claw,
     * and of the kits' boxes only the leg row.
     */
    public static boolean isLimbName(String name) {
        if (name == null) {
            return false;
        }
        String n = name.toLowerCase(Locale.ROOT);
        if (n.contains("armor") || n.contains("armour") || n.contains("finger") || n.contains("claw")) {
            return false;
        }
        if (n.startsWith(SculptKits.MARK)) {
            // A kit's boxes are decoration -- except the leg row, which IS the legs.
            return n.startsWith(SculptKits.MARK + "leg_row");
        }
        for (String w : LIMB_WORDS) {
            if (n.contains(w)) {
                return true;
            }
        }
        return false;
    }

    /** A limb something may hang from: a clip bone or a limb by name. */
    static boolean isLimb(CreatureSculpt.Part p) {
        return SWUNG.contains(p.name()) || isLimbName(p.name());
    }

    /**
     * The creature with each riding part hung from its limb ({@link #adoptions}: what rides under a limb's end, and
     * what is worn on it, {@link SculptRiders}), then every moving limb's root reaching into what it hangs from
     * ({@link SculptJoints}); the SAME list when nothing changed.
     */
    public static List<CreatureSculpt.Part> adopt(List<CreatureSculpt.Part> parts) {
        return SculptJoints.close(hung(parts));
    }

    private static List<CreatureSculpt.Part> hung(List<CreatureSculpt.Part> parts) {
        Map<String, String> moves = adoptions(parts);
        if (moves.isEmpty()) {
            return parts;
        }
        List<CreatureSculpt.Part> out = new ArrayList<>(parts);
        // A part hung from one that is itself adopted goes after it, so it is re-expressed in its new frame.
        Set<String> done = new LinkedHashSet<>();
        while (done.size() < moves.size()) {
            for (Map.Entry<String, String> m : moves.entrySet()) {
                if (done.contains(m.getKey()) || (moves.containsKey(m.getValue()) && !done.contains(m.getValue()))) {
                    continue;
                }
                hang(out, m.getKey(), m.getValue());
                done.add(m.getKey());
            }
        }
        return out;
    }

    /** {@code name} re-expressed under {@code limb} in {@code parts}, its own hangers moved with its frame. */
    private static void hang(List<CreatureSculpt.Part> parts, String name, String limb) {
        Map<String, CreatureSculpt.Part> byName = byName(parts);
        CreatureSculpt.Part p = byName.get(name);
        CreatureSculpt.Part now = reexpress(p, byName.get(limb), byName, new HashMap<>());
        float[] d = {now.pivot()[0] - pivot(p)[0], now.pivot()[1] - pivot(p)[1], now.pivot()[2] - pivot(p)[2]};
        boolean shifted = d[0] != 0f || d[1] != 0f || d[2] != 0f;
        for (int i = 0; i < parts.size(); i++) {
            CreatureSculpt.Part q = parts.get(i);
            if (q == p) {
                parts.set(i, now);
            } else if (shifted && q != byName.get(limb) && hangsFrom(q, p, byName)) {
                // a child draws in its parent's frame, which moved with the box: move it the same way
                parts.set(i, SculptBase.moved(q, d));
            }
        }
    }

    /** Which parts {@link #adopt} re-parents, and to which limb, so the tool can say so. */
    public static Map<String, String> adoptions(List<CreatureSculpt.Part> parts) {
        Map<String, String> out = new LinkedHashMap<>();
        if (parts == null || parts.size() < 2) {
            return out;
        }
        Map<String, CreatureSculpt.Part> byName = byName(parts);
        Map<String, float[][]> box = restCorners(parts);
        // To a fixed point: a second claw resting on the first rides the arm too (Spikor's did).
        boolean grew = true;
        while (grew) {
            grew = false;
            for (CreatureSculpt.Part p : parts) {
                if (out.containsKey(p.name()) || SWUNG.contains(p.name())
                        || SculptHeadAdoption.isHeadBone(p.name()) || !freeOfLimbs(p, byName)) {
                    continue;
                }
                if (movesOnItsOwn(p.name())) {
                    continue;
                }
                // What hangs under a leg's end, whatever its size (a sock, the shoe under it), FIRST: a part whose top
                // meets a leg's bottom belongs to THAT leg, never to a neighbour it touches side by side. Measured:
                // two shoes the same size side by side, each under its own leg; the right one rested on the left
                // shoe (the carrier rule takes the bigger box, and its leg was smaller) and was hung from it, so the
                // sit carried it off with the left leg, 14.6 px from its own.
                String under = SculptHangers.under(p.name(), byName, out, box);
                String to = under == null || under.equals(p.parent()) ? null : under;
                CreatureSculpt.Part on = to != null ? null : SculptBase.restsOn(p, parts);
                if (on != null && !on.name().equals(p.parent()) && !hangsFrom(on, p, byName)) {
                    boolean riding = out.containsKey(on.name());
                    boolean limb = !riding && isLimb(on);
                    // What rides a limb hangs from its far end: a foot, a hand, a claw sits LOWER than the limb's
                    // middle; a belly, a haunch, a hip spike or an upper leg box beside it belongs to the body or
                    // is the leg's own top. A second claw on the first may sit beside it, but not on top of it.
                    boolean below = limb ? middle(p, 1) < middle(on, 1) : riding && middle(p, 1) < hi(on, 1);
                    to = below ? on.name() : null;
                }
                if (to == null) {
                    continue;
                }
                out.put(p.name(), to);
                grew = true;
            }
        }
        // A part that something else rests on and stays behind with (a snail's sole under its shell and
        // tail) is the trunk's, not the limb's: moving it would leave what it carries in the air. Dropping
        // one may strand what rode it, so to a fixed point again.
        Set<String> kept = new LinkedHashSet<>();   // what the trunk keeps: never a rider either
        boolean dropped = true;
        while (dropped) {
            dropped = false;
            for (CreatureSculpt.Part q : parts) {
                if (q.parent() != null || out.containsKey(q.name()) || isLimb(q)) {
                    continue;
                }
                CreatureSculpt.Part on = SculptBase.restsOn(q, parts);
                if (on != null && out.containsKey(on.name())) {
                    out.remove(on.name());
                    kept.add(on.name());
                    dropped = true;
                }
            }
            for (Map.Entry<String, String> e : new ArrayList<>(out.entrySet())) {
                String to = e.getValue();
                if (!out.containsKey(to) && !isLimb(byName.get(to))) {
                    out.remove(e.getKey());
                    dropped = true;
                }
            }
        }
        // Then what is worn ON a moving limb, part way along it: a band, a stud, a smile on a snout.
        Map<String, String> before = new LinkedHashMap<>(out);
        for (String k : kept) {
            before.put(k, null);
        }
        out.putAll(SculptRiders.riders(parts, before));
        return out;
    }

    /** A part the rig hinges in its own right, or the trunk: never hung from a limb. */
    private static final List<String> OWN_MOVERS = List.of("wing", "tail", "fluke", "fin", "flipper", "tentacle",
            "tendril", "neck", "body", "torso", "belly", "chest");

    static boolean movesOnItsOwn(String name) {
        String n = name.toLowerCase(Locale.ROOT).replace("finger", "");
        for (String w : OWN_MOVERS) {
            if (n.contains(w)) {
                return true;
            }
        }
        return false;
    }

    /** Neither the part's parent nor anything above it is a limb: it is a root or hangs from the body. */
    private static boolean freeOfLimbs(CreatureSculpt.Part p, Map<String, CreatureSculpt.Part> byName) {
        Set<String> seen = new LinkedHashSet<>();
        CreatureSculpt.Part at = parentOf(p, byName);
        while (at != null && seen.add(at.name())) {
            if (isLimb(at)) {
                return false;
            }
            at = parentOf(at, byName);
        }
        return true;
    }

    /** Does {@code p} hang (at any depth) from {@code ancestor}? Adopting it would make a cycle. */
    private static boolean hangsFrom(CreatureSculpt.Part p, CreatureSculpt.Part ancestor,
                                     Map<String, CreatureSculpt.Part> byName) {
        Set<String> seen = new LinkedHashSet<>();
        CreatureSculpt.Part at = p;
        while (at != null && seen.add(at.name())) {
            if (at.name().equals(ancestor.name())) {
                return true;
            }
            at = parentOf(at, byName);
        }
        return false;
    }

    // ===================== keeping the rest pose =====================

    /** A rest transform in the rig's convention: x' = q·x + t. */
    private record Rest(Quaternionf q, Vector3f t) {
        Vector3f apply(Vector3f v) {
            return new Vector3f(v).rotate(q).add(t);
        }

        Rest then(Rest inner) {   // this ∘ inner
            return new Rest(new Quaternionf(q).mul(inner.q), apply(inner.t));
        }

        Rest inverse() {
            Quaternionf qi = new Quaternionf(q).conjugate();
            return new Rest(qi, new Vector3f(t).rotate(qi).negate());
        }
    }

    /**
     * {@code p} hung from {@code limb}, drawn exactly where it was at rest.
     *
     * <p>The rig draws a part as {@code W(parent) ∘ [rotate R about pivot]} on X-mirrored coordinates
     * with the raw angles ({@code RigTransform.mirrorX}; the mod renderer's own convention is the same
     * transform). With {@code G = W(limb)⁻¹ ∘ W(old parent)} at rest, the new part has rotation
     * {@code G·R}, pivot {@code G(pivot)} and its box moved by {@code G(pivot) − pivot}: then
     * {@code W(limb) ∘ T'} is {@code W(old parent) ∘ T} at every point of the box.
     */
    static CreatureSculpt.Part reexpress(CreatureSculpt.Part p, CreatureSculpt.Part limb,
                                         Map<String, CreatureSculpt.Part> byName, Map<String, Rest> memo) {
        Rest g = world(limb, byName, memo, new LinkedHashSet<>()).inverse()
                .then(world(parentOf(p, byName), byName, memo, new LinkedHashSet<>()));
        float[] pivot = pivot(p);
        if (isIdentity(g)) {
            return new CreatureSculpt.Part(p.name(), limb.name(), p.pivot(), p.from(), p.to(), p.colour(),
                    p.rotation(), p.inflate(), p.pattern(), p.patternColour());
        }
        Vector3f pivotM = new Vector3f(-pivot[0], pivot[1], pivot[2]);
        Vector3f nowM = g.apply(pivotM);
        float[] now = {-nowM.x, nowM.y, nowM.z};
        float[] d = {now[0] - pivot[0], now[1] - pivot[1], now[2] - pivot[2]};
        Quaternionf r = new Quaternionf(g.q).mul(rotation(p.rotation()));
        Vector3f e = r.getEulerAnglesZYX(new Vector3f());
        float[] rot = {round((float) Math.toDegrees(e.x)), round((float) Math.toDegrees(e.y)),
                round((float) Math.toDegrees(e.z))};
        return new CreatureSculpt.Part(p.name(), limb.name(), now,
                new float[]{p.from()[0] + d[0], p.from()[1] + d[1], p.from()[2] + d[2]},
                new float[]{p.to()[0] + d[0], p.to()[1] + d[1], p.to()[2] + d[2]},
                p.colour(), rot, p.inflate(), p.pattern(), p.patternColour());
    }

    /**
     * Every part's eight corners at rest, in the rig's mirrored model space (x turned round, the raw angles, as
     * {@code RigLocomotion.corners} draws an unposed creature before it is centred). Corner {@code i} takes
     * {@code to} on axis {@code k} when bit {@code k} is set ({@link SculptBoxes}).
     */
    static Map<String, float[][]> restCorners(List<CreatureSculpt.Part> parts) {
        Map<String, CreatureSculpt.Part> byName = byName(parts);
        Map<String, Rest> memo = new HashMap<>();
        Map<String, float[][]> out = new LinkedHashMap<>();
        for (CreatureSculpt.Part p : parts) {
            if (out.containsKey(p.name())) {
                continue;
            }
            Rest w = world(p, byName, memo, new LinkedHashSet<>());
            float[][] cs = new float[8][];
            for (int i = 0; i < 8; i++) {
                Vector3f v = new Vector3f(-((i & 1) == 0 ? p.from()[0] : p.to()[0]),
                        (i & 2) == 0 ? p.from()[1] : p.to()[1], (i & 4) == 0 ? p.from()[2] : p.to()[2]);
                Vector3f r = w.apply(v);
                cs[i] = new float[]{r.x, r.y, r.z};
            }
            out.put(p.name(), cs);
        }
        return out;
    }

    /** The part's rest transform from model space, every ancestor included (identity for null). */
    private static Rest world(CreatureSculpt.Part p, Map<String, CreatureSculpt.Part> byName,
                              Map<String, Rest> memo, Set<String> visiting) {
        if (p == null) {
            return new Rest(new Quaternionf(), new Vector3f());
        }
        Rest done = memo.get(p.name());
        if (done != null) {
            return done;
        }
        Rest up = visiting.add(p.name()) ? world(parentOf(p, byName), byName, memo, visiting)
                : new Rest(new Quaternionf(), new Vector3f());
        float[] pv = pivot(p);
        Vector3f pivotM = new Vector3f(-pv[0], pv[1], pv[2]);
        Quaternionf q = rotation(p.rotation());
        Rest own = new Rest(q, new Vector3f(pivotM).sub(new Vector3f(pivotM).rotate(q)));
        Rest w = up.then(own);
        memo.put(p.name(), w);
        return w;
    }

    /** Bedrock's Z-Y-X order in degrees, as {@code RigTransform.rotation}. */
    private static Quaternionf rotation(float[] deg) {
        Quaternionf q = new Quaternionf();
        if (deg == null) {
            return q;
        }
        return q.rotateZ((float) Math.toRadians(deg[2])).rotateY((float) Math.toRadians(deg[1]))
                .rotateX((float) Math.toRadians(deg[0]));
    }

    private static boolean isIdentity(Rest r) {
        return Math.abs(Math.abs(r.q.w) - 1f) < 1e-7f && r.t.lengthSquared() < 1e-10f;
    }

    /** Angles to a thousandth of a degree: float noise from the round trip, not a tilt. */
    private static float round(float deg) {
        float r = Math.round(deg * 1000f) / 1000f;
        return r == 0f ? 0f : r;
    }

    private static float[] pivot(CreatureSculpt.Part p) {
        if (p.pivot() != null) {
            return p.pivot();
        }
        return new float[]{middle(p, 0), middle(p, 1), middle(p, 2)};
    }

    private static float hi(CreatureSculpt.Part p, int axis) {
        return Math.max(p.from()[axis], p.to()[axis]);
    }

    private static float middle(CreatureSculpt.Part p, int axis) {
        return (p.from()[axis] + p.to()[axis]) / 2f;
    }

    private static CreatureSculpt.Part parentOf(CreatureSculpt.Part p, Map<String, CreatureSculpt.Part> byName) {
        if (p == null || p.parent() == null) {
            return null;
        }
        CreatureSculpt.Part up = byName.get(p.parent());
        return up == p ? null : up;
    }

    private static Map<String, CreatureSculpt.Part> byName(List<CreatureSculpt.Part> parts) {
        Map<String, CreatureSculpt.Part> out = new LinkedHashMap<>();
        for (CreatureSculpt.Part p : parts) {
            out.putIfAbsent(p.name(), p);
        }
        return out;
    }
}
