package com.moddingfromamod.species.mesh;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.runtime.CreatureSculpt;
import com.moddingfromamod.species.mesh.draw.MeshFollow;
import com.moddingfromamod.species.mesh.draw.J4MapFrames;
import com.moddingfromamod.species.mesh.draw.MeshAudience;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.vanilla.CarrierPool;
import com.moddingfromamod.vanilla.DisplayRig;
import com.moddingfromamod.vanilla.VanillaRigAnimator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Gate B: a detailed creature's mesh, where it runs</b> (docs/MESH_CREATURES.md steps 6-7, D4).
 * <ul>
 *   <li><b>Attach by id</b>: a stored mesh learned for species S goes on a rig of S (its carrier's species tag), and NOT
 *       on a rig with the very same boxes of another species: the creature is identified, not its boxes matched.</li>
 *   <li><b>The audience</b>: a player whose join packs hold the mesh is sent its J3 displays and no maps; one whose packs
 *       do not is sent the J4 maps (as a tracker of the creature) and no J3 displays.</li>
 * </ul>
 * One batch of its own: it holds the mesh catalogue's statics.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public class MeshAttachGameTest {

    private static final String SKELETON = "{\"parts\":["
            + "{\"name\":\"body\",\"part\":\"body\",\"colour\":\"#562F15\",\"pivot\":[0,8,0],\"from\":[-5,4,-6],\"to\":[5,12,6]},"
            + "{\"name\":\"head\",\"part\":\"head\",\"parent\":\"body\",\"colour\":\"#562F15\",\"pivot\":[0,12,-5],"
            + "\"from\":[-3,10,-10],\"to\":[3,16,-4]}]}";

    @GameTest(template = "empty_test", batch = "meshattach", timeoutTicks = 200)
    public static void aStoredMeshGoesOnItsOwnSpeciesAndEachPlayerGetsTheirForm(GameTestHelper helper) throws Exception {
        String tag = Long.toHexString(System.nanoTime() & 0xffffffL);
        String species = "gt_hq_mesh_" + tag;
        String other = "gt_hq_other_" + tag;
        String mesh = "gthq_" + tag;
        Path tmp = Files.createTempDirectory("meshattach");
        JsonObject j4 = new JsonObject();
        JsonArray parts = new JsonArray();
        parts.add("body");
        parts.add("head");
        j4.add("parts", parts);
        JsonArray maps = new JsonArray();
        maps.add(Base64.getEncoder().encodeToString(new byte[128 * 128]));
        j4.add("maps", maps);
        JsonArray ids = new JsonArray();
        for (int i = 0; i < 64; i++) {
            ids.add(4 + i);
        }
        j4.add("ids", ids);
        j4.addProperty("ymid", 0.5);
        Files.writeString(tmp.resolve("j4.json"), j4.toString());
        J4MapFrames.load(mesh, tmp.resolve("j4.json"));
        JsonObject info = new JsonObject();
        info.add("parts", parts);
        JsonObject skeleton = JsonParser.parseString(SKELETON).getAsJsonObject();
        MeshFollow.learn(mesh, species, skeleton, info);

        ServerPlayer holder = MockPlayerNetwork.inLevel(helper, "MeshJ3");
        ServerPlayer newcomer = MockPlayerNetwork.inLevel(helper, "MeshJ4");
        MeshAudience.holdForTest(holder, Set.of(mesh));
        MeshAudience.holdForTest(newcomer, Set.of());

        List<CreatureSculpt.Part> bones = CreatureSculpt.parseParts(skeleton.getAsJsonArray("parts"));
        Vec3 at = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        // both players stand by the creature: the J4 maps go only to players TRACKING it, and a mock lands wherever
        // mocks land (first run: far away, so it tracked nothing and was rightly sent nothing)
        for (ServerPlayer p : List.of(holder, newcomer)) {
            p.teleportTo(helper.getLevel(), at.x + 3, at.y, at.z + 3, java.util.Set.of(), 0f, 0f, true);
        }
        DisplayRig mine = DisplayRig.spawn(helper.getLevel(), at, 0f, bones, bones, 1.0, species,
                CarrierPool.movementOf(List.of(), bones, species));
        DisplayRig theirs = DisplayRig.spawn(helper.getLevel(), at.add(2, 0, 0), 0f, bones, bones, 1.0, other,
                CarrierPool.movementOf(List.of(), bones, other));
        for (DisplayRig r : List.of(mine, theirs)) {
            r.base().setNoAi(true);
            VanillaRigAnimator.drive(r, DisplayRig.rigSpace(bones, bones), Map.of());
        }
        var a = mine.base().getUUID();
        var b = theirs.base().getUUID();
        helper.succeedWhen(() -> {
            // a mock player is never ticked, so the chunk map never re-checks what it tracks: tell it the players are
            // here, now that the creatures exist (2026-12-23: chunk in view, sendable, 4 blocks off, "tracked by []")
            for (ServerPlayer p : List.of(holder, newcomer)) {
                helper.getLevel().getChunkSource().move(p);
            }
            helper.assertTrue(mesh.equals(MeshFollow.attachedMesh(a)),
                    Component.literal("the stored mesh is on its own species' rig, got " + MeshFollow.attachedMesh(a)));
            helper.assertTrue(MeshFollow.attachedMesh(b) == null,
                    Component.literal("NOT on another species' rig with the same boxes (by id, not by boxes)"));
            helper.assertTrue(J4MapFrames.attached(a), Component.literal("its J4 form is made, for players without it"));
            helper.assertTrue(MeshAudience.allowed(holder, Set.of("j3", "j3m:" + mesh)),
                    Component.literal("the player whose pack holds the mesh is sent its J3 displays"));
            helper.assertFalse(MeshAudience.allowed(holder, Set.of("j4", "j4m:" + mesh)),
                    Component.literal("…and not its J4 frames"));
            helper.assertFalse(MeshAudience.allowed(newcomer, Set.of("j3", "j3m:" + mesh)),
                    Component.literal("the player without it is not sent J3 displays (no model to draw)"));
            helper.assertTrue(MeshAudience.allowed(newcomer, Set.of("j4", "j4m:" + mesh)),
                    Component.literal("…and is sent the J4 frames"));
            var sent = J4MapFrames.sentTo(a);
            helper.assertTrue(sent.contains(newcomer.getUUID()),
                    Component.literal("the J4 player, tracking the creature, was sent its maps: " + sent + " (" + J4MapFrames.why(a, newcomer) + ")"));
            helper.assertFalse(sent.contains(holder.getUUID()),
                    Component.literal("the J3 player was sent no maps: " + sent));
            // passed: put back what the test changed (a failed run's leftovers are another species and mock players)
            MeshFollow.forgetStored(species);
            MeshAudience.holdForTest(holder, null);
            MeshAudience.holdForTest(newcomer, null);
            mine.base().discard();
            theirs.base().discard();
            MockPlayerNetwork.remove(holder);
            MockPlayerNetwork.remove(newcomer);
        });
    }

    /** A walker whose two detailed versions list the same bones in a different order, as a re-made creature's do. */
    private static String walker(String... order) {
        java.util.Map<String, String> box = Map.of(
                "body", "\"part\":\"body\",\"pivot\":[0,8,0],\"from\":[-5,8,-4],\"to\":[5,16,4]",
                "head", "\"part\":\"head\",\"parent\":\"body\",\"pivot\":[0,16,0],\"from\":[-4,16,-4],\"to\":[4,24,4]",
                "legL", "\"part\":\"leg_r\",\"parent\":\"body\",\"pivot\":[3,8,0],\"from\":[1,0,-2],\"to\":[5,8,2]",
                "legR", "\"part\":\"leg_l\",\"parent\":\"body\",\"pivot\":[-3,8,0],\"from\":[-5,0,-2],\"to\":[-1,8,2]");
        StringBuilder sb = new StringBuilder("{\"parts\":[");
        for (String b : order) {
            sb.append(sb.charAt(sb.length() - 1) == '[' ? "" : ",").append("{\"name\":\"").append(b)
                    .append("\",\"colour\":\"#2040C0\",").append(box.get(b)).append('}');
        }
        return sb.append("]}").toString();
    }

    private static void learnWalker(String mesh, String species, JsonObject skeleton) {
        JsonObject info = new JsonObject();
        JsonArray parts = new JsonArray();
        List.of("body", "head", "leg_l", "leg_r").forEach(parts::add);
        info.add("parts", parts);
        MeshFollow.learn(mesh, species, skeleton, info);
    }

    /**
     * <b>A creature made again keeps its legs</b>. A re-made creature is reshaped IN PLACE: the same carrier and
     * the same displays, box {@code i} now worn by the NEW version's bone {@code i}. The mesh kept the old version's
     * numbering, so on a server a re-made creature's legs followed its tail and head and stood still while it walked.
     * Each part must follow its own bone, and wear the version just made.
     */
    @GameTest(template = "empty_test", batch = "meshattach", timeoutTicks = 200)
    public static void aReMadeCreaturesPartsFollowTheirOwnBones(GameTestHelper helper) {
        String tag = Long.toHexString(System.nanoTime() & 0xffffffL);
        String species = "gt_hq_again_" + tag;
        String first = "gthqa_" + tag;
        String second = "gthqb_" + tag;
        JsonObject one = JsonParser.parseString(walker("body", "legL", "legR", "head")).getAsJsonObject();
        JsonObject two = JsonParser.parseString(walker("body", "head", "legL", "legR")).getAsJsonObject();
        List<CreatureSculpt.Part> bonesOne = CreatureSculpt.parseParts(one.getAsJsonArray("parts"));
        List<CreatureSculpt.Part> bonesTwo = CreatureSculpt.parseParts(two.getAsJsonArray("parts"));
        var move = CarrierPool.movementOf(List.of(), bonesOne, species);
        learnWalker(first, species, one);
        DisplayRig rig = DisplayRig.spawn(helper.getLevel(), helper.absoluteVec(new Vec3(1.5, 2, 1.5)), 0f, bonesOne,
                bonesOne, 1.0, species, move);
        rig.base().setNoAi(true);
        VanillaRigAnimator.drive(rig, DisplayRig.rigSpace(bonesOne, bonesOne), Map.of());
        var id = rig.base().getUUID();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(first.equals(MeshFollow.attachedMesh(id)),
                        Component.literal("the first version is on, got " + MeshFollow.attachedMesh(id))))
                .thenExecute(() -> {
                    learnWalker(second, species, two);
                    DisplayRig again = DisplayRig.reshapeInPlace(helper.getLevel(), rig, bonesTwo, 1.0, species, move);
                    helper.assertTrue(again != null && again.displays().equals(rig.displays()),
                            Component.literal("the control: reshaped in place, on the same displays"));
                    VanillaRigAnimator.drive(again, DisplayRig.rigSpace(bonesTwo, bonesTwo), Map.of());
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    Map<String, String> follows = MeshFollow.bonesFollowed(id);
                    helper.assertTrue(Map.of("body", "body", "head", "head", "leg_l", "legR", "leg_r", "legL")
                            .equals(follows), Component.literal("each part follows its own bone, got " + follows));
                    helper.assertTrue(second.equals(MeshFollow.attachedMesh(id)),
                            Component.literal("it wears the version just made, got " + MeshFollow.attachedMesh(id)));
                    MeshFollow.forgetStored(species);
                    rig.base().discard();
                })
                .thenSucceed();
    }

    /**
     * A creature is looked at again when something changed: one standing as boxes gets a mesh learned later, and
     * one changed so that no mesh fits it is its boxes again, sent to players, not an invisible creature.
     */
    @GameTest(template = "empty_test", batch = "meshattach", timeoutTicks = 200)
    public static void aChangedCreatureIsLookedAtAgain(GameTestHelper helper) {
        String tag = Long.toHexString(System.nanoTime() & 0xffffffL);
        String species = "gt_hq_later_" + tag;
        String mesh = "gthqc_" + tag;
        JsonObject one = JsonParser.parseString(walker("body", "legL", "legR", "head")).getAsJsonObject();
        JsonObject changed = JsonParser.parseString(walker("body", "legL", "legR", "head")
                .replace("\"name\":\"head\"", "\"name\":\"wing\"")).getAsJsonObject();
        List<CreatureSculpt.Part> bones = CreatureSculpt.parseParts(one.getAsJsonArray("parts"));
        List<CreatureSculpt.Part> other = CreatureSculpt.parseParts(changed.getAsJsonArray("parts"));
        var move = CarrierPool.movementOf(List.of(), bones, species);
        // another species' mesh, so the catalogue is not empty and the creature is looked at (and passed over) at once
        learnWalker("gthqd_" + tag, "gt_hq_else_" + tag, one);
        DisplayRig rig = DisplayRig.spawn(helper.getLevel(), helper.absoluteVec(new Vec3(1.5, 2, 1.5)), 0f, bones,
                bones, 1.0, species, move);
        rig.base().setNoAi(true);
        VanillaRigAnimator.drive(rig, DisplayRig.rigSpace(bones, bones), Map.of());
        var id = rig.base().getUUID();
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(MeshFollow.attachedMesh(id) == null, Component.literal("boxes while it has no mesh"));
                    learnWalker(mesh, species, one);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(mesh.equals(MeshFollow.attachedMesh(id)),
                            Component.literal("a mesh learned later goes on, got " + MeshFollow.attachedMesh(id)));
                    helper.assertTrue(rig.displays().get(0).getTags().contains("j3unsent"),
                            Component.literal("the control: its boxes are hidden under the mesh"));
                    DisplayRig again = DisplayRig.reshapeInPlace(helper.getLevel(), rig, other, 1.0, species, move);
                    VanillaRigAnimator.drive(again, DisplayRig.rigSpace(other, other), Map.of());
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(MeshFollow.attachedMesh(id) == null,
                            Component.literal("a mesh that no longer fits comes off, got " + MeshFollow.attachedMesh(id)));
                    for (var d : rig.displays()) {
                        helper.assertFalse(d.getTags().contains("j3unsent")
                                || ((net.minecraft.world.entity.Display.ItemDisplay) d).getSlot(0).get().isEmpty(),
                                Component.literal("its boxes are drawn again"));
                    }
                    MeshFollow.forgetStored(species);
                    MeshFollow.forgetStored("gt_hq_else_" + tag);
                    rig.base().discard();
                })
                .thenSucceed();
    }
}
