package com.moddingfromamod.vanilla;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.moddingfromamod.runtime.CreatureSculpt;
import com.moddingfromamod.runtime.SculptOrientation;

/**
 * <b>Which of a sculpt's boxes are its legs, wings, tail, fins, tentacles and eyes, and where each
 * one is JOINTED</b> — read off the parts in rig space, so every
 * creature already in the world gets a flap, a swim, a hop and a sit with no keyframe authored.
 *
 * <p>This is how vanilla does it: a parrot flaps on {@code flapAngle}, a bee on
 * {@code cos(ageInTicks)}, a cod's tail on {@code sin(0.6·ageInTicks)}, a wolf sits on
 * {@code isInSittingPose} — each a few lines in its own model's {@code setupAnim}, keyed on the
 * model's own named parts. A wished creature has no model class, so the names and positions of
 * its boxes are the only anatomy there is.
 *
 * <h2>The two rules worth knowing before changing this</h2>
 *
 * <ul>
 *   <li><b>A leg is a limb that REACHES THE GROUND, and front or hind is a position, not a
 *       name.</b> The starter cat calls its hind legs {@code armL}/{@code armR} and the wolf does
 *       the same; a biped's arms are limbs that do not reach the ground and are left to the clip.
 *       A name rule alone would have sat the cat on its front paws.</li>
 *   <li><b>Every joint is a HINGE at the edge where the part meets the body</b>, never the bone's
 *       own pivot. The wing kit pivots each panel at its own middle (it was written for a rest
 *       tilt), so a flap about the pivot would spin each panel in place — three detached plates
 *       rotating in the air. The hinge is computed here and the pose generator turns about it by
 *       an exact position correction, so the rest geometry is untouched.</li>
 * </ul>
 *
 * <p>Pure: no Minecraft. Everything is in sculpt units, rig space (mirrored and mass-centred,
 * {@link RigFit#intoRigSpace}).
 */
public final class RigAnatomy {

    /**
     * A ground-reaching limb. {@code hip} is the hinge it turns about: the top of the box for a leg
     * that stands under the body, and the point where it JOINS the body for a {@code sprawl}ing one
     * (an insect's or a spider's, whose foot is planted far out to the side of its hip) — turning a
     * sprawled leg about the middle of its own box would swing its root out of the body.
     */
    public record Leg(String bone, boolean front, float[] hip, float length, boolean sprawl,
                      float[] foot) {

        public Leg(String bone, boolean front, float[] hip, float length) {
            this(bone, front, hip, length, false, new float[]{hip[0], hip[1] - length, hip[2]});
        }
    }

    /**
     * A wing panel; {@code side} is the sign of its X, and every panel of a side shares a hinge.
     *
     * <p>{@code upright}: the side's panels stand on edge, thin front to back (the swept, bat,
     * dragon and butterfly kits build them that way, and so do many hand-sculpted wings). Turned
     * about the body's long axis as it is, such a wing swings within its own plane and slices the
     * air edge first instead of pushing it down, so in flight it is first laid flat about
     * {@code attach}: the point on its ATTACHMENT edge where it meets the body (the top of the innermost
     * panel, held to the body's top and its length), and the flap then turns about that same point.
     * {@code lay} is which way it lies: -1 turns the panel below the attachment back (a wing hung from its
     * top), +1 the panel above it (a membrane standing up over the back). See {@link #uprightPanels}.
     */
    public record Wing(String bone, int side, float[] hinge, int rank, boolean hanging,
                       boolean upright, float[] attach, int lay) {
    }

    /**
     * A box is a PLATE when its thinnest dimension is at most this fraction of its middle one. A
     * feather rod (two thin dimensions alike) is not a plate, so it votes neither way. A small kit
     * wing read whole (seven wide, five tall, three deep) is just inside it.
     */
    static final float PLATE_RATIO = 0.6f;
    /** A plate is upright when its face points within this many degrees of the body's long axis. */
    static final float UPRIGHT_DEGREES = 40f;

    /** One tail segment, joint at the end nearest the body; {@code index} counts outwards. */
    public record Tail(String bone, float[] joint, int index) {
    }

    /** A fin ({@code side} 0 for a dorsal fin on the centre line), hinged at its inner edge. */
    public record Fin(String bone, int side, float[] hinge) {
    }

    /** A tentacle, hinged at its top; {@code out} is the horizontal unit vector away from the body. */
    public record Tentacle(String bone, float[] hinge, float[] out) {
    }

    /** An eye or pupil, and the move (model units) that sinks it into the head when it closes. */
    public record Eye(String bone, float[] sink) {
    }

    private final List<CreatureSculpt.Part> parts;
    private final int front;
    private final float groundY;
    private final float topY;
    private final float bodyBottomY;
    private final String body;
    private final String head;
    private final List<Leg> legs;
    private final List<Wing> wings;
    private final List<Tail> tails;
    private final List<Fin> fins;
    private final List<Tentacle> tentacles;
    private final List<Eye> eyes;
    /** Each bone's subtree corners at rest, asked for by the walk ({@link #restCorners}). */
    private final Map<String, float[][]> restCorners = new java.util.concurrent.ConcurrentHashMap<>();

