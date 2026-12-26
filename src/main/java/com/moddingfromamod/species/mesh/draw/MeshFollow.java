package com.moddingfromamod.species.mesh.draw;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.moddingfromamod.mixin.DisplayPoseInvoker;
import com.moddingfromamod.vanilla.DisplayRig;
import com.mojang.math.Transformation;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomModelData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>A detailed (mesh) creature that follows its carrier, posed by the game's own rig: J3, and the J4 pose feed.</b>
 * (docs/MESH_CREATURES.md: a detailed creature follows the direction and path its carrier sets, as any wished
 * creature does)
 *
 * <p>The creature is spawned as any wished creature is ({@code DisplayRig.spawn} + {@code VanillaRigAnimator.drive}):
 * its carrier walks, turns, attacks, is hurt and dies, and the core poses its box displays every few ticks. This class
 * hides those boxes (their items emptied) and gives the creature one ITEM display per mesh part
 * (the prototype's {@code j3pack.py}, now {@code species/mesh/MeshPacks}: model {@code j3:<id>_<part>}). Every tick each mesh part takes, from the
 * box rig itself:
 * <ul>
 *   <li>position and heading: those of the body's box display (the rig puts every box at the carrier's feet, turned to
 *       its drawn yaw), so the path and the turning are the game's;</li>
 *   <li>its own angle: its root box's rotation against rest, relative to the body's, about the part's main axis;</li>
 *   <li>the body's roll (the death flop is a roll of every box) and a hurt flash.</li>
 * </ul>
 * All of it rides in the item's tint (R heading, G the part's angle, B roll and hurt): the display's own rotation reaches
 * the shader only through the face normal, and that arrives snapped to 45-degree steps (measured by painting it).
 *
 * <p>Nothing here runs unless a mesh is known: one learned from the server's store ({@link #learn}, by species; what a
 * server runs), or a dev catalogue ({@link #loadDir}, or {@code -Dmoddingfromamod.j3dir}, matched by boxes; films and
 * dev tools). Then every driven rig it fits gets the mesh by itself, a real wish's included.
 */
@EventBusSubscriber
public final class MeshFollow {

    /** Ticks a rotation change is smoothed over (the core writes the boxes every 3rd tick). */
    public static final int EASE = DisplayRig.MOTION_TICKS;
    /** Rigs of mesh creatures from their skeleton sculpts (one box per part), not the full fit (HQ plan). */
    static final boolean STILL = "on".equals(System.getProperty("moddingfromamod.j4still"));
    static final boolean DEBUG ="on".equals(System.getProperty("moddingfromamod.j3debug"));
    public static final boolean SKELETON ="on".equals(System.getProperty("moddingfromamod.j3skeleton"));   // position glides as the rig's boxes do

    private record Part(String name, int group, Display.ItemDisplay display) {
    }

    private static final class State {
        final DisplayRig rig;
        final String id;
        final List<Part> parts = new ArrayList<>();
        int bodyGroup = -1;
        final Map<String, Integer> tint = new HashMap<>();
        final Map<String, Float> angle = new HashMap<>();
        long deathStart = -1;                           // the game tick the carrier's death flop began, -1 alive
        Map<String, Vector3f> axes = Map.of();          // per limb: its swing axis in the rig's frame (j3pack)
        Mesh mesh;                                      // what was attached: grips, pivots and roots for held items
        final Map<String, Integer> sel = new HashMap<>();  // per limb: the axis it turns about now (0 baked, 1-3 X/Y/Z)
        final Map<String, float[]> stats = new HashMap<>();  // per limb: the largest |swing| and |box turn| seen
        final Map<String, float[]> turnSum = new HashMap<>();  // per limb: summed |twist| about the body's X, Y, Z
        final Map<String, Ease> ease = new HashMap<>();     // per part (and "roll"): the glide to the rig's last pose
        Map<String, Integer> raise = Map.of();        // per limb: the swing sign that lifts it forward (j3pack)

        State(DisplayRig rig, String id) {
            this.rig = rig;
            this.id = id;
        }
    }

    private static final Map<UUID, State> LIVE = new LinkedHashMap<>();
    private static final List<String> LOG = new ArrayList<>();

    private MeshFollow() {
    }

    /**
     * Give {@code rig} the mesh {@code id} (j3pack's resource id: models {@code j3:<id>_<part>}). {@code boxesOf} lists
     * each mesh part's boxes by name (the sculpt's own "part" labels; the body's are the body's, not the head's).
     */
    public static void attach(DisplayRig rig, String id, List<String> meshParts, Map<String, List<String>> boxesOf)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        attach(rig, id, meshParts, boxesOf, false);
    }

    /** {@link #attach}, with {@code withJ4} true for a stored mesh: its J4 form is always made (MeshAudience picks). */
    static void attach(DisplayRig rig, String id, List<String> meshParts, Map<String, List<String>> boxesOf,
                       boolean withJ4) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerLevel level = (ServerLevel) rig.base().level();
        State s = new State(rig, id);
        var groups = rig.groups();
        for (int i = 0; i < groups.size(); i++) {
            if (groups.get(i).name().equals("body")) {
                s.bodyGroup = i;
            }
        }
        Entity anchor = rig.displays().get(Math.max(0, s.bodyGroup));
        boolean j4 = (J4MapFrames.ON || withJ4) && J4MapFrames.has(id);
        boolean j3 = !"on".equals(System.getProperty("moddingfromamod.j4only"));   // J3 too: each player sees one
        for (String p : meshParts) {
            // any box of the part: a part's boxes move as one (meshrig24), and the rig merges or renames some roots,
            // so the first of the part's boxes (by the sculpt's own labels) that has a group of its own is used
            List<String> boxes = boxesOf.getOrDefault(p, List.of());
            String root = null;
            int gi = -1;
            for (String b : boxes) {
                for (int i = 0; i < groups.size() && gi < 0; i++) {
                    if (!groups.get(i).patternOverlay() && groups.get(i).name().equals(b)) {
                        gi = i;
                        root = b;
                    }
                }
                if (gi >= 0) {
                    break;
                }
            }
            if (!j3) {                                  // J4 alone: the mesh rides map pixels; no display per part
                s.parts.add(new Part(p, gi, null));
                continue;
            }
            Display.ItemDisplay d = EntityType.ITEM_DISPLAY.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            d.snapTo(anchor.getX(), anchor.getY(), anchor.getZ(), anchor.getYRot(), 0f);
            d.getSlot(0).set(stack(id, p, 0x808080));
            ((DisplayPoseInvoker) d).moddingfromamod$setTransformation(new Transformation(new Vector3f(),
                    new Quaternionf(), new Vector3f(1f, 1f, 1f), new Quaternionf()));
            var tag = net.minecraft.nbt.TagParser.parseCompoundFully(String.format(java.util.Locale.ROOT,
                    "{teleport_duration:%d,view_range:4f,%s}", EASE,
                    p.equals("body") ? "shadow_radius:0.6f,shadow_strength:1f" : "shadow_radius:0f"));
            var full = com.moddingfromamod.compat.EntityNbt.save(d);
            full.merge(tag);
            com.moddingfromamod.compat.EntityNbt.load(d, full);
            d.addTag("j3");
            d.addTag("j3m:" + id);                      // sent only to players whose pack holds this mesh (MeshAudience)
            level.addFreshEntity(d);
            s.parts.add(new Part(p, gi, d));
            LOG.add(id + ":" + p + " -> box group " + gi + " (" + root + ")");
        }
        List<String> names = new ArrayList<>();
        for (int i = 0; i < Math.min(groups.size(), 12); i++) {
            names.add(groups.get(i).name() + "/" + groups.get(i).parts().get(0).name());
        }
        LOG.add(id + " groups (name/first box): " + names);
        LIVE.put(rig.base().getUUID(), s);
        if (j4) {
            J4MapFrames.attach(rig.base().getUUID(), id, level, rig.base());
        }
        hideBoxes(s);
    }

    /** DisplayRig.rigSpace(bones, shape) where the core has it (#518), else the bones on their own. */
    @SuppressWarnings("unchecked")
    static List<com.moddingfromamod.runtime.CreatureSculpt.Part> rigSpaceWithShape(
            List<com.moddingfromamod.runtime.CreatureSculpt.Part> bones,
            List<com.moddingfromamod.runtime.CreatureSculpt.Part> shape) {
        try {
            return (List<com.moddingfromamod.runtime.CreatureSculpt.Part>) DisplayRig.class
                    .getMethod("rigSpace", List.class, List.class).invoke(null, bones, shape);
        } catch (ReflectiveOperationException e) {
            return com.moddingfromamod.vanilla.RigFit.intoRigSpace(bones);
        }
    }

    /**
     * A creature's FULL fitted shape (hundreds of boxes), read without the 64-part cap a hung rig has: the core's
     * {@code CreatureSculpt.parseShapeParts} (#518) or {@code parseShape} (the integration core), whichever this core
     * has; with neither, {@code parseParts}, which cuts at 64 (a character's carrier then was a cow, not a camel).
     */
    @SuppressWarnings("unchecked")
    public static List<com.moddingfromamod.runtime.CreatureSculpt.Part> shapeParts(com.google.gson.JsonArray arr) {
        for (String m : new String[]{"parseShapeParts", "parseShape"}) {
            try {
                return (List<com.moddingfromamod.runtime.CreatureSculpt.Part>) com.moddingfromamod.runtime.CreatureSculpt.class
                        .getMethod(m, com.google.gson.JsonArray.class).invoke(null, arr);
            } catch (NoSuchMethodException e) {
                // try the next spelling
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
        return com.moddingfromamod.runtime.CreatureSculpt.parseParts(arr);
    }

    /** The meshes the catalogue knows (what a join pack carries). */
    public static java.util.Set<String> catalogueIds() {
        return new java.util.TreeSet<>(CATALOGUE.keySet());
    }

    static void note(String line) {
        LOG.add(line);
    }

    public static List<String> log() {
        if (J4MapFrames.ON) {
            List<String> all = new ArrayList<>(LOG);
            all.addAll(J4MapFrames.log());
            all.addAll(J4MapFrames.traffic());
            return all;
        }
        return LOG;
    }

    /** Per mesh: the body box display's yaw (what the rig draws) and the mesh body display's yaw and tint heading. */
    public static List<String> headings() {
        List<String> out = new ArrayList<>();
        for (State s : LIVE.values()) {
            Entity body = s.bodyGroup >= 0 ? s.rig.displays().get(s.bodyGroup) : null;
            if (body == null || s.parts.isEmpty()) {
                continue;
            }
            Integer t = s.tint.get("body");
            out.add(String.format(java.util.Locale.ROOT, "%s body box yaw %.0f, mesh yaw %.0f, tint heading %d", s.id,
                    body.getYRot(), s.parts.get(0).display() == null ? Float.NaN : s.parts.get(0).display().getYRot(), t == null ? -1 : (t >> 16) & 255));
        }
        return out;
    }

    /** Where a mesh creature's hand is now, and how its arm is turned (rig convention: yaw, then the arm's swing). */
    public record Held(double x, double y, double z, Quaternionf armTurn) {
    }

    /**
     * The mesh's own hand for the rig bone {@code bone} (armR: the main hand), or null when this carrier has no mesh or
     * the mesh has no arm on that bone. The grip (j3pack) turned about the arm's joint by the swing this part was last
     * given, about the axis it was given it on, then into the world as the shader does (heading pi - yaw); the arm's
     * turn in the rig's frame is the same swing about the axis turned back half a turn.
     */
    public static Held meshHand(UUID carrier, String bone) {
        State s = LIVE.get(carrier);
        if (s == null || s.mesh == null || s.bodyGroup < 0) {
            return null;
        }
        String part = null;
        for (var e : s.mesh.roots().entrySet()) {
            if (e.getValue().equals(bone) && s.mesh.grips().containsKey(e.getKey())) {
                part = e.getKey();
            }
        }
        if (part == null) {
            return null;
        }
        Entity body = s.rig.displays().get(s.bodyGroup);
        float a = s.angle.getOrDefault(part, 0f);
        int sl = s.sel.getOrDefault(part, 0);
        Vector3f kr = sl == 1 ? new Vector3f(1, 0, 0) : sl == 2 ? new Vector3f(0, 1, 0) : sl == 3 ? new Vector3f(0, 0, 1)
                : new Vector3f(s.axes.getOrDefault(part, new Vector3f(1, 0, 0)));      // the axis in the rig's frame
        Vector3f km = new Vector3f(-kr.x, kr.y, -kr.z);                                 // and in the mesh's
        Vector3f piv = s.mesh.pivots().get(part);
        Vector3f v = new Vector3f(s.mesh.grips().get(part)).sub(piv);
        new Quaternionf().fromAxisAngleRad(km, a).transform(v);
        v.add(piv);
        float yaw = (float) Math.toRadians(body.getYRot());
        new Quaternionf().rotationY((float) Math.PI - yaw).transform(v);
        Quaternionf arm = new Quaternionf().rotationY(-yaw).mul(new Quaternionf().fromAxisAngleRad(kr, a));
        return new Held(body.getX() + v.x, body.getY() + v.y, body.getZ() + v.z, arm);
    }

    private static Map<String, Vector3f> vecs(com.google.gson.JsonObject info, String key) {
        Map<String, Vector3f> out = new HashMap<>();
        if (info.has(key)) {
            info.getAsJsonObject(key).entrySet().forEach(e -> {
                var a = e.getValue().getAsJsonArray();
                out.put(e.getKey(), new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat()));
            });
        }
        return out;
    }

    /** The signed angle of {@code q}'s turn about the axis (x,y,z) (its twist), in -pi..pi. */
    static float twist(Quaternionf q, float x, float y, float z) {
        float a = (float) (2 * Math.atan2(q.x * x + q.y * y + q.z * z, q.w));
        if (a > Math.PI) {
            a -= (float) (2 * Math.PI);
        } else if (a < -Math.PI) {
            a += (float) (2 * Math.PI);
        }
        return a;
    }

    /** Per mesh limb: the largest swing it was given and the largest turn its box made (degrees). */
    public static List<String> limbStats() {
        List<String> out = new ArrayList<>();
        for (State s : LIVE.values()) {
            s.stats.forEach((k, v) -> {
                Vector3f ax = s.axes.getOrDefault(k, new Vector3f(1, 0, 0));
                String grp = "?";
                for (Part pt : s.parts) {
                    if (pt.name().equals(k) && pt.group() >= 0) {
                        grp = s.rig.groups().get(pt.group()).name();
                    }
                }
                out.add(String.format(java.util.Locale.ROOT, "%s:%s (group %s) swing %.0f box %.0f about (%.2f,%.2f,%.2f) "
                        + "j3pack axis (%.2f,%.2f,%.2f)", s.id, k, grp, Math.toDegrees(v[0]), Math.toDegrees(v[1]), v[2],
                        v[3], v[4], ax.x, ax.y, ax.z));
            });
        }
        return out;
    }

    /** A mesh this server can put on a rig: j3pack's id, its parts, and each part's boxes by name. */
    private record Mesh(String id, List<String> parts, Map<String, List<String>> boxesOf, java.util.Set<String> boxNames,
                        Map<String, Integer> raise, Map<String, Vector3f> axes, Map<String, Vector3f> grips,
                        Map<String, Vector3f> pivots, Map<String, String> roots) {
    }

    private static final Map<String, Mesh> CATALOGUE = new LinkedHashMap<>();
    /** Stored meshes (species/mesh/MeshStore) by the species TAG their creature's carrier wears ({@code wishmob_<id>}). */
    private static final Map<String, Mesh> BY_TAG = new java.util.concurrent.ConcurrentHashMap<>();
    /** Which mesh each attached carrier got, for tests and the log. */
    private static final Map<UUID, String> ATTACHED = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Learn a STORED mesh (docs/MESH_CREATURES.md step 6, attach by id): from now on a driven rig whose carrier is a
     * creature of {@code species} (its species tag, {@code DisplayRig.speciesOn}) gets mesh {@code mesh}, not by matching
     * boxes. {@code skeleton} is the sculpt the rig was spawned from (one box per part), {@code info} j3pack's info.
     * Call on the server thread.
     */
    public static void learn(String mesh, String species, com.google.gson.JsonObject skeleton,
                             com.google.gson.JsonObject info) {
        Mesh m = readMesh(mesh, skeleton, info, new java.util.HashSet<>());
        BY_TAG.put(com.moddingfromamod.entity.WishMobTags.forSpecies(species), m);
        learned++;                                      // a creature already looked at is looked at again
        LOG.add("learned " + mesh + " for " + species);
    }

    /** Forget every stored mesh (a test; the store reloads them at server start). */
    public static void forgetStored(String species) {
        BY_TAG.remove(com.moddingfromamod.entity.WishMobTags.forSpecies(species));
    }

    /** The mesh attached to this carrier, or null. */
    public static String attachedMesh(UUID carrier) {
        return ATTACHED.get(carrier);
    }

    /**
     * The bone each mesh part of this carrier follows NOW: the name the rig being driven gives the display the part reads
     * its pose from (a test: the numbering is what went wrong in).
     */
    public static Map<String, String> bonesFollowed(UUID carrier) {
        Map<String, String> out = new java.util.TreeMap<>();
        State s = LIVE.get(carrier);
        for (var v : com.moddingfromamod.vanilla.VanillaRigAnimator.liveViews()) {
            if (s == null || !v.rig().base().getUUID().equals(carrier)) {
                continue;
            }
            for (Part p : s.parts) {
                int i = p.group() < 0 ? -1 : v.rig().displays().indexOf(s.rig.displays().get(p.group()));
                out.put(p.name(), i < 0 ? "none" : v.rig().groups().get(i).name());
            }
        }
        return out;
    }

    /** Where this carrier's mesh is drawn (its feet: the rig's body box), or null when it has none. */
    public static net.minecraft.world.phys.Vec3 drawnAt(UUID carrier) {
        State s = LIVE.get(carrier);
        return s == null || s.bodyGroup < 0 ? null : s.rig.displays().get(s.bodyGroup).position();
    }

    /**
     * The mesh this carrier wears, or will as soon as its rig is adopted: known the tick it spawns, before
     * {@link #attachedMesh} says so. Null for a creature with none.
     */
    public static String storedMesh(net.minecraft.world.entity.Mob carrier) {
        String on = ATTACHED.get(carrier.getUUID());
        if (on != null || BY_TAG.isEmpty() || KEPT.contains(carrier.getUUID())
                || SEEN.containsKey(carrier.getUUID())) {
            return on;   // attached, or looked at and passed over
        }
        for (String t : carrier.getTags()) {
            Mesh m = BY_TAG.get(t);
            if (m != null) {
                return m.id();
            }
        }
        return null;
    }

    /** The mesh a creature of {@code species} wears, or null. */
    public static String storedMeshOf(String species) {
        Mesh m = BY_TAG.get(com.moddingfromamod.entity.WishMobTags.forSpecies(species));
        return m == null ? null : m.id();
    }

    /** The bones (skeleton box names) of a stored mesh's skeleton. */
    private static java.util.Set<String> bones(Mesh m) {
        java.util.Set<String> out = new java.util.HashSet<>();
        m.boxesOf().values().forEach(out::addAll);
        return out;
    }

    /** j3pack's info and the sculpt the rig was spawned from, read into a Mesh. */
    private static Mesh readMesh(String id, com.google.gson.JsonObject sc, com.google.gson.JsonObject info,
                                 java.util.Set<String> names) {
        List<String> parts = new ArrayList<>();
        info.getAsJsonArray("parts").forEach(e -> parts.add(e.getAsString()));
        Map<String, List<String>> boxesOf = new LinkedHashMap<>();
        sc.getAsJsonArray("parts").forEach(e -> {
            var o = e.getAsJsonObject();
            String pt = o.has("part") ? o.get("part").getAsString() : "body";
            boxesOf.computeIfAbsent(pt, k -> new ArrayList<>()).add(o.get("name").getAsString());
        });
        if (info.has("roots")) {
            info.getAsJsonObject("roots").entrySet().forEach(e -> {
                List<String> bs = boxesOf.get(e.getKey());
                String r = e.getValue().getAsString();
                if (bs != null && bs.remove(r)) {
                    bs.add(0, r);
                }
            });
        }
        Map<String, Integer> raise = new HashMap<>();
        if (info.has("raise")) {
            info.getAsJsonObject("raise").entrySet().forEach(e -> raise.put(e.getKey(), e.getValue().getAsInt()));
        }
        Map<String, Vector3f> axes = new HashMap<>();
        if (info.has("axes")) {
            info.getAsJsonObject("axes").entrySet().forEach(e -> {
                var a = e.getValue().getAsJsonArray();
                axes.put(e.getKey(), new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(),
                        a.get(2).getAsFloat()).normalize());
            });
        }
        Map<String, String> roots = new HashMap<>();
        if (info.has("roots")) {
            info.getAsJsonObject("roots").entrySet().forEach(e -> roots.put(e.getKey(), e.getValue().getAsString()));
        }
        return new Mesh(id, parts, boxesOf, names, raise, axes, vecs(info, "grips"), vecs(info, "pivots"), roots);
    }

    /**
     * The stored mesh for this carrier: its species' (the carrier's own species first, then, for a fork, its
     * ancestor's), or null. Only if every box the rig hangs is one of the mesh's skeleton bones: a creature changed
     * since (wings added by a modify) keeps its boxes rather than wear a mesh that no longer fits it.
     */
    private static Mesh storedFor(com.moddingfromamod.vanilla.VanillaRigAnimator.LiveView v) {
        if (BY_TAG.isEmpty()) {
            return null;
        }
        Mesh m = null;
        var sp = DisplayRig.speciesOn(v.rig().base());
        if (sp != null) {
            m = BY_TAG.get(com.moddingfromamod.entity.WishMobTags.forSpecies(sp.id()));
            if (m == null && com.moddingfromamod.marshal.ArtifactOwner.isFork(sp.id())) {
                m = BY_TAG.get(com.moddingfromamod.entity.WishMobTags.forSpecies(
                        com.moddingfromamod.marshal.ArtifactOwner.baseOf(sp.id())));
            }
        } else {
            for (String t : v.rig().base().getTags()) {             // a species the registry does not hold (a test)
                if (com.moddingfromamod.entity.WishMobTags.isSpeciesTag(t) && BY_TAG.containsKey(t)) {
                    m = BY_TAG.get(t);
                    break;
                }
            }
        }
        if (m == null) {
            return null;
        }
        java.util.Set<String> bones = bones(m);
        for (var p : v.rigSpaceParts()) {
            if (!bones.contains(p.name())) {
                LOG.add("stored " + m.id() + ": not on this rig, its box " + p.name() + " is not a bone of the mesh");
                return null;
            }
        }
        return m;
    }
    /** What a carrier was last looked at as: its rig, and how many meshes had been learned by then. */
    private record Seen(DisplayRig rig, int learned) {
    }

    private static final Map<UUID, Seen> SEEN = new HashMap<>();
    /** Carriers left as boxes on purpose ({@link #keepBoxes}). */
    private static final java.util.Set<UUID> KEPT = new java.util.HashSet<>();
    private static int learned;

    /**
     * Learn the meshes in {@code dir}: every {@code <id>_sculpt.json} (the sculpt the mesh was made from) beside its
     * {@code <id>.json} (j3pack's info). From then on ANY rig the core drives whose boxes are that sculpt's gets the
     * mesh by itself, within a tick of being driven: a real wish's rig as much as a test's (the rig is found through
     * {@code VanillaRigAnimator.liveViews()}, which lists every driven rig).
     */
    public static int loadDir(java.nio.file.Path dir) throws java.io.IOException {
        try (var files = java.nio.file.Files.list(dir)) {
            for (var f : files.toList()) {
                String n = f.getFileName().toString();
                if (!n.endsWith("_sculpt.json")) {
                    continue;
                }
                String id = n.substring(0, n.length() - "_sculpt.json".length());
                var infoFile = dir.resolve(id + ".json");
                if (!java.nio.file.Files.exists(infoFile)) {
                    continue;
                }
                var j4 = dir.resolve(id + "_j4.json");
                if (java.nio.file.Files.exists(j4)) {
                    J4MapFrames.load(id, j4);
                }
                // the SKELETON sculpt (one box per mesh part, {@link com.moddingfromamod.species.mesh.MeshSkeleton}) when asked for and
                // present: the rig is spawned from it, so the catalogue must recognise its boxes
                var skel = dir.resolve(id + "_skeleton.json");
                var sculptFile = SKELETON && java.nio.file.Files.exists(skel) ? skel : f;
                var sc = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(sculptFile)).getAsJsonObject();
                var info = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(infoFile))
                        .getAsJsonObject();
                List<String> parts = new ArrayList<>();
                info.getAsJsonArray("parts").forEach(e -> parts.add(e.getAsString()));
                Map<String, List<String>> boxesOf = new LinkedHashMap<>();
                sc.getAsJsonArray("parts").forEach(e -> {
                    var o = e.getAsJsonObject();
                    String pt = o.has("part") ? o.get("part").getAsString() : "body";
                    boxesOf.computeIfAbsent(pt, k -> new ArrayList<>()).add(o.get("name").getAsString());
                });
                // each box as the rig holds it (rig space), so a driven rig is recognised by its boxes themselves
                java.util.Set<String> names = new java.util.HashSet<>();
                var own = com.moddingfromamod.runtime.CreatureSculpt.parseParts(sc.getAsJsonArray("parts"));
                List<com.moddingfromamod.runtime.CreatureSculpt.Part> rigSpaced;
                if (sculptFile == skel) {
                    // the skeleton is placed by the FULL shape's middle (#518, DisplayRig.rigSpace(bones,
                    // shape)), so its rig-space boxes are keyed the same way, or no rig would ever match
                    var shape = shapeParts(com.google.gson.JsonParser
                            .parseString(java.nio.file.Files.readString(f)).getAsJsonObject().getAsJsonArray("parts"));
                    rigSpaced = rigSpaceWithShape(own, shape);
                } else {
                    rigSpaced = com.moddingfromamod.vanilla.RigFit.intoRigSpace(own);
                }
                rigSpaced.forEach(q -> names.add(key(q)));
                // the part's root bone first (j3pack's "roots": arm_l -> armR): a clip moves that bone, and a part following
                // another of its boxes (a character's arm followed piece21) misses the clip's swing
                if (info.has("roots")) {
                    info.getAsJsonObject("roots").entrySet().forEach(e -> {
                        List<String> bs = boxesOf.get(e.getKey());
                        String r = e.getValue().getAsString();
                        if (bs != null && bs.remove(r)) {
                            bs.add(0, r);
                        }
                    });
                }
                Map<String, Integer> raise = new HashMap<>();
                if (info.has("raise")) {
                    info.getAsJsonObject("raise").entrySet().forEach(e -> raise.put(e.getKey(), e.getValue().getAsInt()));
                }
                Map<String, Vector3f> axes = new HashMap<>();
                if (info.has("axes")) {
                    info.getAsJsonObject("axes").entrySet().forEach(e -> {
                        var a = e.getValue().getAsJsonArray();
                        axes.put(e.getKey(), new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(),
                                a.get(2).getAsFloat()).normalize());
                    });
                }
                Map<String, Vector3f> grips = vecs(info, "grips");
                Map<String, Vector3f> pivots = vecs(info, "pivots");
                Map<String, String> roots = new HashMap<>();
                if (info.has("roots")) {
                    info.getAsJsonObject("roots").entrySet().forEach(e -> roots.put(e.getKey(), e.getValue().getAsString()));
                }
                CATALOGUE.put(id, new Mesh(id, parts, boxesOf, names, raise, axes, grips, pivots, roots));
            }
        }
        return CATALOGUE.size();
    }

    private static String key(com.moddingfromamod.runtime.CreatureSculpt.Part q) {
        return String.format(java.util.Locale.ROOT, "%s|%.3f,%.3f,%.3f|%.3f,%.3f,%.3f|%x", q.name(), q.from()[0],
                q.from()[1], q.from()[2], q.to()[0], q.to()[1], q.to()[2], q.colour());
    }

    /** Leave this carrier's rig as boxes (a side-by-side control). */
    public static void keepBoxes(UUID carrier) {
        KEPT.add(carrier);
    }

    /**
     * New driven rigs whose sculpt is a known mesh's: give them the mesh. A carrier is looked at once per RIG and per
     * mesh learned, not once ever: a creature made again is reshaped on the carrier and the displays it has, with a new
     * rig that numbers its boxes in the new version's order. A mesh left on the old rig then read each part's swing off
     * another bone's box (the legs followed the tail and the head), and kept the old version's look.
     */
    private static void adoptNew() {
        if (CATALOGUE.isEmpty() && BY_TAG.isEmpty()) {
            return;
        }
        var views = com.moddingfromamod.vanilla.VanillaRigAnimator.liveViews();
        if (SEEN.size() > 2 * views.size() + 64) {       // creatures long gone
            java.util.Set<UUID> here = new java.util.HashSet<>();
            views.forEach(v -> here.add(v.rig().base().getUUID()));
            SEEN.keySet().retainAll(here);
        }
        for (var v : views) {
            UUID c = v.rig().base().getUUID();
            Seen seen = SEEN.get(c);
            if (KEPT.contains(c) || seen != null && seen.rig() == v.rig() && seen.learned() == learned) {
                continue;
            }
            SEEN.put(c, new Seen(v.rig(), learned));
            Mesh stored = storedFor(v);
            State on = LIVE.get(c);
            if (on != null) {
                if (on.rig == v.rig() && (stored == null || stored.id().equals(on.id))) {
                    continue;                            // the mesh it wears is still its own
                }
                LIVE.remove(c);
                drop(on);
                if (stored == null) {
                    showBoxes(v.rig());                  // no mesh fits it now: the boxes are the creature again
                }
            }
            if (stored != null) {
                try {
                    attach(v.rig(), stored.id(), stored.parts(), stored.boxesOf(), true);
                    LIVE.get(c).raise = stored.raise();
                    LIVE.get(c).axes = stored.axes();
                    LIVE.get(c).mesh = stored;
                    ATTACHED.put(c, stored.id());
                    LOG.add("by id: " + stored.id() + " on a " + v.rig().base().getType().toShortString());
                    // worn in the world: the join packs keep it (pack/BundlePolicy's use record)
                    com.moddingfromamod.species.mesh.MeshLive.used(v.rig().base().level().getServer(), stored.id());
                } catch (Exception e) {
                    LOG.add("by id " + stored.id() + " failed: " + e);
                }
                continue;
            }
            // every box the rig holds is one of the mesh's sculpt's, unchanged (name, place, size and colour)
            java.util.Set<String> names = new java.util.HashSet<>();
            v.rigSpaceParts().forEach(p -> names.add(key(p)));
            for (Mesh m : CATALOGUE.values()) {
                if (!names.isEmpty() && m.boxNames().containsAll(names)) {
                    try {
                        attach(v.rig(), m.id(), m.parts(), m.boxesOf());
                        LIVE.get(c).raise = m.raise();
                        LIVE.get(c).axes = m.axes();
                        LIVE.get(c).mesh = m;
                        LOG.add("auto: " + m.id() + " on a " + v.rig().base().getType().toShortString());
                    } catch (Exception e) {
                        LOG.add("auto " + m.id() + " failed: " + e);
                    }
                    break;
                }
                java.util.Set<String> only = new java.util.TreeSet<>(names);
                only.removeAll(m.boxNames());
                java.util.Set<String> missing = new java.util.TreeSet<>(m.boxNames());
                missing.removeAll(names);
                LOG.add("no " + m.id() + " (" + names.size() + " vs " + m.boxNames().size() + "): rig only "
                        + only.stream().limit(8).toList() + ", sculpt only " + missing.stream().limit(8).toList());
            }
        }
    }

    @SubscribeEvent
    public static void onStarted(net.neoforged.neoforge.event.server.ServerStartedEvent event) {
        String dir = System.getProperty("moddingfromamod.j3dir");
        if (dir != null && !dir.isBlank()) {
            try {
                LOG.add("catalogue: " + loadDir(java.nio.file.Path.of(dir)) + " meshes from " + dir);
            } catch (java.io.IOException e) {
                LOG.add("catalogue failed: " + e);
            }
        }
    }

    private static ItemStack stack(String id, String part, int tint) {
        ItemStack st = new ItemStack(Items.STICK);
        st.set(DataComponents.ITEM_MODEL, ResourceLocation.fromNamespaceAndPath("j3", id + "_" + part));
        st.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of(), List.of(), List.of(), List.of(tint)));
        return st;
    }

    private static void hideBoxes(State s) {
        for (Entity e : s.rig.displays()) {
            if (e instanceof Display.ItemDisplay idp && !idp.getSlot(0).get().isEmpty()) {
                idp.getSlot(0).set(ItemStack.EMPTY);
            }
            // and never sent to anyone again (the mixin UnsentDisplayMixin): the server still poses it for the mesh to
            // read, no client is told. Re-registered with the tracker once, so a client that already has it is told to
            // drop it.
            if (e instanceof Display && !e.isRemoved() && e.addTag("j3unsent")
                    && e.level() instanceof ServerLevel sl) {
                sl.getChunkSource().removeEntity(e);
                sl.getChunkSource().addEntity(e);
            }
        }
    }

    /** Send a rig's boxes again after {@link #hideBoxes} (a reshape has already dressed them for the new shape). */
    private static void showBoxes(DisplayRig rig) {
        for (Entity e : rig.displays()) {
            if (!e.isRemoved() && e.removeTag("j3unsent") && e.level() instanceof ServerLevel sl) {
                sl.getChunkSource().removeEntity(e);
                sl.getChunkSource().addEntity(e);
            }
        }
    }

    /** Take a mesh off its carrier: both its forms, and the record that it wears one. */
    private static void drop(State s) {
        for (Part p : s.parts) {
            if (p.display() != null) {
                p.display().discard();
            }
        }
        J4MapFrames.detach(s.rig.base().getUUID());
        ATTACHED.remove(s.rig.base().getUUID());
    }

    private static Quaternionf current(Entity box) {
        Transformation t = DisplayPoseInvoker.moddingfromamod$createTransformation(box.getEntityData());
        return new Quaternionf(t.getLeftRotation());
    }

    private static Quaternionf rest(State s, int gi) {
        return new Quaternionf(s.rig.placed(s.rig.groups().get(gi)).leftRotation());
    }

    /** Rotation of group gi against rest (in the rig's frame). */
    private static Quaternionf delta(State s, int gi) {
        return current(s.rig.displays().get(gi)).mul(rest(s, gi).invert());
    }

    /**
     * The client glides a box display to each new pose over the rig's interval (3 ticks); a mesh part read straight off
     * the box's target would instead jump once per interval (a 12-tick attack seen as four poses, "one jerk"). This
     * glides the mesh the same way: a new target starts a straight ease from where the part is now.
     */
    static final class Ease {
        float from, to, cur;
        long start = Long.MIN_VALUE;

        float at(float target, long now) {
            if (start == Long.MIN_VALUE) {
                from = to = cur = target;
                start = now;
            } else if (Math.abs(target - to) > 1e-5f) {
                from = cur;
                to = target;
                start = now;
            }
            // over the gap PLUS ONE tick, as the core eases its boxes (RigAnimator.ease): over exactly the gap, a move a tick
            // late left the pose still for a tick (the J4 tortoise: 22% of ticks still, 16 motion halts a second)
            float u = Math.min(1f, (now - start + 1) / (float) com.moddingfromamod.vanilla.RigAnimator.ease(
                    com.moddingfromamod.vanilla.VanillaRigAnimator.INTERVAL));
            cur = from + (to - from) * u;
            return cur;
        }
    }

    private static int code(double radians) {                 // 128 = 0, 1..255 = -180..+180 degrees
        return (int) Math.round(Math.max(1, Math.min(255, 128 + Math.toDegrees(radians) / 180.0 * 127)));
    }


    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        adoptNew();
        if (LIVE.isEmpty()) {
            return;
        }
        var it = LIVE.entrySet().iterator();
        while (it.hasNext()) {
            State s = it.next().getValue();
            Entity body = s.bodyGroup >= 0 ? s.rig.displays().get(s.bodyGroup) : null;
            if (body == null || body.isRemoved()) {
                drop(s);
                it.remove();
                continue;
            }
            hideBoxes(s);
            Quaternionf bodyD = delta(s, s.bodyGroup);
            // the body box's own turn and roll against rest. Not XYZ Euler angles: their middle angle (the yaw) only
            // spans +-90 degrees, which stopped a character's mesh turning past the first quarter turn. The yaw is where the
            // box's forward points; the roll is where its up points once that yaw is taken off.
            Vector3f fwd = bodyD.transform(new Vector3f(0, 0, 1));
            float yawD = (float) Math.atan2(fwd.x, fwd.z);
            Vector3f up = new Quaternionf().rotationY(-yawD).mul(bodyD).transform(new Vector3f(0, 1, 0));
            float rollD = (float) Math.atan2(-up.x, up.y);
            long now = body.level().getGameTime();
            LivingEntity carrier = s.rig.living();
            int hurt4 = carrier != null && carrier.hurtTime > 0 && carrier.deathTime == 0
                    ? Math.round(15f * carrier.hurtTime / Math.max(1, carrier.hurtDuration)) : 0;
            if (carrier != null && carrier.deathTime > 0 && s.deathStart < 0) {
                s.deathStart = now - (carrier.deathTime - 1);    // vanilla's flop runs from deathTime 1
            }
            // SMOOTH AT THE FRAME RATE ("not 60fps during a turn"): heading and limb swings ride the
            // display's own yaw and rotation, which the CLIENT glides every frame (teleport_duration, transformation
            // interpolation), and the shader reads them off the face normal (continuous at scale 1; the 0.001 scale had
            // saturated it into 45-degree steps). The tint carries only what a single direction cannot: the heading to
            // the nearest 1.4 degrees (to tell a limb swung past 90 degrees from a half turn), the tick the death flop
            // began (the shader plays vanilla's flop curve from it, per frame), and the hurt flash.
            double hd = Math.floorMod(Math.round((180.0 - body.getYRot()) / 360.0 * 256.0), 256);
            int dead = s.deathStart >= 0 ? 1 : 0;
            int tint = ((int) hd << 16) | ((int) (s.deathStart >= 0 ? Math.floorMod(s.deathStart, 24000L) % 256 : 0) << 8)
                    | (dead << 4) | hurt4;
            double[] j4pose = null;
            int[] j4sel = null;
            if (J4MapFrames.attached(s.rig.base().getUUID())) {
                j4pose = new double[6 + s.parts.size()];
                j4sel = new int[s.parts.size()];
            }
            int pi = -1;
            for (Part p : s.parts) {
                pi++;
                var d = p.display();
                if (d == null) {
                    // J4: the same pose, eased per tick on the server (the shader interpolates between ticks)
                    float a = 0f;
                    int sel = 0;
                    if (!p.name().equals("body") && p.group() >= 0) {
                        Quaternionf rel = new Quaternionf(bodyD).invert().mul(delta(s, p.group()));
                        float[] ts = s.turnSum.computeIfAbsent(p.name(), q -> new float[3]);
                        float[] tw = {twist(rel, 1, 0, 0), twist(rel, 0, 1, 0), twist(rel, 0, 0, 1)};
                        for (int i = 0; i < 3; i++) {
                            ts[i] += Math.abs(tw[i]);
                        }
                        int big = ts[0] >= ts[1] && ts[0] >= ts[2] ? 0 : ts[1] >= ts[2] ? 1 : 2;
                        if (ts[big] > 0.5f) {
                            sel = big + 1;
                        }
                        Vector3f k = s.axes.getOrDefault(p.name(), new Vector3f(1, 0, 0));
                        a = sel == 0 ? twist(rel, k.x, k.y, k.z) : tw[sel - 1];
                    }
                    j4pose[6 + pi] = s.ease.computeIfAbsent(p.name(), q -> new Ease()).at(a, now);
                    j4sel[pi] = sel;
                    s.sel.put(p.name(), sel);
                    s.angle.put(p.name(), a);
                    continue;
                }
                // where the body box is, turned as it is: the carrier's path and the rig's drawn heading, glided by the
                // client over teleport_duration
                if (d.getX() != body.getX() || d.getY() != body.getY() || d.getZ() != body.getZ()
                        || d.getYRot() != body.getYRot()) {
                    d.teleportTo(body.getX(), body.getY(), body.getZ());
                    d.setYRot(body.getYRot());
                }
                float a = 0f;
                int sel = 0;                                     // 0: the pack's own axis; 1/2/3: the body's X/Y/Z
                if (!p.name().equals("body") && p.group() >= 0) {
                    Quaternionf rel = new Quaternionf(bodyD).invert().mul(delta(s, p.group()));
                    // WHICH axis the box turns about, learned from what it has done so far: a leg swings about X, a
                    // sprawled leg twists about Y, a wing flaps about Z. The mesh turns about the same one (the tint
                    // names it), so it follows any limb the rig moves, not only one about the axis j3pack baked in.
                    float[] ts = s.turnSum.computeIfAbsent(p.name(), q -> new float[3]);
                    float[] tw = {twist(rel, 1, 0, 0), twist(rel, 0, 1, 0), twist(rel, 0, 0, 1)};
                    for (int i = 0; i < 3; i++) {
                        ts[i] += Math.abs(tw[i]);
                    }
                    int big = ts[0] >= ts[1] && ts[0] >= ts[2] ? 0 : ts[1] >= ts[2] ? 1 : 2;
                    if (ts[big] > 0.5f) {
                        sel = big + 1;
                    }
                    // the swing about the limb's OWN axis (j3pack read it off the rig's clips): the twist part of the
                    // turn, so no swing is lost to an axis that is not X (the old reading shrank any turn off X toward
                    // nothing, a leg whose box was turned at rest barely moved)
                    Vector3f k = s.axes.getOrDefault(p.name(), new Vector3f(1, 0, 0));
                    a = sel == 0 ? twist(rel, k.x, k.y, k.z) : tw[sel - 1];
                    float turn = (float) (2 * Math.acos(Math.min(1.0, Math.abs(rel.w))));
                    float[] st = s.stats.computeIfAbsent(p.name(), q -> new float[5]);
                    st[0] = Math.max(st[0], Math.abs(a));
                    if (turn > st[1]) {                       // the axis the box really turns about, at its largest turn
                        st[1] = turn;
                        var aa = new org.joml.AxisAngle4f().set(rel);
                        st[2] = aa.x;
                        st[3] = aa.y;
                        st[4] = aa.z;
                    }
                }
                // the rig sets a box's pose every INTERVAL ticks and the client glides it there over INTERVAL; the mesh
                // part gets the same pose at the same moment, glided the same way
                Float was = s.angle.put(p.name(), a);
                if (was == null || Math.abs(was - a) > 1e-4f) {
                    var pose = (DisplayPoseInvoker) d;
                    pose.moddingfromamod$setTransformation(new Transformation(new Vector3f(),
                            // HALF the swing: under 90 degrees for any swing, so the normal's heading never flips and
                            // needs no per-tick tint to resolve it (which, in a fast turn, lagged the glided yaw by more
                            // than 90 degrees and flipped parts of a dragon the wrong way)
                            new Quaternionf().rotationX(a / 2f), new Vector3f(1f, 1f, 1f), new Quaternionf()));
                    pose.moddingfromamod$setTransformationInterpolationDuration(
                            com.moddingfromamod.vanilla.RigAnimator.ease(com.moddingfromamod.vanilla.VanillaRigAnimator.INTERVAL));   // the gap plus one tick, as the core eases its boxes (exactly the gap stalled on every late packet)
                    pose.moddingfromamod$setTransformationInterpolationDelay(0);
                }
                s.sel.put(p.name(), sel);
                if (j4pose != null) {                    // the J4 form gets the same swing, glided per tick
                    j4pose[6 + pi] = s.ease.computeIfAbsent(p.name(), q -> new Ease()).at(a, now);
                    j4sel[pi] = sel;
                }
                int pt = tint | (sel << 5);
                Integer was2 = s.tint.put(p.name(), pt);
                if (was2 == null || was2 != pt) {
                    d.getSlot(0).set(stack(s.id, p.name(), pt));
                }
            }
            if (DEBUG && now % 40 == 0) {               // -Dmoddingfromamod.j3debug=on: each part's angle and axis
                StringBuilder sb = new StringBuilder("j3debug " + s.id + " yaw=" + body.getYRot());
                for (Part p : s.parts) {
                    sb.append(' ').append(p.name()).append("[g").append(p.group()).append(" sel=")
                            .append(s.sel.get(p.name())).append(" a=").append(s.angle.get(p.name()));
                    if (p.group() >= 0) {
                        sb.append(" d=").append(delta(s, p.group()));
                    }
                    sb.append(']');
                }
                org.slf4j.LoggerFactory.getLogger("j3debug").info(sb.toString());
            }
            if (j4pose != null) {
                // the body box moves every rig interval and the client glides it; here each value is glided per tick
                // the same way, and the shader interpolates between ticks
                float yaw = body.getYRot();
                Ease ye = s.ease.computeIfAbsent("yaw", q -> new Ease());
                float prevYaw = ye.to;
                if (ye.start != Long.MIN_VALUE) {
                    yaw = prevYaw + (float) Math.IEEEremainder(yaw - prevYaw, 360.0);
                }
                float ey = ye.at(yaw, now);
                j4pose[0] = s.ease.computeIfAbsent("x", q -> new Ease()).at((float) body.getX(), now);
                j4pose[1] = s.ease.computeIfAbsent("y", q -> new Ease()).at((float) body.getY(), now);
                j4pose[2] = s.ease.computeIfAbsent("z", q -> new Ease()).at((float) body.getZ(), now);
                j4pose[3] = Math.toRadians(180.0 - ey);
                j4pose[4] = s.deathStart >= 0
                        ? -Math.toRadians(Math.min(1.0, Math.sqrt(Math.max(0, (now - s.deathStart) / 20.0 * 1.6))) * 90.0) : 0;
                j4pose[5] = hurt4;
                if (STILL) {                            // debug: every part at rest (-Dmoddingfromamod.j4still=on)
                    for (int q = 6; q < j4pose.length; q++) {
                        j4pose[q] = 0;
                    }
                    java.util.Arrays.fill(j4sel, 0);
                }
                J4MapFrames.pose(s.rig.base().getUUID(), (ServerLevel) body.level(), now, j4pose, j4sel);
            }
        }
    }
}
