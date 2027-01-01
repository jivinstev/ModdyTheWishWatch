package com.moddingfromamod.wish.reveal;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.JsonParser;
import com.mojang.math.Transformation;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.mixin.DisplayPoseInvoker;
import com.moddingfromamod.runtime.CreatureFiles;
import com.moddingfromamod.runtime.CreatureSculpt;
import com.moddingfromamod.species.Species;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.vanilla.CarrierPool;
import com.moddingfromamod.vanilla.DisplayRig;
import com.moddingfromamod.vanilla.RigFit;
import com.moddingfromamod.vanilla.RigFitGameTest;
import com.moddingfromamod.vanilla.RigReloadGameTest;
import com.moddingfromamod.vanilla.StandInSculpt;
import com.moddingfromamod.vanilla.VanillaRigAnimator;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Gate B for a Moddy creature built from its own parts</b> ({@link RigAssembly}, inside the creature handoff
 * {@link Handoffs.Assemble}). A small, a medium and a giant sculpt each: every one of the rig's own displays is taken
 * over (no display is added but the pillar's shards), hidden through the commit, flown round the spot, locked back on
 * one by one (bottom first, each on its own tick), and at the finish every part stands exactly where it stood, its transform untouched, and the
 * rig is driven again. A giant's parts circle high and fall in. A cut mid-orbit puts every part back at once; the
 * carrier leaving the world mid-orbit (a chunk unloading) lets the rig go and moves nothing.
 *
 * <p>The handoff is stepped by hand, so the beats are exact; the rigs stand far from every plot, on chunks forced loaded,
 * because a neighbouring plot's {@code succeed} discards every non-player entity in it.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class RigAssemblyGameTest {

    private static final String BATCH = "rigAssembly";

    private RigAssemblyGameTest() {
    }

    /** A creature with a real sculpt, and a rig of it at {@code base}, driven like a live one. */
    private static DisplayRig rigAt(GameTestHelper helper, String id, BlockPos base, double scale) {
        ServerLevel level = helper.getLevel();
        List<CreatureSculpt.Part> parts = RigFitGameTest.whale();
        try {
            CreatureFiles.write(id, parts, RigReloadGameTest.spec(parts));
        } catch (Exception e) {
            throw new IllegalStateException("could not write the sculpt: " + e, e);
        }
        Species sp = com.moddingfromamod.testing.SpeciesForTest.putSaved(helper, Species.fromJson(JsonParser.parseString(
                "{\"id\":\"" + id + "\",\"name\":\"Test Whale\",\"modelKey\":\"" + id + "\",\"health\":40,"
                        + "\"speed\":0.0,\"scale\":" + scale + "}").getAsJsonObject()));
        List<CreatureSculpt.Part> saved = StandInSculpt.manifest(sp,
                com.moddingfromamod.runtime.ModelRepository.sculptedParts(id));
        DisplayRig rig = DisplayRig.spawn(level, Vec3.atBottomCenterOf(base), 0f, saved, sp.scale(), id,
                CarrierPool.movementOf(sp, saved));
        VanillaRigAnimator.drive(rig, RigFit.intoRigSpace(saved), java.util.Map.of());
        MockPlayerNetwork.afterTest(helper, () -> {
            for (Entity d : rig.displays()) {
                d.discard();
            }
            rig.base().discard();
        });
        return rig;
    }

    /** A site far from every plot, its chunk forced loaded until the test ends. */
    private static BlockPos site(GameTestHelper helper, int dx, int dz) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(4, 1, 4)).offset(dx, 0, dz);
        ChunkPos chunk = new ChunkPos(base);
        level.setChunkForced(chunk.x, chunk.z, true);
        MockPlayerNetwork.afterTest(helper, () -> level.setChunkForced(chunk.x, chunk.z, false));
        return base;
    }

    /** Where a display stands, its yaw, and its transform. */
    private record Pose(double x, double y, double z, float yaw, Transformation t) {
        static Pose of(Display d) {
            return new Pose(d.getX(), d.getY(), d.getZ(), d.getYRot(),
                    DisplayPoseInvoker.moddingfromamod$createTransformation(d.getEntityData()));
        }

        boolean at(Display d) {
            return Math.abs(d.getX() - x) < 1e-6 && Math.abs(d.getY() - y) < 1e-6 && Math.abs(d.getZ() - z) < 1e-6
                    && Math.abs(d.getYRot() - yaw) < 1e-3;
        }
    }

    private static Map<Display, Pose> poses(DisplayRig rig) {
        Map<Display, Pose> m = new HashMap<>();
        for (Entity e : rig.displays()) {
            if (e instanceof Display d && !(d instanceof Display.TextDisplay)) {
                m.put(d, Pose.of(d));
            }
        }
        return m;
    }

    private static Handoffs.Assemble handoff(ServerLevel level, BlockPos base, UUID wish) {
        Handoffs.Assemble a = new Handoffs.Assemble(level, Fx.wishTag(wish), PillarPalette.CYAN,
                new double[]{base.getX() + 0.5, base.getY(), base.getZ() + 0.5}, null);
        a.wishId = wish;
        return a;
    }

    /** Build one creature end to end and check every beat of it. */
    private static void buildsFromItsOwnParts(GameTestHelper helper, String id, BlockPos base, double scale,
                                              boolean expectGiant) {
        ServerLevel level = helper.getLevel();
        UUID wish = UUID.randomUUID();
        DisplayRig[] rig = new DisplayRig[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(level.isPositionEntityTicking(base),
                        Component.literal("the forced chunk is not ticking entities yet")))
                .thenExecuteAfter(3, () -> rig[0] = rigAt(helper, id, base, scale))
                .thenExecuteAfter(3, () -> {
                    Mob carrier = rig[0].base();
                    boolean hadNoAi = carrier.isNoAi();
                    Map<Display, Pose> home = poses(rig[0]);
                    int n = home.size();
                    helper.assertTrue(n > 0, Component.literal("the rig has no parts"));
                    int budgetBefore = FxBudget.SHARED.displays();
                    Handoffs.Assemble a = handoff(level, base, wish);
                    MockPlayerNetwork.afterTest(helper, a::end);
                    int peakTagged = 0;
                    Map<Integer, Integer> lockedAt = new HashMap<>();
                    List<Display> lockedSoFar = new ArrayList<>();
                    double highest = -1e9;
                    int lockAge = -1;
                    boolean giant = false;
                    double extent = 0;
                    for (int age = 0; age < 400; age++) {
                        boolean over = a.step(age);
                        if (age == 0) {
                            helper.assertTrue(a.rigs().parts() == n, Component.literal("the handoff took "
                                    + a.rigs().parts() + " of the rig's " + n + " parts"));
                            helper.assertTrue(VanillaRigAnimator.held(carrier.getUUID()) && carrier.isNoAi(),
                                    Component.literal("the rig was not held still while it is built"));
                            lockAge = a.lockAge();
                            giant = a.rigs().built.get(0).giant;
                            extent = a.rigs().built.get(0).extent;
                        }
                        peakTagged = Math.max(peakTagged, Fx.count(level, Fx.wishTag(wish)));
                        int k = age - PillarLook.COMMIT_TICKS + 1;
                        for (var e : home.entrySet()) {
                            Display d = e.getKey();
                            Pose p = e.getValue();
                            if (age < PillarLook.COMMIT_TICKS) {
                                helper.assertTrue(d.getY() > p.y() + RigAssembly.AWAY - 1, Component.literal(
                                        "a part stood in view during the commit at age " + age));
                            } else if (k >= 1 && k <= AssemblyPlan.orbitTicks(n)) {
                                highest = Math.max(highest, d.getY() - p.y());
                                if (p.at(d) && !lockedSoFar.contains(d)) {
                                    lockedSoFar.add(d);
                                    lockedAt.merge(k, 1, Integer::sum);
                                }
                            }
                        }
                        if (k == 1) {
                            int away = 0;
                            for (var e : home.entrySet()) {
                                if (!e.getValue().at(e.getKey())) {
                                    away++;
                                }
                            }
                            helper.assertTrue(away == n, Component.literal("only " + away + " of " + n
                                    + " parts left their places to orbit"));
                        }
                        if (over) {
                            break;
                        }
                    }
                    // the lock: one part at a time, the giant's falling in from above
                    helper.assertTrue(lockedAt.size() == n && lockedAt.values().stream().allMatch(c -> c == 1),
                            Component.literal("the " + n + " parts did not lock one at a time: " + lockedAt));
                    helper.assertTrue(lockedSoFar.size() == n, Component.literal("only " + lockedSoFar.size()
                            + " of " + n + " parts locked on"));
                    helper.assertTrue(giant == expectGiant, Component.literal("a creature "
                            + extent + " blocks across was " + (giant ? "" : "not ") + "built as a giant"));
                    if (giant) {
                        helper.assertTrue(highest > 4, Component.literal("a giant's parts did not come in from above: "
                                + "highest " + highest));
                    } else {
                        helper.assertTrue(highest < 4, Component.literal("a creature (not a giant): its parts flew "
                                + highest + " above it"));
                    }
                    helper.assertTrue(lockAge == PillarLook.COMMIT_TICKS + AssemblyPlan.done(n),
                            Component.literal("a rig's handoff locked at " + lockAge));
                    // the finish: every part as it stood, the rig driven again, nothing left
                    for (var e : home.entrySet()) {
                        Display d = e.getKey();
                        helper.assertTrue(!d.isRemoved() && e.getValue().at(d), Component.literal(
                                "a part is not back where it stood"));
                        helper.assertTrue(e.getValue().t().equals(
                                        DisplayPoseInvoker.moddingfromamod$createTransformation(d.getEntityData())),
                                Component.literal("a part's own shape (its transform) was changed"));
                    }
                    helper.assertTrue(!VanillaRigAnimator.held(carrier.getUUID()) && carrier.isNoAi() == hadNoAi
                                    && VanillaRigAnimator.isDriving(carrier),
                            Component.literal("the creature did not come to life after it was built"));
                    helper.assertTrue(peakTagged <= PillarLook.SHARDS + 2, Component.literal(
                            "the handoff spawned " + peakTagged + " displays: a creature's parts are its own"));
                    helper.assertTrue(Fx.count(level, Fx.wishTag(wish)) == 0,
                            Component.literal("the handoff left displays"));
                    helper.assertTrue(FxBudget.SHARED.displays() <= budgetBefore,
                            Component.literal("the handoff kept part of the display budget"));
                })
                .thenSucceed();
    }

    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 400)
    public static void aSmallSculptIsBuiltFromItsOwnParts(GameTestHelper helper) {
        buildsFromItsOwnParts(helper, "gt_assemble_small", site(helper, 6656, 2304), 0.15, false);
    }

    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 400)
    public static void aMediumSculptIsBuiltFromItsOwnParts(GameTestHelper helper) {
        buildsFromItsOwnParts(helper, "gt_assemble_medium", site(helper, 6912, 2304), 0.5, false);
    }

    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 400)
    public static void aGiantSculptsPartsFallInFromAbove(GameTestHelper helper) {
        buildsFromItsOwnParts(helper, "gt_assemble_giant", site(helper, 7168, 2304), 4.0, true);
    }

    /** Cut mid-orbit (a cancel, a stop): every part back at once. The carrier unloading mid-orbit: let go, nothing moved. */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 400)
    public static void aCutOrAnUnloadMidOrbitPutsEveryPartBack(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos one = site(helper, 7424, 2304);
        BlockPos two = site(helper, 7680, 2304);
        DisplayRig[] rig = new DisplayRig[2];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(level.isPositionEntityTicking(one)
                        && level.isPositionEntityTicking(two), Component.literal("the forced chunks are not ticking yet")))
                .thenExecuteAfter(3, () -> {
                    rig[0] = rigAt(helper, "gt_assemble_cut", one, 1.0);
                    rig[1] = rigAt(helper, "gt_assemble_unload", two, 1.0);
                })
                .thenExecuteAfter(3, () -> {
                    // a cut
                    Map<Display, Pose> home = poses(rig[0]);
                    UUID wish = UUID.randomUUID();
                    Handoffs.Assemble a = handoff(level, one, wish);
                    MockPlayerNetwork.afterTest(helper, a::end);
                    for (int age = 0; age < PillarLook.COMMIT_TICKS + 20; age++) {
                        a.step(age);
                    }
                    helper.assertTrue(RigAssembly.building(rig[0].base().getUUID()),
                            Component.literal("the rig is not being built mid-orbit"));
                    a.end();
                    for (var e : home.entrySet()) {
                        helper.assertTrue(e.getValue().at(e.getKey()), Component.literal("a cut left a part in the air"));
                    }
                    helper.assertTrue(!VanillaRigAnimator.held(rig[0].base().getUUID())
                                    && !RigAssembly.building(rig[0].base().getUUID()),
                            Component.literal("a cut left the rig held"));
                    helper.assertTrue(Fx.count(level, Fx.wishTag(wish)) == 0, Component.literal("a cut left displays"));

                    // the carrier leaves the world mid-orbit (its chunk unloads)
                    Map<Display, Pose> home2 = poses(rig[1]);
                    UUID wish2 = UUID.randomUUID();
                    Handoffs.Assemble b = handoff(level, two, wish2);
                    MockPlayerNetwork.afterTest(helper, b::end);
                    for (int age = 0; age < PillarLook.COMMIT_TICKS + 20; age++) {
                        b.step(age);
                    }
                    Mob carrier = rig[1].base();
                    Map<Display, Pose> midFlight = new HashMap<>();
                    for (Display d : home2.keySet()) {
                        midFlight.put(d, Pose.of(d));
                    }
                    carrier.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                    // an unload only lets the rig go: no entity is moved while its chunk is being unloaded (that
                    // crashed a Gate B run); the rig's driver puts the parts back on the carrier when it loads again
                    for (var e : midFlight.entrySet()) {
                        helper.assertTrue(!e.getKey().isRemoved() && e.getValue().at(e.getKey()),
                                Component.literal("a part was moved or removed while its creature unloaded"));
                    }
                    helper.assertTrue(!VanillaRigAnimator.held(carrier.getUUID()) && !RigAssembly.building(carrier.getUUID()),
                            Component.literal("an unloaded creature was left held"));
                    // the rest of that handoff plays on with no creature, and ends clean
                    for (int age = PillarLook.COMMIT_TICKS + 20; age < 400; age++) {
                        if (b.step(age)) {
                            b.end();
                            break;
                        }
                    }
                    helper.assertTrue(Fx.count(level, Fx.wishTag(wish2)) == 0,
                            Component.literal("the handoff of an unloaded creature left displays"));
                })
                .thenSucceed();
    }

    /**
     * A creature that stands up under a standing evolved pillar is out of sight from the very next tick, before its
     * handoff starts (filmed: for one tick the whole rock golem stood there, then vanished into its parts), and the
     * handoff then builds it from where it really stood.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 400)
    public static void aCreatureThatStandsUpUnderAPillarIsUnseenUntilItsHandoff(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = site(helper, 7936, 2304);
        UUID wish = UUID.randomUUID(), owner = UUID.randomUUID();
        DisplayRig[] rig = new DisplayRig[1];
        Map<Display, Pose>[] home = new Map[1];
        MockPlayerNetwork.afterTest(helper, () -> {
            WishOrbs.drop(wish);
            Reveals.cut(wish);
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(level.isPositionEntityTicking(base),
                        Component.literal("the forced chunk is not ticking entities yet")))
                .thenExecute(() -> {
                    if (!PillarLook.evolved()) {
                        return;
                    }
                    WishOrbs.pinServed(level, wish, base.getX() + 0.5, base.getY(), base.getZ() + 0.5, 3, 1f,
                            PillarPalette.PLAYERS.get(1), false, owner);
                    WishOrbs.tick(level.getServer(), List.of(), level.getServer().getTickCount() + 20_000L);
                })
                .thenExecuteAfter(2, () -> {
                    if (!PillarLook.evolved()) {
                        return;
                    }
                    rig[0] = rigAt(helper, "gt_assemble_waits", base, 0.5);
                    home[0] = poses(rig[0]);
                })
                .thenExecuteAfter(2, () -> {
                    if (!PillarLook.evolved()) {
                        return;
                    }
                    Mob carrier = rig[0].base();
                    helper.assertTrue(RigAssembly.waiting(carrier.getUUID()), Component.literal(
                            "a creature that stood up under a pillar was not taken out of sight"));
                    for (var e : home[0].entrySet()) {
                        helper.assertTrue(e.getKey().getY() > e.getValue().y() + RigAssembly.AWAY - 1,
                                Component.literal("a part of a creature waiting for its handoff is in view"));
                    }
                    Handoffs.Assemble a = handoff(level, base, wish);
                    MockPlayerNetwork.afterTest(helper, a::end);
                    for (int age = 0; age < 400; age++) {
                        if (age == 0) {
                            a.step(age);
                            helper.assertTrue(a.rigs().parts() == home[0].size() && !RigAssembly.waiting(carrier.getUUID()),
                                    Component.literal("the handoff did not take the waiting creature"));
                            continue;
                        }
                        if (a.step(age)) {
                            break;
                        }
                    }
                    for (var e : home[0].entrySet()) {
                        helper.assertTrue(e.getValue().at(e.getKey()), Component.literal(
                                "a part of the waiting creature was not built back where it stood"));
                    }
                    helper.assertTrue(!VanillaRigAnimator.held(carrier.getUUID()),
                            Component.literal("the creature was left held after its handoff"));
                })
                .thenSucceed();
    }

    /**
     * A cue asked for in the tick its creature stands up (a wish that makes it a pet at once) waits for the arrival,
     * though the arrival only begins on the next tick: it once played at once, and the creature came to him with hearts
     * while its parts were still flying in. Two controls: with no pillar near there is no arrival to wait for, and a
     * pillar gone before the next tick means the arrival never comes; both still play their cue.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 400)
    public static void aCueAskedForAsTheCreatureStandsUpWaitsForItsArrival(GameTestHelper helper) {
        if (!PillarLook.evolved()) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos[] at = {site(helper, 8192, 2304), site(helper, 8448, 2304), site(helper, 8704, 2304)};
        UUID wish = UUID.randomUUID(), gone = UUID.randomUUID();
        DisplayRig[] rig = new DisplayRig[3];
        int[] played = new int[3];
        MockPlayerNetwork.afterTest(helper, () -> {
            for (UUID w : List.of(wish, gone)) {
                WishOrbs.drop(w);
                Reveals.cut(w);
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> {
                    for (BlockPos p : at) {
                        helper.assertTrue(level.isPositionEntityTicking(p),
                                Component.literal("the forced chunks are not ticking entities yet"));
                    }
                })
                .thenExecute(() -> {
                    pillar(level, wish, at[0]);
                    pillar(level, gone, at[1]);
                })
                .thenExecuteAfter(2, () -> {
                    for (int i = 0; i < 3; i++) {
                        int n = i;
                        rig[i] = rigAt(helper, "gt_assemble_cue" + i, at[i], 0.5);
                        ArrivalCues.after(rig[i].base(), c -> played[n]++);
                    }
                    helper.assertTrue(played[0] == 0, Component.literal(
                            "the cue played as the creature stood up, before its arrival"));
                    helper.assertTrue(played[1] == 0, Component.literal(
                            "control: the second creature was not waiting for its arrival"));
                    helper.assertTrue(played[2] == 1, Component.literal(
                            "a creature with no pillar near kept its cue waiting for an arrival it does not have"));
                    WishOrbs.drop(gone);
                })
                .thenExecuteAfter(2, () -> {
                    helper.assertTrue(played[1] == 1, Component.literal("the arrival never came, and the cue played "
                            + played[1] + " times"));
                    Mob carrier = rig[0].base();
                    helper.assertTrue(RigAssembly.waiting(carrier.getUUID()),
                            Component.literal("the creature was not taken out of sight for its arrival"));
                    Handoffs.Assemble a = handoff(level, at[0], wish);
                    MockPlayerNetwork.afterTest(helper, a::end);
                    for (int age = 0; age < 400; age++) {
                        boolean over = a.step(age);
                        helper.assertTrue(played[0] == 0 || !RigAssembly.building(carrier.getUUID()),
                                Component.literal("the cue played while the creature was being built, at age " + age));
                        if (over) {
                            break;
                        }
                    }
                    helper.assertTrue(played[0] == 1, Component.literal("after the arrival the cue played " + played[0]
                            + " times"));
                })
                .thenSucceed();
    }

    /** A wish's evolved pillar standing at {@code base}. */
    private static void pillar(ServerLevel level, UUID wish, BlockPos base) {
        WishOrbs.pinServed(level, wish, base.getX() + 0.5, base.getY(), base.getZ() + 0.5, 3, 1f,
                PillarPalette.PLAYERS.get(1), false, UUID.randomUUID());
        WishOrbs.tick(level.getServer(), List.of(), level.getServer().getTickCount() + 20_000L);
    }
}