    private RigAnatomy(List<CreatureSculpt.Part> parts, int front, float groundY, float topY,
                       float bodyBottomY, String body, String head, List<Leg> legs,
                       List<Wing> wings, List<Tail> tails, List<Fin> fins,
                       List<Tentacle> tentacles, List<Eye> eyes) {
        this.parts = parts;
        this.front = front;
        this.groundY = groundY;
        this.topY = topY;
        this.bodyBottomY = bodyBottomY;
        this.body = body;
        this.head = head;
        this.legs = legs;
        this.wings = wings;
        this.tails = tails;
        this.fins = fins;
        this.tentacles = tentacles;
        this.eyes = eyes;
    }

    public List<CreatureSculpt.Part> parts() {
        return parts;
    }

    /** +1 when the creature's face is at +Z in rig space, -1 at -Z (the usual). */
    public int front() {
        return front;
    }

    public float groundY() {
        return groundY;
    }

    public float topY() {
        return topY;
    }

    /** The underside of the body box: the height a belly sits at when it lies down. */
    public float bodyBottomY() {
        return bodyBottomY;
    }

    public String body() {
        return body;
    }

    public String head() {
        return head;
    }

    public List<Leg> legs() {
        return legs;
    }

    /** Every corner, at rest in rig space, of {@code bone} and everything that hangs from it. */
    public float[][] restCorners(String bone) {
        return restCorners.computeIfAbsent(bone, b -> {
            Map<String, float[][]> all = RigLocomotion.corners(parts, Map.of(), null);
            List<float[]> out = new ArrayList<>();
            for (String n : RigLocomotion.subtree(parts, b)) {
                float[][] cs = all.get(n);
                if (cs != null) {
                    out.addAll(List.of(cs));
                }
            }
            return out.toArray(new float[0][]);
        });
    }

    public List<Wing> wings() {
        return wings;
    }

    /**
     * This anatomy with no wing read as upright: the flight pose exactly as it was before upright
     * wings were laid flat. Only the tests use it, as the "before" side of a comparison.
     */
    RigAnatomy withoutUprightWings() {
        List<Wing> flat = new ArrayList<>(wings.size());
        for (Wing w : wings) {
            flat.add(new Wing(w.bone(), w.side(), w.hinge(), w.rank(), w.hanging(), false,
                    w.attach(), w.lay()));
        }
        return new RigAnatomy(parts, front, groundY, topY, bodyBottomY, body, head, legs,
                List.copyOf(flat), tails, fins, tentacles, eyes);
    }

    public List<Tail> tails() {
        return tails;
    }

    public List<Fin> fins() {
        return fins;
    }

    public List<Tentacle> tentacles() {
        return tentacles;
    }

    public List<Eye> eyes() {
        return eyes;
    }

    /** Legs both before and behind the middle: it sits like a dog rather than like a doll. */
    public boolean quadruped() {
        boolean f = false;
        boolean h = false;
        for (Leg l : legs) {
            f |= l.front();
            h |= !l.front();
        }
        return f && h;
    }

    /** The longest leg, or 0 for a creature with none. */
    public float legLength() {
        float out = 0f;
        for (Leg l : legs) {
            out = Math.max(out, l.length());
        }
        return out;
    }

    // ===================== reading a sculpt =====================

