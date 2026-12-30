package com.moddingfromamod.wish.reveal;

import java.util.List;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.mob.FightOrders;
import com.moddingfromamod.mob.FightsGameTest;
import com.moddingfromamod.testing.TestIds;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestCompat;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

/**
 * <b>Made and told to fight in the same wish: the arrival plays first, then the attack</b> (#445, the owner's locked
 * rule). "A wolf that attacks the pig": the wolf is hidden and inert while its arrival plays ({@link SummonWatch}), and
 * the fights orders that come every two seconds meanwhile are held. Only once it is shown does it go for its foe, with
 * the one angry cue then, never before.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class FightsAfterArrivalGameTest {

    /** How long the arrival is held in this test (ticks): three orders' worth. */
    static final int ARRIVAL = 130;

    private FightsAfterArrivalGameTest() {
    }

    @GameTest(template = "empty_test", timeoutTicks = 1600)
    public static void aWolfMadeToFightAttacksOnlyAfterItsArrival(GameTestHelper helper) {
        String tag = TestIds.id("gtfarrive");
        String foeTag = TestIds.id("gtfoe");
        Mob wolf = FightsGameTest.fighter(helper, EntityType.WOLF, tag, m -> { });
        LivingEntity pig = FightsGameTest.foe(helper, foeTag);
        SummonWatch.hide(wolf, helper.getLevel());   // what a wish's summon does while its arrival plays
        List<String> clock = FightsGameTest.clockLines(tag, ",tag=" + foeTag,
                FightsGameTest.acrossThePlot(helper, FightsGameTest.MATRIX_RANGE));
        FightsGameTest.run(helper, List.of("scoreboard objectives add mfam_fightt dummy"));
        int firstStamp = pig.getLastHurtByMobTimestamp();
        long[] tick = {0};
        helper.onEachTick(() -> {
            FightsGameTest.run(helper, clock);
            long now = ++tick[0];
            if (now <= ARRIVAL) {
                String early = FightsGameTest.aimedAt(wolf) == pig ? "it went for its foe"
                        : pig.getLastHurtByMob() == wolf && pig.getLastHurtByMobTimestamp() != firstStamp ? "it hit its foe"
                        : FightOrders.cued(wolf.getUUID()) ? "the angry cue played" : null;
                if (early != null) {
                    throw GameTestCompat.assertion("during its arrival (tick " + now + " of " + ARRIVAL + ") " + early);
                }
                if (now == ARRIVAL) {
                    helper.assertTrue(SummonWatch.hidden(wolf), Component.literal("the wolf was not hidden for its arrival"));
                    SummonWatch.show(wolf);   // the arrival ends
                }
            }
        });
        // after the arrival: the ordinary matrix watch (it goes for it, hits it, keeps going)
        FightsGameTest.watch(helper, wolf, pig, ARRIVAL);
    }

    /**
     * <b>The real path, as filmed</b> (a Builder pet that fights): a wolf-bodied Builder creature that follows him and
     * fights husks, made by the Builder's own make for a child of this test's. Its arrival plays (its parts fly in and
     * lock on), then its own arrival cue (it comes to him with hearts), and only when that cue is over does it charge:
     * the queued charge ({@link ArrivalCues#after}) starts it at once, toward a husk 14 blocks away. Never during the
     * arrival or the hearts.
     */
    @GameTest(template = "empty_test", batch = "fightsAfterHearts", timeoutTicks = CHARGE_TIMEOUT)
    public static void aBuilderPetThatFightsChargesRightAfterItsHearts(GameTestHelper helper) {
        chargesAfterHearts(helper, "gtfightpet", "pet", false, 0);
    }

    /**
     * As filmed: the Apprentice's "a wolf that fights zombies" is a FRIENDLY wolf-bodied creature (no "Follows you"),
     * and the foes walk about on their own, coming at him. It still charges right after its hearts.
     */
    @GameTest(template = "empty_test", batch = "fightsAfterHeartsFriendly", timeoutTicks = CHARGE_TIMEOUT)
    public static void aFriendlyBuilderCreatureChargesWalkingFoesRightAfterItsHearts(GameTestHelper helper) {
        chargesAfterHearts(helper, "gtfightfriend", "friendly", true, 1);
    }

    static void chargesAfterHearts(GameTestHelper helper, String kid, String temper, boolean foeWalks, int site) {
        if (!PillarLook.evolved() || !com.moddingfromamod.datapack.CbScriptCompiler.canBuildReadyMades()) {
            helper.succeed();
            return;
        }
        net.minecraft.server.level.ServerLevel level = helper.getLevel();
        com.moddingfromamod.testing.MockPlayerNetwork.clearStaleMocks(helper);
        // A PERMANENT CONTROL (TESTING.md rule 2): a stranger asked for no rise before his make. The skip is per player,
        // so his make keeps its rise, its pillar and its reveal; under the old global switch it lost them every run.
        WishCuesGameTest.RevealStart.stageStranger(helper, kid + "x");
        net.minecraft.server.level.ServerPlayer child = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, kid);
        // a stage of its own on a site of its own (TESTING.md rule 14): 14 blocks of open, flat ground from him to the
        // husk, in chunks kept ticking. Built over the plot it reached 17 blocks out, into chunks nobody ticked: the
        // husk never ticked once and the creature froze as it walked in, at a distance that moved with the plot.
        net.minecraft.core.BlockPos at = com.moddingfromamod.testing.TestPlots.FIGHTS_AFTER_ARRIVAL.spot(helper, site, 0,
                0, STAGE_CHUNKS);
        for (int dx = -17; dx <= 16; dx++) {
            for (int dz = -9; dz <= 9; dz++) {
                level.setBlockAndUpdate(at.offset(dx, -1, dz), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                for (int up = 0; up < 4; up++) {
                    level.setBlockAndUpdate(at.offset(dx, up, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                }
            }
        }
        child.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        child.setYRot(-90f);   // looking along the stage (+x): his creature arrives on it, the husk is behind him
        child.setXRot(20f);
        com.moddingfromamod.testing.MockPlayerNetwork.actingChildFor(helper, child);
        // the husk, 14 blocks off on his other side: where the creature is after it comes to him (cannot be hurt: only
        // who hit it is read)
        net.minecraft.core.BlockPos foeAt = at.offset(-14, 0, 0);
        Mob husk = EntityType.HUSK.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        husk.snapTo(foeAt.getX() + 0.5, foeAt.getY(), foeAt.getZ() + 0.5, 0f, 0f);
        husk.setNoAi(!foeWalks);
        husk.setPersistenceRequired();
        husk.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.RESISTANCE,
                -1, 4, false, false));
        husk.addTag(TestIds.id("gtfhusk"));
        level.addFreshEntity(husk);
        net.minecraft.world.phys.AABB near = new net.minecraft.world.phys.AABB(at).inflate(24);
        java.util.Set<java.util.UUID> before = new java.util.HashSet<>();
        for (Mob m : level.getEntitiesOfClass(Mob.class, near)) {
            before.add(m.getUUID());
        }
        Mob[] made = new Mob[1];
        com.moddingfromamod.testing.MockPlayerNetwork.afterTest(helper, () -> {
            husk.discard();
            for (int dx = -17; dx <= 16; dx++) {
                for (int dz = -9; dz <= 9; dz++) {
                    level.setBlockAndUpdate(at.offset(dx, -1, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                }
            }
            if (made[0] != null) {
                com.moddingfromamod.mob.PetBehaviours.cued(made[0], false);
                made[0].discard();
            }
        });
        String name = "Fang" + TestIds.id("").replaceAll("[^0-9a-zA-Z]", "");
        com.moddingfromamod.wishbuilder.BuilderSpec spec = com.moddingfromamod.wishbuilder.BuilderSpec.read(
                com.google.gson.JsonParser.parseString("{\"builder\":1,\"kind\":\"creature\",\"from\":"
                        + "\"preset:species/wolf\",\"temper\":\"" + temper + "\",\"name\":\"" + name + "\",\"powers\":[\""
                        + com.moddingfromamod.wishbuilder.BuilderFights.ABILITY + "\"],\"opts\":{\"fights\":"
                        + "\"mob:minecraft:husk\"}}").getAsJsonObject());
        java.util.concurrent.CompletableFuture<com.moddingfromamod.wishbuilder.BuilderMake.Result> result =
                new java.util.concurrent.CompletableFuture<>();
        net.minecraft.server.MinecraftServer server = level.getServer();
        server.execute(() -> com.moddingfromamod.wishbuilder.BuilderMake.runApprentice(server,
                com.moddingfromamod.wishbuilder.BuilderMake.Who.of(child), spec, null,
                com.moddingfromamod.wishbuilder.BuilderMake.protocolForTest(), false, false).whenComplete((r, err) -> {
                    if (err != null) {
                        result.completeExceptionally(err);
                    } else {
                        result.complete(r);
                    }
                }));
        WishCuesGameTest.RevealStart reveal = WishCuesGameTest.RevealStart.of(helper, child, result);
        // the evidence, on every tick: arrival, hearts (its own cue), the cue's end, and the first hit after
        long[] t = {0, -1, -1, -1, -1, -1};   // tick, -, hearts began, hearts over, first hit, going for it
        boolean[] arriving = new boolean[1];
        String[] early = {null};
        int stamp0 = husk.getLastHurtByMobTimestamp();
        helper.onEachTick(() -> {
            long now = ++t[0];
            if (now == PREMISE_TICKS && husk.tickCount == 0) {   // the premise, said at once (rule 8)
                throw GameTestCompat.assertion("the husk has not ticked in " + PREMISE_TICKS + " ticks: its chunk at "
                        + new net.minecraft.world.level.ChunkPos(husk.blockPosition()) + " is not ticking, so nothing "
                        + "there can move or be judged");
            }
            if (made[0] == null) {
                for (Mob m : level.getEntitiesOfClass(Mob.class, near, m -> !before.contains(m.getUUID())
                        && m != husk && m.tickCount < 60 && Fx.has(m, com.moddingfromamod.vanilla.DisplayRig.RIG_TAG))) {
                    made[0] = m;
                }
            }
            Mob m = made[0];
            reveal.tick(m, arriving[0] || m != null && ArrivalCues.arriving(m));
            if (m == null) {
                return;
            }
            boolean a = ArrivalCues.arriving(m);
            arriving[0] |= a;
            boolean cued = com.moddingfromamod.mob.PetBehaviours.cuedNow(m);
            if (cued && t[2] < 0) {
                t[2] = now;
            }
            if (t[2] >= 0 && !cued && t[3] < 0) {
                t[3] = now;
            }
            if (t[3] >= 0 && t[5] < 0 && husk.getUUID().equals(com.moddingfromamod.vanilla.RigInstincts.targetOf(m))) {
                t[5] = now;   // the charge: it is going for the husk
            }
            boolean hit = husk.getLastHurtByMob() == m && husk.getLastHurtByMobTimestamp() != stamp0;
            if (hit && t[4] < 0) {
                t[4] = now;
                if (t[3] < 0 && early[0] == null) {
                    early[0] = "it hit the husk before its hearts were over (tick " + now + ", hearts from " + t[2] + ")";
                }
            }
        });
        com.moddingfromamod.test.RealTime.succeedWhen(helper, () -> {
            if (reveal.failedFast()) {
                return;
            }
            helper.assertTrue(early[0] == null, Component.literal(String.valueOf(early[0])));
            helper.assertTrue(result.isDone() && !result.isCompletedExceptionally(), Component.literal("still making"));
            helper.assertTrue(result.join().outcome() == com.moddingfromamod.wishbuilder.BuilderMake.Outcome.MADE,
                    Component.literal("not made: " + result.join()));
            helper.assertTrue(made[0] != null, Component.literal("no creature appeared near him"));
            helper.assertTrue(arriving[0], Component.literal("it never had its arrival"));
            helper.assertTrue(t[2] >= 0, Component.literal("it never came to him with hearts"));
            helper.assertTrue(t[3] >= 0, Component.literal("its hearts never ended"));
            helper.assertTrue(t[4] >= 0, Component.literal("no hit on the husk yet; hearts over at tick " + t[3] + ", now "
                    + t[0] + ", " + String.format(java.util.Locale.ROOT, "%.1f", made[0].distanceTo(husk)) + " blocks off, at "
                    + made[0].blockPosition().toShortString() + ", husk at " + husk.blockPosition().toShortString()
                    + ", going for " + com.moddingfromamod.vanilla.RigInstincts.targetOf(made[0]) + " (husk "
                    + husk.getUUID() + "), fighter tag " + made[0].getTags().contains(com.moddingfromamod.mob.FightOrder.FIGHTER_TAG)
                    + ", cued " + com.moddingfromamod.mob.FightOrders.cued(made[0].getUUID()) + ", ahead of it "
                    + level.getBlockState(made[0].blockPosition().east()) + ", hearts now "
                    + com.moddingfromamod.mob.PetBehaviours.cuedNow(made[0]) + ", busy " + ArrivalCues.busy(made[0])
                    + ", no AI " + made[0].isNoAi() + ", effects " + made[0].getActiveEffects() + ", path done "
                    + made[0].getNavigation().isDone() + ", husk hurt by " + husk.getLastHurtByMob() + ", rig held "
                    + com.moddingfromamod.vanilla.VanillaRigAnimator.held(made[0].getUUID()) + ", driving "
                    + com.moddingfromamod.vanilla.VanillaRigAnimator.isDriving(made[0]) + ", speed "
                    + made[0].getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED)
                    + ", motion " + made[0].getDeltaMovement() + ", type " + made[0].getType()
                    + ", on ground " + made[0].onGround() + ", pet " + com.moddingfromamod.mob.PetBehaviours.of(made[0])
                    + ", husk alive " + husk.isAlive() + " removed " + husk.getRemovalReason() + " in level "
                    + (level.getEntity(husk.getUUID()) != null) + ", in reach " + made[0].getBoundingBox().inflate(
                    com.moddingfromamod.vanilla.RigInstinct.REACH, 0, com.moddingfromamod.vanilla.RigInstinct.REACH)
                    .intersects(husk.getBoundingBox()) + ", species " + speciesLine(made[0]) + ", chase "
                    + com.moddingfromamod.vanilla.RigInstincts.chaseState(made[0], level.getGameTime())
                    + ", difficulty " + level.getDifficulty() + ", creature " + made[0].getUUID() + " hurt by "
                    + (husk.getLastHurtByMob() == null ? null : husk.getLastHurtByMob().getUUID()) + " same object "
                    + (husk.getLastHurtByMob() == made[0]) + " at husk tick " + husk.getLastHurtByMobTimestamp()
                    + " (before " + stamp0 + ", husk now " + husk.tickCount + "), walking to "
                    + made[0].getNavigation().getTargetPos() + " path " + (made[0].getNavigation().getPath() == null
                    ? "none" : made[0].getNavigation().getPath().getEndNode() + " of " + made[0].getNavigation().getPath()
                    .getNodeCount()) + ", between " + between(level, made[0], husk)));
            helper.assertTrue(t[5] >= 0 && t[5] - t[3] <= GOES_TICKS, Component.literal("it went for the husk "
                    + (t[5] - t[3]) + " ticks after its hearts (at most " + GOES_TICKS + ")"));
            // one that stands is reached at a run; one that walks about on its own AI is reached when it is reached
            // (rule 9: an AI mob is not judged against a tight clock; 70 to 911 ticks measured). Either way the claim
            // is the charge right after the hearts (GOES_TICKS, above) and a hit before the test ends.
            if (!foeWalks) {
                helper.assertTrue(t[4] - t[3] <= CHARGE_TICKS, Component.literal("it took " + (t[4] - t[3])
                        + " ticks after its hearts to hit the husk 14 blocks off (at most " + CHARGE_TICKS + ")"));
            }
            System.out.println("FIGHTS-AFTER-HEARTS " + temper + (foeWalks ? " (it walks)" : "") + ": hearts " + t[2] + "->" + t[3] + ", first hit " + t[4]
                    + " (" + (t[4] - t[3]) + " ticks after the hearts; went for it " + (t[5] - t[3]) + " ticks after)");
        });
    }

    /** Every solid block (feet to head) and every other entity on the line from the creature to the husk. */
    private static String between(net.minecraft.server.level.ServerLevel level, Mob m, Mob husk) {
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        net.minecraft.world.phys.Vec3 a = m.position();
        net.minecraft.world.phys.Vec3 b = husk.position();
        for (int i = 0; i <= 40; i++) {
            net.minecraft.world.phys.Vec3 p = a.lerp(b, i / 40.0);
            for (int up = -1; up <= 2; up++) {
                net.minecraft.core.BlockPos bp = net.minecraft.core.BlockPos.containing(p.x, p.y + up, p.z);
                var st = level.getBlockState(bp);
                if (up >= 0 ? !st.getCollisionShape(level, bp).isEmpty() : st.isAir()) {
                    seen.add((up < 0 ? "hole " : "") + st.getBlock() + "@" + bp.toShortString());
                }
            }
        }
        for (var e : level.getEntities(m, m.getBoundingBox().minmax(husk.getBoundingBox()).inflate(1))) {
            if (e != husk) {
                seen.add(e.getType().toShortString() + (e.getTags().isEmpty() ? "" : e.getTags().toString()) + "@"
                        + e.blockPosition().toShortString());
            }
        }
        return seen.size() > 30 ? new java.util.ArrayList<>(seen).subList(0, 30) + "…" : seen.toString();
    }

    private static String speciesLine(Mob m) {
        var sp = com.moddingfromamod.mob.RealMobBehaviours.speciesFor(m);
        return sp == null ? "none" : sp.id() + " damage " + sp.damage();
    }

    /**
     * The charge tests' timeout: the hearts end about tick 260; a standing husk is hit about 70 ticks later, a walking
     * one when it is reached (up to about tick 1170 measured). 2400 ticks is twice that. A reveal that never starts
     * fails within seconds ({@code RevealStart}), and a husk that is not ticking within {@link #PREMISE_TICKS}.
     */
    static final int CHARGE_TIMEOUT = 2400;

    /** How far round the stage its chunks are kept ticking: the stage reaches 17 blocks from its middle. */
    static final int STAGE_CHUNKS = 2;
    /** Long enough for any ticking entity to have ticked many times. */
    static final int PREMISE_TICKS = 20;

    /** From the hearts' end to the first hit on a foe 14 blocks off: a charge (about 3 s at a run, plus a margin). */
    static final int CHARGE_TICKS = 100;
    /** From the hearts' end to going for it: the charge queued after the arrival starts at once (a tick or two). */
    static final int GOES_TICKS = 10;
}
