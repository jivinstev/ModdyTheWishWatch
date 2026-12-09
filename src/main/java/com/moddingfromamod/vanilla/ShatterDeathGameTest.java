package com.moddingfromamod.vanilla;

import java.util.List;
import java.util.UUID;

import com.google.gson.JsonParser;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.runtime.CreatureFiles;
import com.moddingfromamod.runtime.CreatureSculpt;
import com.moddingfromamod.species.Species;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.wish.reveal.Fx;
import com.moddingfromamod.wish.reveal.ShatterDeath;
import com.moddingfromamod.wish.reveal.ShatterPlan;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Gate B for the shatter death</b> ({@link ShatterDeath}): a wished creature built from parts falls apart into them
 * when it dies, whatever killed it. A damage source that is no player (the Wither Storm's tractor beam kills with
 * {@code hurt(…, Float.MAX_VALUE)}) shatters it; so does a death followed at once by a mod removing the body. A creature
 * taken away without dying plays nothing. Every part is gone after; nothing of the creature's own rig is left; a
 * shatter cut short (the server stopping) leaves nothing; and with the kill switch off the rig is reaped as before.
 *
 * <p>Counts are of this test's own carrier (by its id) and its own shatter's tag. The rigs stand far from every plot,
 * on chunks forced loaded, because a neighbouring plot's {@code succeed} discards every non-player entity in it.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class ShatterDeathGameTest {

    private static final String BATCH = "shatterDeath";

    private ShatterDeathGameTest() {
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
                "{\"id\":\"" + id + "\",\"modelKey\":\"" + id + "\",\"health\":40,"
                        + "\"speed\":0.0,\"scale\":" + scale + "}").getAsJsonObject()));
        List<CreatureSculpt.Part> saved = StandInSculpt.manifest(sp,
                com.moddingfromamod.runtime.ModelRepository.sculptedParts(id));
        DisplayRig rig = DisplayRig.spawn(level, Vec3.atBottomCenterOf(base), 0f, saved, sp.scale(), id,
                CarrierPool.movementOf(sp, saved));
        rig.base().setNoAi(true);
        VanillaRigAnimator.drive(rig, RigFit.intoRigSpace(saved), java.util.Map.of());
        return rig;
    }

    /** A site far from every plot, its chunk forced loaded until the test ends. */
    private static BlockPos site(GameTestHelper helper, int dx, int dz) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(4, 1, 4)).offset(dx, 0, dz);
        ChunkPos chunk = new ChunkPos(base);
        level.setChunkForced(chunk.x, chunk.z, true);
        com.moddingfromamod.testing.MockPlayerNetwork.afterTest(helper,
                () -> level.setChunkForced(chunk.x, chunk.z, false));
        return base;
    }

    /** A damage source no player is behind, at the most it can deal: what another mod's beam does. */
    private static void killByAMod(ServerLevel level, Entity carrier) {
        ((net.minecraft.world.entity.LivingEntity) carrier).hurtServer(level, level.damageSources().magic(),
                Float.MAX_VALUE);
    }

    private static int owned(ServerLevel level, UUID carrier) {
        return RigReloadGameTest.owned(level, carrier, false).size();
    }

    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 800)
    public static void aKillByAModsDamageShattersItIntoItsPartsAndTheyGo(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = site(helper, 5376, 2048);
        String id = "gt_shatter_mod";
        Entity[] carrier = new Entity[1];
        int[] had = new int[1];
        ShatterDeath.Shatter[] s = new ShatterDeath.Shatter[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(level.isPositionEntityTicking(base),
                        Component.literal("the forced chunk is not ticking entities yet")))
                .thenExecuteAfter(5, () -> {
                    DisplayRig rig = rigAt(helper, id, base, 1.0);
                    carrier[0] = rig.base();
                    had[0] = rig.displays().size();
                    helper.assertTrue(had[0] > 0, Component.literal("the rig has no parts to lose"));
                })
                .thenExecuteAfter(5, () -> killByAMod(level, carrier[0]))
                .thenWaitUntil(() -> {
                    s[0] = ShatterDeath.lastFor(carrier[0].getUUID());
                    helper.assertTrue(s[0] != null, Component.literal("no shatter yet (removed="
                            + carrier[0].isRemoved() + ", reason " + carrier[0].getRemovalReason() + ")"));
                })
                .thenExecute(() -> {
                    helper.assertTrue(carrier[0].getRemovalReason() == Entity.RemovalReason.KILLED,
                            Component.literal("the creature did not die normally: " + carrier[0].getRemovalReason()));
                    int flying = Fx.count(level, s[0].tag());
                    helper.assertTrue(s[0].parts() > 0 && flying == s[0].parts(),
                            Component.literal("its parts did not fly: " + s[0].parts() + " taken, " + flying + " alive, of "
                                    + had[0]));
                    helper.assertTrue(s[0].parts() <= ShatterPlan.keep(s[0].tier(), had[0]),
                            Component.literal("more parts flew than its size allows: " + s[0].parts()));
                    helper.assertTrue(owned(level, carrier[0].getUUID()) == 0,
                            Component.literal(owned(level, carrier[0].getUUID()) + " of the rig's own parts are still standing"));
                })
                .thenWaitUntil(() -> {
                    double far = 0;
                    for (Entity e : level.getEntities().getAll()) {
                        if (e.getTags().contains(s[0].tag())) {
                            far = Math.max(far, Math.hypot(e.getX() - carrier[0].getX(), e.getZ() - carrier[0].getZ()));
                        }
                    }
                    helper.assertTrue(far >= 0.5 || s[0].done(), Component.literal("no part has scattered yet: " + far));
                })
                .thenWaitUntil(() -> helper.assertTrue(s[0].done() && Fx.count(level, s[0].tag()) == 0,
                        Component.literal("parts outlived the shatter: " + Fx.count(level, s[0].tag()))))
                .thenSucceed();
    }

    /** A mod that kills and then removes the body at once (DISCARDED, not KILLED): it still falls apart. */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 800)
    public static void aDeathThenAnAtOnceRemovalStillShatters(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = site(helper, 5632, 2048);
        String id = "gt_shatter_discard";
        Entity[] carrier = new Entity[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(level.isPositionEntityTicking(base),
                        Component.literal("the forced chunk is not ticking entities yet")))
                .thenExecuteAfter(5, () -> carrier[0] = rigAt(helper, id, base, 1.0).base())
                .thenExecuteAfter(5, () -> {
                    killByAMod(level, carrier[0]);
                    carrier[0].discard();
                })
                .thenExecute(() -> {
                    ShatterDeath.Shatter s = ShatterDeath.lastFor(carrier[0].getUUID());
                    helper.assertTrue(s != null && s.parts() > 0,
                            Component.literal("a death then a discard did not shatter"));
                    helper.assertTrue(owned(level, carrier[0].getUUID()) == 0,
                            Component.literal("the rig's own parts are still standing"));
                })
                .thenWaitUntil(() -> {
                    ShatterDeath.Shatter s = ShatterDeath.lastFor(carrier[0].getUUID());
                    helper.assertTrue(s.done() && Fx.count(level, s.tag()) == 0,
                            Component.literal("parts outlived the shatter"));
                })
                .thenSucceed();
    }

    /** Taken away without dying (despawned, unwished): no shatter, and the rig is reaped as before. */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 600)
    public static void aCreatureTakenAwayWithoutDyingPlaysNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = site(helper, 5888, 2048);
        String id = "gt_shatter_gone";
        Entity[] carrier = new Entity[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(level.isPositionEntityTicking(base),
                        Component.literal("the forced chunk is not ticking entities yet")))
                .thenExecuteAfter(5, () -> carrier[0] = rigAt(helper, id, base, 1.0).base())
                .thenExecuteAfter(5, () -> carrier[0].discard())
                .thenExecuteAfter(3, () -> {
                    helper.assertTrue(ShatterDeath.lastFor(carrier[0].getUUID()) == null,
                            Component.literal("a creature that did not die fell apart"));
                    helper.assertTrue(owned(level, carrier[0].getUUID()) == 0,
                            Component.literal("its parts were not reaped"));
                })
                .thenSucceed();
    }

    /** Tiny and giant both fall apart by their size (a tiny one into a few parts), and both clean up. */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 1000)
    public static void tinyAndGiantFallApartByTheirSize(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos small = site(helper, 6144, 2048);
        BlockPos big = site(helper, 6400, 2048);
        Entity[] carrier = new Entity[2];
        int[] had = new int[2];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(level.isPositionEntityTicking(small)
                        && level.isPositionEntityTicking(big), Component.literal("the forced chunks are not ticking yet")))
                .thenExecuteAfter(5, () -> {
                    DisplayRig a = rigAt(helper, "gt_shatter_tiny", small, 0.15);
                    DisplayRig b = rigAt(helper, "gt_shatter_giant", big, 4.0);
                    carrier[0] = a.base();
                    carrier[1] = b.base();
                    had[0] = a.displays().size();
                    had[1] = b.displays().size();
                })
                .thenExecuteAfter(5, () -> {
                    killByAMod(level, carrier[0]);
                    killByAMod(level, carrier[1]);
                })
                .thenWaitUntil(() -> helper.assertTrue(ShatterDeath.lastFor(carrier[0].getUUID()) != null
                                && ShatterDeath.lastFor(carrier[1].getUUID()) != null,
                        Component.literal("both have not shattered yet")))
                .thenExecute(() -> {
                    ShatterDeath.Shatter a = ShatterDeath.lastFor(carrier[0].getUUID());
                    ShatterDeath.Shatter b = ShatterDeath.lastFor(carrier[1].getUUID());
                    helper.assertTrue(a.tier().ordinal() < b.tier().ordinal(),
                            Component.literal("the small one is " + a.tier() + " and the big one " + b.tier()));
                    helper.assertTrue(b.tier() == ShatterPlan.Tier.GIANT,
                            Component.literal("a creature four times a whale's size is " + b.tier()));
                    helper.assertTrue(a.parts() <= ShatterPlan.keep(a.tier(), had[0]),
                            Component.literal("the small one threw " + a.parts() + " parts"));
                })
                .thenWaitUntil(() -> {
                    ShatterDeath.Shatter a = ShatterDeath.lastFor(carrier[0].getUUID());
                    ShatterDeath.Shatter b = ShatterDeath.lastFor(carrier[1].getUUID());
                    helper.assertTrue(a.done() && b.done() && Fx.count(level, a.tag()) == 0 && Fx.count(level, b.tag()) == 0,
                            Component.literal("parts outlived a shatter"));
                })
                .thenSucceed();
    }

    /** A shatter cut short (what the server stopping does) removes every part at once. */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 600)
    public static void aShatterCutShortLeavesNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = site(helper, 6656, 2048);
        Entity[] carrier = new Entity[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(level.isPositionEntityTicking(base),
                        Component.literal("the forced chunk is not ticking entities yet")))
                .thenExecuteAfter(5, () -> carrier[0] = rigAt(helper, "gt_shatter_stop", base, 1.0).base())
                .thenExecuteAfter(5, () -> killByAMod(level, carrier[0]))
                .thenWaitUntil(() -> helper.assertTrue(ShatterDeath.lastFor(carrier[0].getUUID()) != null,
                        Component.literal("no shatter yet")))
                .thenExecute(() -> {
                    ShatterDeath.Shatter s = ShatterDeath.lastFor(carrier[0].getUUID());
                    helper.assertTrue(Fx.count(level, s.tag()) > 0, Component.literal("premise: no part was flying"));
                    ShatterDeath.stopForTest(s);
                    helper.assertTrue(s.done() && Fx.count(level, s.tag()) == 0,
                            Component.literal(Fx.count(level, s.tag()) + " part(s) left after it was cut short"));
                })
                .thenSucceed();
    }

    /** The kill switch: off, a death reaps the rig at once, as before; nothing flies. Its own batch: the switch is shared. */
    @GameTest(template = "empty_test", batch = "shatterDeathOff", timeoutTicks = 600)
    public static void withTheSwitchOffTheRigIsReapedAsBefore(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = site(helper, 6912, 2048);
        Entity[] carrier = new Entity[1];
        ShatterDeath.onForTest(false);
        com.moddingfromamod.testing.MockPlayerNetwork.afterTest(helper, ShatterDeath::resetForTest);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(level.isPositionEntityTicking(base),
                        Component.literal("the forced chunk is not ticking entities yet")))
                .thenExecuteAfter(5, () -> carrier[0] = rigAt(helper, "gt_shatter_off", base, 1.0).base())
                .thenExecuteAfter(5, () -> killByAMod(level, carrier[0]))
                .thenWaitUntil(() -> helper.assertTrue(carrier[0].isRemoved(), Component.literal("not removed yet")))
                .thenExecute(() -> {
                    helper.assertTrue(ShatterDeath.lastFor(carrier[0].getUUID()) == null,
                            Component.literal("off: it shattered anyway"));
                    helper.assertTrue(owned(level, carrier[0].getUUID()) == 0,
                            Component.literal("off: the rig was not reaped as before"));
                })
                .thenSucceed();
    }
}