    /**
     * Read a creature's anatomy.
     *
     * @param rigSpaceParts the parts as the rig holds them ({@link RigFit#intoRigSpace})
     */
    public static RigAnatomy of(List<CreatureSculpt.Part> rigSpaceParts) {
        List<CreatureSculpt.Part> parts = rigSpaceParts == null ? List.of() : rigSpaceParts;
        Map<String, CreatureSculpt.Part> byName = new LinkedHashMap<>();
        for (CreatureSculpt.Part p : parts) {
            byName.putIfAbsent(p.name(), p);
        }
        // Where each box really is at rest -- a rest tilt moves corners, and the ground is where
        // the lowest corner is, not where the lowest `from` is.
        Map<String, float[]> box = new HashMap<>();
        Map<String, float[][]> rest = RigLocomotion.corners(parts, Map.of(), null);
        float ground = Float.MAX_VALUE;
        float top = -Float.MAX_VALUE;
        for (CreatureSculpt.Part p : parts) {
            float[] b = bounds(rest.get(p.name()));
            if (b == null) {
                continue;
            }
            box.put(p.name(), b);
            ground = Math.min(ground, b[1]);
            top = Math.max(top, b[4]);
        }
        if (box.isEmpty()) {
            return new RigAnatomy(parts, -1, 0f, 0f, 0f, null, null, List.of(), List.of(),
                    List.of(), List.of(), List.of(), List.of());
        }

        String headName = null;
        String bodyName = null;
        float bodyVolume = -1f;
        for (CreatureSculpt.Part p : parts) {
            String n = lower(p);
            // The head is THE head: a part called `head` before one called `*_head`, either before a `neck`.
            // First in list order, a neck sculpted ahead of its head was taken for it, and the eyes were sunk
            // towards the middle of the neck: off the face (a dragon's eye glint 6.1 px).
            if (headRank(p.name()) > 0 && (headName == null || headRank(p.name()) < headRank(headName))) {
                headName = p.name();
            }
            if (bodyName == null && (n.equals("body") || n.equals("torso"))) {
                bodyName = p.name();
            }
        }
        if (bodyName == null) {
            for (CreatureSculpt.Part p : parts) {
                float[] b = box.get(p.name());
                float v = b == null ? 0 : (b[3] - b[0]) * (b[4] - b[1]) * (b[5] - b[2]);
                if (p.parent() == null && v > bodyVolume) {
                    bodyVolume = v;
                    bodyName = p.name();
                }
            }
        }
        float[] bodyBox = bodyName == null ? null : box.get(bodyName);
        float cx = bodyBox == null ? 0f : (bodyBox[0] + bodyBox[3]) / 2f;
        float cz = bodyBox == null ? 0f : (bodyBox[2] + bodyBox[5]) / 2f;

        // Which way it faces. The head is the best witness; the kit rule's named face and tail
        // are the next; -Z is what SculptOrientation.faceForward leaves every stored sculpt at.
        int front = -1;
        float[] headBox = headName == null ? null : box.get(headName);
        if (headBox != null && Math.abs((headBox[2] + headBox[5]) / 2f - cz) > 0.5f) {
            front = (headBox[2] + headBox[5]) / 2f > cz ? 1 : -1;
        } else {
            int s = SculptOrientation.frontSign(parts);
            if (s != 0) {
                front = s;
            }
        }

        // ---- legs: ground-reaching limbs, the top of each limb chain only
        List<Leg> legs = new ArrayList<>();
        for (CreatureSculpt.Part p : parts) {
            if (!limb(p) || ancestorMatches(p, byName, RigAnatomy::limb)) {
                continue;
            }
            float[] sub = subtreeBounds(p, parts, box);
            if (sub == null || sub[1] > ground + 1.5f) {
                continue;   // an arm that hangs in the air -- the clip keeps it
            }
            float[] b = box.get(p.name());
            // A paw stub under the body (the cat's legL2, two units tall) is the bottom of a leg
            // whose top the body hides: it hinges where that leg would, at the body's underside,
            // or folding it would swing a foot through the floor.
            float under = bodyBox == null ? b[4] : bodyBox[1];
            float[] hip = {(b[0] + b[3]) / 2f, Math.max(b[4], under), (b[2] + b[5]) / 2f};
            // A SPRAWLED leg: its foot is planted well out to the side of where it leaves
            // the body -- an insect's, a spider's. It is jointed where it meets the body: the face
            // of its top box nearest the body's middle line.
            float[] root = innerFace(rest.get(p.name()), cx);
            float[] foot = foot(p, parts, rest);
            // Measured from the top box's own middle, past its own half width: a thick upright leg
            // (the dragon's, four wide and six tall) has its foot right under that middle.
            float mid = (b[0] + b[3]) / 2f;
            boolean sprawl = root != null && foot != null
                    && Math.abs(foot[0] - mid) > (b[3] - b[0]) / 2f + 1f
                    && Math.abs(foot[0] - mid) > 0.4f * Math.max(1f, root[1] - ground)
                    && Math.abs(foot[0] - cx) > Math.abs(root[0] - cx) + 1f;
            if (sprawl) {
                hip = root;
            }
            float length = Math.max(1f, hip[1] - ground);
            legs.add(new Leg(p.name(), false, hip, length, sprawl,
                    foot != null ? foot : new float[]{hip[0], ground, hip[2]}));
        }
        if (!legs.isEmpty()) {
            // Front or hind by WHERE it stands, split at the legs' own middle along the facing
            // axis. Under a third of the body's length apart and it is one pair: a biped.
            float zMin = Float.MAX_VALUE;
            float zMax = -Float.MAX_VALUE;
            for (Leg l : legs) {
                zMin = Math.min(zMin, l.hip()[2]);
                zMax = Math.max(zMax, l.hip()[2]);
            }
            float bodyLen = bodyBox == null ? 8f : bodyBox[5] - bodyBox[2];
            if (zMax - zMin >= Math.max(3f, bodyLen / 3f)) {
                float mid = (zMin + zMax) / 2f;
                List<Leg> sided = new ArrayList<>(legs.size());
                for (Leg l : legs) {
                    boolean f = (l.hip()[2] - mid) * front > 0;
                    sided.add(new Leg(l.bone(), f, l.hip(), l.length(), l.sprawl(), l.foot()));
                }
                legs = sided;
            }
        }

        // ---- wings: by side, all panels of a side about ONE hinge at the body's edge
        List<CreatureSculpt.Part> wingParts = new ArrayList<>();
        for (CreatureSculpt.Part p : parts) {
            if (lower(p).contains("wing") && !ancestorMatches(p, byName,
                    q -> lower(q).contains("wing"))) {
                float[] b = box.get(p.name());
                if (b != null && Math.abs((b[0] + b[3]) / 2f - cx) >= 1f) {
                    wingParts.add(p);
                }
            }
        }
        List<Wing> wings = new ArrayList<>();
        for (int side : new int[]{-1, 1}) {
            List<CreatureSculpt.Part> mine = new ArrayList<>();
            for (CreatureSculpt.Part p : wingParts) {
                float[] b = box.get(p.name());
                if (Math.signum((b[0] + b[3]) / 2f - cx) == side) {
                    mine.add(p);
                }
            }
            if (mine.isEmpty()) {
                continue;
            }
            // Innermost panel first: its inner edge is the shoulder.
            mine.sort(Comparator.comparingDouble(p -> {
                float[] b = box.get(p.name());
                return Math.abs((b[0] + b[3]) / 2f - cx);
            }));
            float[] in = box.get(mine.get(0).name());
            float innerX = side > 0 ? in[0] : in[3];
            if (bodyBox != null) {
                // A wing that overlaps the body is hinged at the body's side, not inside it.
                float edge = side > 0 ? bodyBox[3] : bodyBox[0];
                innerX = side > 0 ? Math.min(innerX, edge) : Math.max(innerX, edge);
            }
            float w = in[3] - in[0];
            float h = in[4] - in[1];
            // A slab hanging at the side (a chicken's) hinges at its TOP; one that reaches
            // outwards (a dragon's, a bat's) at its middle height.
            boolean hanging = h > w;
            float hy = hanging ? in[4] : (in[1] + in[4]) / 2f;
            if (bodyBox != null) {
                // ...but never above the body: a hinge in the air over its back swings the wing off it.
                hy = Math.max(in[1], Math.min(hy, bodyBox[4]));
            }
            float hz = (in[2] + in[5]) / 2f;
            // Upright or not is decided for the whole SIDE (every panel and what hangs from it),
            // by plate area: a bat wing's arm is a thin flat strut, its membranes stand on edge,
            // and the arm must go where the membranes go or the wing comes apart.
            List<float[][]> sideBoxes = new ArrayList<>();
            for (CreatureSculpt.Part p : mine) {
                for (String n : RigLocomotion.subtree(parts, p.name())) {
                    float[][] cs = rest.get(n);
                    if (cs != null) {
                        sideBoxes.add(cs);
                    }
                }
            }
            boolean upright = uprightPanels(sideBoxes);
            // Laid flat about the top of a membrane that stands taller than the body, the wing would lie in
            // the air over the back with nothing under it. Its attachment point is where it MEETS the body:
            // the top of the innermost panel, but no higher than the body's top, nor in front of or behind it.
            float ay = in[4];
            float az = hz;
            if (bodyBox != null) {
                ay = Math.max(in[1], Math.min(ay, bodyBox[4]));
                az = Math.max(Math.max(in[2], bodyBox[2]), Math.min(az, Math.min(in[5], bodyBox[5])));
            }
            float[] attach = {innerX, ay, az};
            // Which way it lies: the bigger part of the panel trails back. Hung from its top (a kit's wing),
            // that is what is below the attachment; a membrane standing up over the back, what is above it.
            int lay = in[4] - ay > ay - in[1] ? 1 : -1;
            for (int i = 0; i < mine.size(); i++) {
                wings.add(new Wing(mine.get(i).name(), side, new float[]{innerX, hy, hz}, i,
                        hanging, upright, attach, lay));
            }
        }

        // ---- tail: the top-level tail boxes, ordered outwards from the body
        List<CreatureSculpt.Part> tailParts = new ArrayList<>();
        for (CreatureSculpt.Part p : parts) {
            String n = lower(p);
            if ((n.contains("tail") || n.contains("fluke"))
                    && !ancestorMatches(p, byName, q -> lower(q).contains("tail"))) {
                tailParts.add(p);
            }
        }
        final int f = front;
        tailParts.sort(Comparator.comparingDouble(p -> {
            float[] b = box.get(p.name());
            return b == null ? 0 : -f * ((b[2] + b[5]) / 2f);
        }));
        List<Tail> tails = new ArrayList<>();
        for (int i = 0; i < tailParts.size(); i++) {
            float[] b = box.get(tailParts.get(i).name());
            if (b == null) {
                continue;
            }
            // The end nearest the body: the front face when the tail runs backwards.
            float jz = front < 0 ? b[2] : b[5];
            tails.add(new Tail(tailParts.get(i).name(),
                    new float[]{(b[0] + b[3]) / 2f, (b[1] + b[4]) / 2f, jz}, i));
        }

        // ---- fins
        List<Fin> fins = new ArrayList<>();
        for (CreatureSculpt.Part p : parts) {
            String n = lower(p).replace("finger", "");
            if (!(n.contains("fin") || n.contains("flipper")) || n.contains("tail")
                    || ancestorMatches(p, byName, q -> lower(q).replace("finger", "").contains("fin"))) {
                continue;
            }
            float[] b = box.get(p.name());
            float mx = (b[0] + b[3]) / 2f - cx;
            int side = Math.abs(mx) < 1f ? 0 : (int) Math.signum(mx);
            float[] hinge = side == 0
                    ? new float[]{(b[0] + b[3]) / 2f, b[1], (b[2] + b[5]) / 2f}
                    : new float[]{side > 0 ? b[0] : b[3], (b[1] + b[4]) / 2f, (b[2] + b[5]) / 2f};
            fins.add(new Fin(p.name(), side, hinge));
        }

        // ---- tentacles
        List<Tentacle> tentacles = new ArrayList<>();
        for (CreatureSculpt.Part p : parts) {
            String n = lower(p);
            if (!(n.contains("tentacle") || n.contains("tendril"))
                    || ancestorMatches(p, byName, q -> lower(q).contains("tentacle"))) {
                continue;
            }
            float[] b = box.get(p.name());
            float ox = (b[0] + b[3]) / 2f - cx;
            float oz = (b[2] + b[5]) / 2f - cz;
            float len = (float) Math.hypot(ox, oz);
            float[] out = len < 0.01f ? new float[]{0, 0, -front} : new float[]{ox / len, 0, oz / len};
            tentacles.add(new Tentacle(p.name(),
                    new float[]{(b[0] + b[3]) / 2f, b[4], (b[2] + b[5]) / 2f}, out));
        }

        // ---- eyes: sink each one into what it sits on, along the axis it sticks out of
        List<Eye> eyes = new ArrayList<>();
        if (headBox != null) {
            // What an eye may close into: the head and everything that hangs from it (a muzzle, a snout, a face
            // plate), and the eye's own parent (a jellyfish's eyes are on its bell). Never another eye part (a pupil
            // sunk into its eye-white would stay in front of the face while the white sank), nor a stalk (a pupil
            // "closed" into the stalk under its eyeball leaves the eyeball).
            java.util.Set<String> faceParts = new java.util.LinkedHashSet<>(RigLocomotion.subtree(parts, headName));
            for (CreatureSculpt.Part p : parts) {
                String n = lower(p);
                if (!(n.contains("eye") || n.contains("pupil")) || n.contains("brow")
                        || n.contains("lash") || n.contains("stalk") || n.contains("stem")) {
                    continue;
                }
                float[] b = box.get(p.name());
                // It closes INTO the part it sits on: the nearest of those within EYE_ON_HEAD that is at least four
                // times its size. One on none, a snail's at the end of a stalk far above its head, does not close:
                // sunk "into the head" it flew through the air to it (10.3 px); an eyeball as big as its stalk
                // "sunk into" the stalk went out the other side.
                java.util.Set<String> candidates = new java.util.LinkedHashSet<>(faceParts);
                if (p.parent() != null) {
                    candidates.add(p.parent());
                }
                float[] into = null;
                float nearest = Float.MAX_VALUE;
                for (String cName : candidates) {
                    float[] cb = box.get(cName);
                    String cn = cName.toLowerCase(Locale.ROOT);
                    if (cb == null || cName.equals(p.name()) || cn.contains("eye") || cn.contains("pupil")
                            || cn.contains("stalk") || cn.contains("stem") || volume(cb) < 4f * volume(b)) {
                        continue;
                    }
                    float g = gap(b, cb);
                    if (g <= EYE_ON_HEAD && g < nearest) {
                        nearest = g;
                        into = cb;
                    }
                }
                if (into == null) {
                    continue;
                }
                float[] hc = centre(into);
                float[] half = {(into[3] - into[0]) / 2f, (into[4] - into[1]) / 2f, (into[5] - into[2]) / 2f};
                float[] c = centre(b);
                int axis = 0;
                float best = -1f;
                for (int a = 0; a < 3; a += 2) {   // out of the side or out of the face, never up
                    float r = Math.abs(c[a] - hc[a]) / Math.max(0.5f, half[a]);
                    if (r > best) {
                        best = r;
                        axis = a;
                    }
                }
                float sign = Math.signum(c[axis] - hc[axis]);
                float[] sink = new float[3];
                // Far enough that its outer face is behind the surface it sits on.
                float outer = sign > 0 ? b[axis + 3] : b[axis];
                float surface = hc[axis] + sign * half[axis];
                float depth = Math.abs(outer - surface) + (b[axis + 3] - b[axis]) + 0.1f;
                sink[axis] = -sign * depth;
                eyes.add(new Eye(p.name(), sink));
            }
        }

        float bodyBottom = bodyBox == null ? ground : bodyBox[1];
        return new RigAnatomy(parts, front, ground, top, bodyBottom, bodyName, headName,
                List.copyOf(legs), List.copyOf(wings), List.copyOf(tails), List.copyOf(fins),
                List.copyOf(tentacles), List.copyOf(eyes));
    }

