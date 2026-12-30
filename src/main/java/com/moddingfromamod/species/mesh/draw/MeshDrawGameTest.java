package com.moddingfromamod.species.mesh.draw;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.runtime.CreatureSculpt;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.TestIds;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.vanilla.CarrierPool;
import com.moddingfromamod.vanilla.DisplayRig;
import com.moddingfromamod.vanilla.VanillaRigAnimator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * <b>Gate B: what each player is SENT of a detailed creature</b> (docs/MESH_CREATURES.md; plan A5). The rules are
 * {@link MeshForms} and {@link J4Ring} (Gate A); these drive the real classes in a real level:
 * <ul>
 *   <li>a J3 player tracking the creature is sent none of its maps, while a J4 tracker is sent the full maps of both
 *       frame sets, the whole pose ring and then a pose entry a tick;</li>
 *   <li>a player who starts tracking it later is sent the full maps and ring then (the first tracker is not sent them
 *       again), and one who logs out and back in is sent them again;</li>
 *   <li>the packs pushed at a player's join decide J3 or J4 for him, until his next join;</li>
 *   <li>a mesh creature's parts that come back from a save are dropped as they load; nothing else is.</li>
 * </ul>
 * The first three share batch {@code meshdraw} (each its own creature, mesh and players). The join test changes the
 * server's published packs, a static every player reads, so it has a batch of its own and puts them back on every ending.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public class MeshDrawGameTest {

    private static final String SKELETON = "{\"parts\":["
            + "{\"name\":\"body\",\"part\":\"body\",\"colour\":\"#562F15\",\"pivot\":[0,8,0],\"from\":[-5,4,-6],\"to\":[5,12,6]},"
            + "{\"name\":\"head\",\"part\":\"head\",\"parent\":\"body\",\"colour\":\"#562F15\",\"pivot\":[0,12,-5],"
            + "\"from\":[-3,10,-10],\"to\":[3,16,-4]}]}";
    /** Maps in the test mesh (one): each creature has two frame sets, so a full send is two maps. */
    private static final int MAPS = 1;

    /** A stored mesh learned for its own species, standing in the plot, driven by the core's animator. */
    private record Creature(String mesh, String species, DisplayRig rig, Vec3 at) {
        UUID key() {
            return rig.base().getUUID();
        }
    }

    private static Creature creature(GameTestHelper helper, String prefix) throws Exception {
        String n = TestIds.id(prefix);
        String mesh = "gtmd_" + n;
        String species = "gt_md_" + n;
        Path tmp = Files.createTempDirectory("meshdraw");
        JsonObject j4 = new JsonObject();
        JsonArray parts = new JsonArray();
        parts.add("body");
        parts.add("head");
        j4.add("parts", parts);
        JsonArray maps = new JsonArray();
        for (int m = 0; m < MAPS; m++) {
            maps.add(Base64.getEncoder().encodeToString(new byte[128 * 128]));
        }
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
        List<CreatureSculpt.Part> bones = CreatureSculpt.parseParts(skeleton.getAsJsonArray("parts"));
        Vec3 at = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        DisplayRig rig = DisplayRig.spawn(helper.getLevel(), at, 0f, bones, bones, 1.0, species,
                CarrierPool.movementOf(List.of(), bones, species));
        rig.base().setNoAi(true);
        VanillaRigAnimator.drive(rig, DisplayRig.rigSpace(bones, bones), Map.of());
        Creature c = new Creature(mesh, species, rig, at);
        MockPlayerNetwork.afterTest(helper, () -> {
            MeshFollow.forgetStored(species);
            rig.base().discard();
        });
        return c;
    }

    /** A mock player of this test's own, whose join packs hold exactly {@code held}; gone on every ending. */
    private static ServerPlayer player(GameTestHelper helper, Set<String> held) {
        ServerPlayer p = MockPlayerNetwork.inLevel(helper, TestIds.id("MDraw"));
        MeshAudience.holdForTest(p, held);
        MockPlayerNetwork.afterTest(helper, () -> {
            MeshAudience.holdForTest(p, null);
            MockPlayerNetwork.remove(p);
        });
        return p;
    }

    private static void standBy(GameTestHelper helper, ServerPlayer p, Vec3 at, double dz) {
        p.teleportTo(helper.getLevel(), at.x + 3, at.y, at.z + 3 + dz, Set.of(), 0f, 0f, true);
        helper.getLevel().getChunkSource().move(p);
    }

    /**
     * A mock player is never ticked, so the chunk map never re-checks what it tracks: tell it where the players are
     * (2026-12-23, MeshAttachGameTest: chunk in view, 4 blocks off, "tracked by []").
     */
    private static void moved(GameTestHelper helper, ServerPlayer... players) {
        for (ServerPlayer p : players) {
            helper.getLevel().getChunkSource().move(p);
        }
    }

    private static String seen(Creature c, ServerPlayer p) {
        return p.getGameProfile().getName() + " " + J4MapFrames.sent(c.key(), p.getUUID()) + " ("
                + J4MapFrames.why(c.key(), p) + ")";
    }

    /**
     * A J3 player and a J4 player stand by one creature: the J4 player is sent the full maps of both frame sets, the
     * whole ring and then pose entries; the J3 player, tracking the same creature, is sent nothing at all.
     */
    @GameTest(template = "empty_test", batch = "meshdraw", timeoutTicks = 200)
    public static void aJ4TrackerGetsTheMapsAndRingAndAJ3PlayerNone(GameTestHelper helper) throws Exception {
        Creature c = creature(helper, "ring");
        ServerPlayer j3 = player(helper, Set.of(c.mesh()));
        ServerPlayer j4 = player(helper, Set.of());
        standBy(helper, j3, c.at(), 0);
        standBy(helper, j4, c.at(), 1);
        helper.succeedWhen(() -> {
            moved(helper, j3, j4);
            J4MapFrames.Sent got = J4MapFrames.sent(c.key(), j4.getUUID());
            helper.assertTrue(got.fullMaps() == 2 * MAPS,
                    Component.literal("the J4 tracker gets each set's full maps once: " + seen(c, j4)));
            helper.assertTrue(got.rings() >= MAPS,
                    Component.literal("…the whole pose ring of the set it is shown: " + seen(c, j4)));
            helper.assertTrue(got.entries() > 0, Component.literal("…then a pose entry a tick: " + seen(c, j4)));
            helper.assertTrue(J4MapFrames.sentTo(c.key()).contains(j4.getUUID()),
                    Component.literal("…and is recorded as sent: " + J4MapFrames.sentTo(c.key())));
            helper.assertTrue(J4MapFrames.sent(c.key(), j3.getUUID()).total() == 0,
                    Component.literal("the J3 player, tracking the same creature, gets no map packet: " + seen(c, j3)));
        });
    }

    /**
     * A second J4 player who comes into range later is sent the full maps and ring then, without the first being sent
     * them again; when he logs out he is forgotten, and coming back sends them again.
     */
    @GameTest(template = "empty_test", batch = "meshdraw", timeoutTicks = 300)
    public static void aNewTrackerGetsTheFullMaps(GameTestHelper helper) throws Exception {
        Creature c = creature(helper, "late");
        ServerPlayer first = player(helper, Set.of());
        ServerPlayer later = player(helper, Set.of());
        standBy(helper, first, c.at(), 0);
        // the later player starts far out of the creature's tracking range (more than 16 chunks)
        standBy(helper, later, c.at(), 320);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    moved(helper, first, later);
                    helper.assertTrue(J4MapFrames.sent(c.key(), first.getUUID()).rings() >= MAPS,
                            Component.literal("the first tracker has the maps and ring: " + seen(c, first)));
                    helper.assertTrue(J4MapFrames.sent(c.key(), later.getUUID()).total() == 0,
                            Component.literal("the control: out of range, the later player is sent nothing: "
                                    + seen(c, later)));
                })
                .thenExecute(() -> standBy(helper, later, c.at(), 1))
                .thenWaitUntil(() -> {
                    moved(helper, first, later);
                    J4MapFrames.Sent got = J4MapFrames.sent(c.key(), later.getUUID());
                    helper.assertTrue(got.fullMaps() == 2 * MAPS && got.rings() >= MAPS,
                            Component.literal("the new tracker is sent the full maps and the ring: " + seen(c, later)));
                })
                .thenExecute(() -> {
                    helper.assertTrue(J4MapFrames.sent(c.key(), first.getUUID()).fullMaps() == 2 * MAPS,
                            Component.literal("the first tracker is not sent them again: " + seen(c, first)));
                    // he logs out and back in (his client forgot the maps): the next tick he is a new tracker again.
                    // (Walking out of range and back cannot be staged with a mock: nothing ever ticks its chunk
                    // sender, so the chunk it comes back to stays pending and vanilla never tracks the creature again.)
                    J4MapFrames.onLeave(new PlayerEvent.PlayerLoggedOutEvent(later));
                    helper.assertFalse(J4MapFrames.sentTo(c.key()).contains(later.getUUID()),
                            Component.literal("a player who leaves is forgotten: " + seen(c, later)));
                })
                .thenWaitUntil(() -> {
                    moved(helper, first, later);
                    helper.assertTrue(J4MapFrames.sent(c.key(), later.getUUID()).fullMaps() == 4 * MAPS,
                            Component.literal("back, he is sent the full maps again: " + seen(c, later)));
                    helper.assertTrue(J4MapFrames.sent(c.key(), first.getUUID()).fullMaps() == 2 * MAPS,
                            Component.literal("…and the first tracker still only once: " + seen(c, first)));
                })
                .thenSucceed();
    }

    /**
     * The packs pushed at a player's JOIN decide his form: a player who joined before a bundle carrying the mesh was
     * published is shown it as J4, one who joined after as J3, and the first is shown J3 once he joins again.
     */
    @GameTest(template = "empty_test", batch = "meshjoin", timeoutTicks = 100)
    public static void theJoinPacksDecideJ3OrJ4(GameTestHelper helper) {
        helper.assertTrue(System.getProperty("moddingfromamod.j3players", "").isBlank(),
                Component.literal("premise: the film switch -Dmoddingfromamod.j3players is not set"));
        String inBundle = "gtmj_" + TestIds.id("in");
        String madeLater = "gtmj_" + TestIds.id("later");
        List<MeshAudience.Push> before = MeshAudience.pushes();
        List<ServerPlayer> joined = new ArrayList<>();
        MockPlayerNetwork.afterTest(helper, () -> {
            MeshAudience.publishBundles(before);
            for (ServerPlayer p : joined) {
                MeshAudience.onLeave(new PlayerEvent.PlayerLoggedOutEvent(p));
                MockPlayerNetwork.remove(p);
            }
        });
        ServerPlayer early = MockPlayerNetwork.inLevel(helper, TestIds.id("MJoin"));
        ServerPlayer late = MockPlayerNetwork.inLevel(helper, TestIds.id("MJoin"));
        joined.add(early);
        joined.add(late);

        MeshAudience.publishBundles(List.of());
        MeshAudience.onJoin(new PlayerEvent.PlayerLoggedInEvent(early));
        MeshAudience.publishBundles(List.of(
                new MeshAudience.Push(UUID.nameUUIDFromBytes("gt shaders".getBytes()), "http://127.0.0.1/s.zip",
                        "0".repeat(40), Set.of()),
                new MeshAudience.Push(UUID.nameUUIDFromBytes("gt bundle".getBytes()), "http://127.0.0.1/b.zip",
                        "1".repeat(40), Set.of(inBundle))));
        MeshAudience.onJoin(new PlayerEvent.PlayerLoggedInEvent(late));

        helper.assertTrue(Set.of(inBundle).equals(MeshAudience.packOf(late)),
                Component.literal("the joining player holds exactly the bundles' meshes: " + MeshAudience.packOf(late)));
        helper.assertTrue(MeshAudience.j3(late, inBundle) && !MeshAudience.j4(late, inBundle),
                Component.literal("a mesh in his join packs is J3 for him, and not J4"));
        helper.assertTrue(!MeshAudience.j3(late, madeLater) && MeshAudience.j4(late, madeLater),
                Component.literal("a mesh made after he joined is J4 for him"));
        helper.assertTrue(MeshAudience.packOf(early).isEmpty() && MeshAudience.j4(early, inBundle),
                Component.literal("a player who joined before the bundle was published is shown it as J4: "
                        + MeshAudience.packOf(early)));
        helper.assertTrue(MeshAudience.allowed(late, Set.of("j3", "j3m:" + inBundle))
                        && !MeshAudience.allowed(late, Set.of("j4", "j4m:" + inBundle))
                        && !MeshAudience.allowed(early, Set.of("j3", "j3m:" + inBundle))
                        && MeshAudience.allowed(early, Set.of("j4", "j4m:" + inBundle)),
                Component.literal("each is sent only his form's parts"));
        MeshAudience.onJoin(new PlayerEvent.PlayerLoggedInEvent(early));
        helper.assertTrue(MeshAudience.j3(early, inBundle),
                Component.literal("joining again, the first player is shown it as J3: " + MeshAudience.packOf(early)));
        helper.succeed();
    }

    /**
     * A mesh creature's J3 displays, J4 frames and held items are rebuilt whenever its mesh is attached, so any that
     * come back from a save are stale (a frozen second creature) and are dropped as they load. The controls:
     * another entity from the same save loads, and the same tagged display spawned fresh (not from a save) stays.
     */
    @GameTest(template = "empty_test", batch = "meshdraw", timeoutTicks = 100)
    public static void aMeshCreaturesPartsFromASaveAreDropped(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Vec3 at = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        String mesh = "gtms_" + TestIds.id("save");
        Display.ItemDisplay j3 = display(level, at, "j3", "j3m:" + mesh);
        Display.ItemDisplay hand = display(level, at, "rig_hand");
        ItemFrame j4 = new ItemFrame(level, BlockPos.containing(at), Direction.UP);
        j4.addTag("j4");
        j4.addTag("j4m:" + mesh);
        Display.ItemDisplay other = display(level, at, "gt_meshdraw_other");
        Display.ItemDisplay fresh = display(level, at, "j3", "j3m:" + mesh);
        List<Entity> all = List.of(j3, hand, j4, other, fresh);
        MockPlayerNetwork.afterTest(helper, () -> all.forEach(Entity::discard));

        level.addLegacyChunkEntities(Stream.of(j3, hand, j4, other));   // as a chunk's entities load from its save
        level.addFreshEntity(fresh);

        for (Entity e : List.of(j3, hand, j4)) {
            helper.assertTrue(level.getEntity(e.getUUID()) == null,
                    Component.literal("a mesh part from a save is dropped as it loads: " + e.getTags()));
        }
        helper.assertTrue(level.getEntity(other.getUUID()) == other,
                Component.literal("the control: another entity from the same save loads"));
        helper.assertTrue(level.getEntity(fresh.getUUID()) == fresh,
                Component.literal("the control: a mesh part spawned now (not from a save) stays"));
        helper.succeed();
    }

    private static Display.ItemDisplay display(ServerLevel level, Vec3 at, String... tags) {
        Display.ItemDisplay d = EntityType.ITEM_DISPLAY.create(level, EntitySpawnReason.COMMAND);
        d.snapTo(at.x, at.y, at.z, 0f, 0f);
        for (String t : tags) {
            d.addTag(t);
        }
        return d;
    }
}