    /** How far (units) an eye may sit from the head's box and still be one that closes into it. */
    static final float EYE_ON_HEAD = 2f;

    /** 1 for {@code head}, 2 for {@code *_head}, 3 for {@code neck}, 0 for a part that is no head bone. */
    static int headRank(String name) {
        if (!RigPlan.isHeadBone(name)) {
            return 0;
        }
        String n = name.toLowerCase(Locale.ROOT);
        return n.equals("head") ? 1 : n.equals("neck") ? 3 : 2;
    }

    private static float volume(float[] b) {
        return (b[3] - b[0]) * (b[4] - b[1]) * (b[5] - b[2]);
    }

    /** The gap between two axis-aligned boxes {@code {x0,y0,z0,x1,y1,z1}} (0 when they meet). */
    static float gap(float[] a, float[] b) {
        double d = 0;
        for (int k = 0; k < 3; k++) {
            float g = Math.max(0f, Math.max(a[k] - b[k + 3], b[k] - a[k + 3]));
            d += g * g;
        }
        return (float) Math.sqrt(d);
    }

    // ===================== where a clip-driven arm turns =====================

    private volatile Map<String, float[]> shoulders;

    /** The turns the standard clips give an arm (about X: the walk's ±20, the attack's wind-up and swipe). */
    static final float[] ARM_PROBE_DEGREES = {-40f, -20f, 20f, 50f, 95f};

    /**
     * <b>The shoulder a clip-driven arm turns about</b>, in its parent's frame, or null to turn it about its own
     * pivot as the clip says.
     *
     * <p>The standard clips turn {@code armL/armR} (and a {@code legL/legR} that is no leg the rig walks) about
     * the bone's pivot. A sculpt that put the pivot at the hand, or in the middle, swung the arm off the body:
     * 22.6 px on a dragon whose arm points up. Like a leg's hip and a wing's hinge, the joint is where the bone
     * MEETS what it hangs from: the end face of its long axis nearest that part (its parent when they touch,
     * else the body; a tie to the higher end). This is null, and the arm turns as the clip says, when the
     * authored pivot is already in that end third of the bone, or when turning about it through the clips'
     * range ({@link #ARM_PROBE_DEGREES}) keeps that end within 1 px of what it hangs from: so every arm that
     * swings whole today (all the reference creatures') moves exactly as before.
     */
    public float[] shoulder(String bone) {
        Map<String, float[]> s = shoulders;
        if (s == null) {
            s = computeShoulders();
            shoulders = s;
        }
        return s.get(bone);
    }

    private Map<String, float[]> computeShoulders() {
        Map<String, float[]> out = new HashMap<>();
        Map<String, float[][]> rest = RigLocomotion.corners(parts, Map.of(), null);
        RigPose.Frame frame = RigPose.compose(parts, Map.of());
        java.util.Set<String> moving = movable();
        Map<String, CreatureSculpt.Part> byName = new HashMap<>();
        for (CreatureSculpt.Part p : parts) {
            byName.putIfAbsent(p.name(), p);
        }
        float[] bodyBox = body == null ? null : bounds(rest.get(body));
        for (CreatureSculpt.Part p : parts) {
            float[][] c = rest.get(p.name());
            if (!com.moddingfromamod.runtime.SculptLimbAdoption.SWUNG.contains(p.name()) || moving.contains(p.name())
                    || c == null) {
                continue;
            }
            float[] own = bounds(c);
            float[] anchor = null;
            CreatureSculpt.Part up = p.parent() == null ? null : byName.get(p.parent());
            if (up != null && rest.get(up.name()) != null && gap(own, bounds(rest.get(up.name()))) <= 1f) {
                anchor = bounds(rest.get(up.name()));
            } else if (bodyBox != null && !p.name().equals(body)) {
                anchor = bodyBox;
            }
            if (anchor == null) {
                continue;
            }
            int ax = 0;
            for (int k = 1; k < 3; k++) {
                if (Math.abs(p.to()[k] - p.from()[k]) > Math.abs(p.to()[ax] - p.from()[ax])) {
                    ax = k;
                }
            }
            // each end's face: its centre, and the box of its four corners (an arm alongside the body meets
            // it with both ends' inner edges, so the faces, not their centres, say which end is the joint)
            float[] lo = new float[3];
            float[] hi = new float[3];
            float[] loFace = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
            float[] hiFace = loFace.clone();
            for (int i = 0; i < 8; i++) {
                boolean atLo = ((i >> ax) & 1) == 0;
                float[] e = atLo ? lo : hi;
                float[] f = atLo ? loFace : hiFace;
                for (int k = 0; k < 3; k++) {
                    e[k] += c[i][k] / 4f;
                    f[k] = Math.min(f[k], c[i][k]);
                    f[k + 3] = Math.max(f[k + 3], c[i][k]);
                }
            }
            float dLo = gap(loFace, anchor);
            float dHi = gap(hiFace, anchor);
            boolean loIsJoint = Math.abs(dLo - dHi) <= 0.5f ? lo[1] >= hi[1] : dLo < dHi;
            float[] joint = loIsJoint ? lo : hi;
            float[] far = loIsJoint ? hi : lo;
            RigPose.Chain chain = frame.chains().get(p.name());
            org.joml.Quaternionf q = chain == null ? new org.joml.Quaternionf()
                    : new org.joml.Quaternionf(chain.rotationXyzw()[0], chain.rotationXyzw()[1],
                    chain.rotationXyzw()[2], chain.rotationXyzw()[3]);
            org.joml.Vector3f t = chain == null ? new org.joml.Vector3f()
                    : new org.joml.Vector3f(chain.translation()[0], chain.translation()[1], chain.translation()[2]);
            org.joml.Vector3f pivot = new org.joml.Vector3f(p.pivot()[0], p.pivot()[1], p.pivot()[2]).rotate(q).add(t);
            float len2 = 0f;
            float along = 0f;
            for (int k = 0; k < 3; k++) {
                float d = far[k] - joint[k];
                len2 += d * d;
                along += d * (pivot.get(k) - joint[k]);
            }
            if (len2 < 1e-6f || along / len2 <= 1f / 3f) {
                continue;   // the authored pivot is the shoulder already
            }
            // ...and it is the joint only if turning about it takes the joint end off what the arm hangs from.
            // Many arms are pivoted inside their box and swing fine (a t-rex's short arms): those are left alone.
            float[] jointFace = loIsJoint ? loFace : hiFace;
            float restGap = gap(jointFace, anchor);
            boolean opens = false;
            for (float deg : ARM_PROBE_DEGREES) {
                org.joml.Quaternionf r = RigTransform.rotation(new float[]{deg, 0f, 0f});
                float[] f = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
                for (int i = 0; i < 8; i++) {
                    if ((((i >> ax) & 1) == 0) != loIsJoint) {
                        continue;
                    }
                    org.joml.Vector3f v = new org.joml.Vector3f(c[i][0], c[i][1], c[i][2]).sub(pivot).rotate(r).add(pivot);
                    for (int k = 0; k < 3; k++) {
                        f[k] = Math.min(f[k], v.get(k));
                        f[k + 3] = Math.max(f[k + 3], v.get(k));
                    }
                }
                float g = gap(f, anchor);
                if (g > 1f && g - restGap >= 0.5f) {
                    opens = true;
                    break;
                }
            }
            if (!opens) {
                continue;
            }
            org.joml.Vector3f h = new org.joml.Vector3f(joint[0], joint[1], joint[2]).sub(t)
                    .rotate(new org.joml.Quaternionf(q).conjugate());
            out.put(p.name(), new float[]{h.x, h.y, h.z});
        }
        return out;
    }

    /** Is this a limb by name (and not a finger, a claw or an "armour" plate)? */
    static boolean limb(CreatureSculpt.Part p) {
        // One rule with the load's limb adoption, so a foot it hangs from a leg is the leg it swings.
        return com.moddingfromamod.runtime.SculptLimbAdoption.isLimbName(p.name());
    }

    private static boolean ancestorMatches(CreatureSculpt.Part p,
                                           Map<String, CreatureSculpt.Part> byName,
                                           java.util.function.Predicate<CreatureSculpt.Part> test) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        CreatureSculpt.Part at = p.parent() == null ? null : byName.get(p.parent());
        while (at != null && seen.add(at.name())) {
            if (test.test(at)) {
                return true;
            }
            at = at.parent() == null ? null : byName.get(at.parent());
        }
        return false;
    }

    private static float[] subtreeBounds(CreatureSculpt.Part root, List<CreatureSculpt.Part> parts,
                                         Map<String, float[]> box) {
        Map<String, CreatureSculpt.Part> byName = new HashMap<>();
        for (CreatureSculpt.Part p : parts) {
            byName.putIfAbsent(p.name(), p);
        }
        float[] out = null;
        for (CreatureSculpt.Part p : parts) {
            boolean under = p.name().equals(root.name());
            if (!under) {
                java.util.Set<String> seen = new java.util.HashSet<>();
                CreatureSculpt.Part at = p.parent() == null ? null : byName.get(p.parent());
                while (at != null && seen.add(at.name())) {
                    if (at.name().equals(root.name())) {
                        under = true;
                        break;
                    }
                    at = at.parent() == null ? null : byName.get(at.parent());
                }
            }
            float[] b = box.get(p.name());
            if (!under || b == null) {
                continue;
            }
            out = out == null ? b.clone() : new float[]{Math.min(out[0], b[0]),
                    Math.min(out[1], b[1]), Math.min(out[2], b[2]), Math.max(out[3], b[3]),
                    Math.max(out[4], b[4]), Math.max(out[5], b[5])};
        }
        return out;
    }

    /** The middle of the corners nearest the line {@code x = cx}: where a leg meets the body. */
    private static float[] innerFace(float[][] corners, float cx) {
        if (corners == null || corners.length == 0) {
            return null;
        }
        float near = Float.MAX_VALUE;
        for (float[] c : corners) {
            near = Math.min(near, Math.abs(c[0] - cx));
        }
        float[] s = new float[3];
        int n = 0;
        for (float[] c : corners) {
            if (Math.abs(c[0] - cx) <= near + 0.5f) {
                for (int a = 0; a < 3; a++) {
                    s[a] += c[a];
                }
                n++;
            }
        }
        return new float[]{s[0] / n, s[1] / n, s[2] / n};
    }

    /** The middle of the lowest corners of a limb chain: where its foot is planted. */
    private static float[] foot(CreatureSculpt.Part root, List<CreatureSculpt.Part> parts,
                                Map<String, float[][]> rest) {
        java.util.Set<String> chain = RigLocomotion.subtree(parts, root.name());
        float low = Float.MAX_VALUE;
        for (String bone : chain) {
            float[][] cs = rest.get(bone);
            if (cs != null) {
                for (float[] c : cs) {
                    low = Math.min(low, c[1]);
                }
            }
        }
        float[] s = new float[3];
        int n = 0;
        for (String bone : chain) {
            float[][] cs = rest.get(bone);
            if (cs == null) {
                continue;
            }
            for (float[] c : cs) {
                if (c[1] <= low + 0.5f) {
                    for (int a = 0; a < 3; a++) {
                        s[a] += c[a];
                    }
                    n++;
                }
            }
        }
        return n == 0 ? null : new float[]{s[0] / n, s[1] / n, s[2] / n};
    }

    /** {@code [minX,minY,minZ,maxX,maxY,maxZ]} of eight corners, or null. */
    /**
     * <b>Do these boxes make an UPRIGHT wing</b> — panels standing on edge, thin front to back?
     * Each box is read as it is drawn at rest (its eight corners, any rest tilt included): its
     * three edges are its own axes, and when the shortest is at most {@link #PLATE_RATIO} of the
     * middle one the box is a plate whose face points along that shortest edge. A plate whose face
     * points within {@link #UPRIGHT_DEGREES} of Z (the body's long axis) is upright; one facing up
     * is a flat wing, one facing sideways a slab hanging at the side. The wing is upright when
     * upright plates make at least half of its plate area. Rods and cubes do not vote. When no box
     * is a plate on its own, the wing's whole extent is read as one box by the same rule; and a
     * wing that is not a plate even then is not upright: nothing is laid flat on a guess. A wing
     * whose boxes step back one behind another ({@link #isFan}) is never upright.
     */
    static boolean uprightPanels(List<float[][]> boxes) {
        double up = 0;
        double all = 0;
        double cos = Math.cos(Math.toRadians(UPRIGHT_DEGREES));
        if (isFan(boxes)) {
            return false;
        }
        for (float[][] c : boxes) {
            float[] plate = plate(c);
            if (plate == null) {
                continue;
            }
            all += plate[3];
            if (Math.abs(plate[2]) >= cos) {
                up += plate[3];
            }
        }
        if (all > 0) {
            return up >= 0.5 * all;
        }
        // No box is a plate on its own (a small kit wing is three stubby blocks side by side): the
        // wing is read as one box, the extent of all of them together, by the same rule.
        float[] b = null;
        for (float[][] c : boxes) {
            float[] x = bounds(c);
            if (x == null) {
                continue;
            }
            b = b == null ? x : new float[]{Math.min(b[0], x[0]), Math.min(b[1], x[1]),
                    Math.min(b[2], x[2]), Math.max(b[3], x[3]), Math.max(b[4], x[4]),
                    Math.max(b[5], x[5])};
        }
        if (b == null) {
            return false;
        }
        float[][] whole = new float[8][];
        for (int i = 0; i < 8; i++) {
            whole[i] = new float[]{(i & 1) == 0 ? b[0] : b[3], (i & 2) == 0 ? b[1] : b[4],
                    (i & 4) == 0 ? b[2] : b[5]};
        }
        float[] plate = plate(whole);
        return plate != null && Math.abs(plate[2]) >= cos;
    }

    /**
     * Boxes laid out one behind another (a feather fan: each feather a little further back) rather
     * than side by side along the span. Each may stand on edge, but the wing as a whole is spread
     * front to back already, and laying it over would stand the fan on end. A fan is never upright.
     */
    static boolean isFan(List<float[][]> boxes) {
        if (boxes.size() < 2) {
            return false;
        }
        float xLo = Float.MAX_VALUE;
        float xHi = -Float.MAX_VALUE;
        float zLo = Float.MAX_VALUE;
        float zHi = -Float.MAX_VALUE;
        for (float[][] c : boxes) {
            float[] b = bounds(c);
            if (b == null) {
                continue;
            }
            float x = (b[0] + b[3]) / 2f;
            float z = (b[2] + b[5]) / 2f;
            xLo = Math.min(xLo, x);
            xHi = Math.max(xHi, x);
            zLo = Math.min(zLo, z);
            zHi = Math.max(zHi, z);
        }
        return zHi - zLo > 1f + FAN_RATIO * (xHi - xLo);
    }

    /** How far back, as a fraction of how far out, a wing's boxes may step before it is a fan. */
    static final float FAN_RATIO = 0.5f;

    /**
     * A drawn box's face, when it is a plate: {@code {nx, ny, nz, area}} with {@code n} the unit
     * normal (along its shortest edge), or {@code null} for a rod or a cube. Corners are indexed as
     * {@link RigLocomotion#corners} writes them: bit 0 is X, bit 1 Y, bit 2 Z.
     */
    static float[] plate(float[][] c) {
        if (c == null || c.length < 8) {
            return null;
        }
        float[][] e = {sub(c[1], c[0]), sub(c[2], c[0]), sub(c[4], c[0])};
        float[] len = {norm(e[0]), norm(e[1]), norm(e[2])};
        Integer[] order = {0, 1, 2};
        java.util.Arrays.sort(order, Comparator.comparingDouble(i -> len[i]));
        float thin = len[order[0]];
        float mid = len[order[1]];
        float wide = len[order[2]];
        if (mid <= 0f || thin > PLATE_RATIO * mid) {
            return null;
        }
        float[] n;
        if (thin > 1e-6f) {
            float[] t = e[order[0]];
            n = new float[]{t[0] / thin, t[1] / thin, t[2] / thin};
        } else {
            // A box with no thickness at all: its face is across its two other edges.
            float[] a = e[order[1]];
            float[] b = e[order[2]];
            float[] x = {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2],
                    a[0] * b[1] - a[1] * b[0]};
            float l = norm(x);
            if (l <= 0f) {
                return null;
            }
            n = new float[]{x[0] / l, x[1] / l, x[2] / l};
        }
        return new float[]{n[0], n[1], n[2], mid * wide};
    }

    private static float[] sub(float[] a, float[] b) {
        return new float[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    private static float norm(float[] v) {
        return (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
    }

    static float[] bounds(float[][] corners) {
        if (corners == null || corners.length == 0) {
            return null;
        }
        float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE,
                -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        for (float[] c : corners) {
            for (int a = 0; a < 3; a++) {
                b[a] = Math.min(b[a], c[a]);
                b[a + 3] = Math.max(b[a + 3], c[a]);
            }
        }
        return b;
    }

    private static float[] centre(float[] b) {
        return new float[]{(b[0] + b[3]) / 2f, (b[1] + b[4]) / 2f, (b[2] + b[5]) / 2f};
    }

    private static String lower(CreatureSculpt.Part p) {
        return p.name() == null ? "" : p.name().toLowerCase(Locale.ROOT);
    }

    /** The bones a locomotion layer can move, for the plan's "animated bones" print. */
    public java.util.Set<String> movable() {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        legs.forEach(l -> out.add(l.bone()));
        wings.forEach(w -> out.add(w.bone()));
        tails.forEach(t -> out.add(t.bone()));
        fins.forEach(fn -> out.add(fn.bone()));
        tentacles.forEach(t -> out.add(t.bone()));
        eyes.forEach(e -> out.add(e.bone()));
        if (head != null) {
            out.add(head);
        }
        if (body != null) {
            out.add(body);
        }
        return out;
    }
}
