package com.moddingfromamod.wishbuilder;

import com.moddingfromamod.testing.NoRiseForTest;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.ui.PickPage;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;

/**
 * <b>"Fights ___" through the real Builder and the Apprentice</b> (#445). A creature the "Who does it fight?" page has
 * no tile for (a vindicator, standing in for a mod's boss) is picked with 🔍 Find; the cat made goes for one. The same
 * foe typed ("a cat that fights the vindicator") is read by the Apprentice from the installed creatures and made.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class BuilderFightsGameTest {

    static final String FOE = "minecraft:vindicator";
    static final String FOE_TAG = "gt_fights_foe";

    private BuilderFightsGameTest() {
    }

    @GameTest(template = "empty_test", batch = "builderFights", timeoutTicks = 60000)
    public static void theBuilderFindsAnyCreatureToFightAndTheCatGoesForIt(GameTestHelper helper) {
        run(helper, "gtfightfind", () -> {
            BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
            f.press("creature");
            f.press("species/cat");
            f.press(PickPage.NEXT_ID);
            f.press(PickPage.NEXT_ID);
            f.press(BuilderFights.ABILITY);
            f.press(PickPage.NEXT_ID);
            if (f.step() != BuilderFlow.Step.FIGHT_WHO) {
                throw new IllegalStateException("no 'Who does it fight?' page: at " + f.step());
            }
            if (f.page().tiles().stream().noneMatch(t -> t.id().equals(BuilderFind.TILE_ID))) {
                throw new IllegalStateException("the page has no 🔍 Find");
            }
            f.find("vindicator");
            BuilderFind.Result r = f.found() == null ? null
                    : f.found().stream().filter(x -> x.id().equals(FOE)).findFirst().orElse(null);
            if (r == null) {
                throw new IllegalStateException("🔍 Find did not find the vindicator: " + f.found());
            }
            f.press(BuilderFind.tileId(r));
            if (f.step() != BuilderFlow.Step.TUNE) {
                throw new IllegalStateException("the found foe did not finish the page: at " + f.step());
            }
            return f.spec(Map.of()).withName("Findy");
        });
    }

    @GameTest(template = "empty_test", batch = "builderFightsTyped", timeoutTicks = 60000)
    public static void aTypedCatFightsTheCreatureItNames(GameTestHelper helper) {
        run(helper, "gtfighttyped", () -> {
            BuilderTree tree = BuilderTree.of(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
            Apprentice.Answer a = new Apprentice(tree, Apprentice.english()).match("a cat that fights the vindicator");
            if (a.offers().isEmpty()) {
                throw new IllegalStateException("the Apprentice offered nothing");
            }
            Apprentice.Pick pick = a.offers().get(0);
            if (!pick.first(BuilderFights.SLOT).equals("mob:" + FOE)) {
                throw new IllegalStateException("the Apprentice did not read the vindicator as its foe: " + pick.picks());
            }
            return ApprenticeMake.spec(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED, tree, pick).withName("Typey");
        });
    }

    /** Make the spec {@code spec} gives for a child, put a vindicator beside it, and watch the cat go for it. */
    static void run(GameTestHelper helper, String kid, java.util.concurrent.Callable<BuilderSpec> spec) {
        if (!com.moddingfromamod.datapack.CbScriptCompiler.canBuildReadyMades()) {
            helper.succeed();
            return;
        }
        ServerPlayer p = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, kid);
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        p.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        p.setYRot(0);
        p.setXRot(25);
        com.moddingfromamod.testing.MockPlayerNetwork.actingChildFor(helper, p);
        MinecraftServer server = helper.getLevel().getServer();
        String[] verdict = {null};
        boolean[] done = {false};
        NoRiseForTest.forPlayer(helper, p);
        Thread t = new Thread(() -> {
            try {
                verdict[0] = watch(helper, server, p, BuilderAbilityGameTest.onServer(server, spec)
                        .get(30, TimeUnit.SECONDS));
            } catch (Throwable e) {
                verdict[0] = "threw: " + e;
            } finally {
                done[0] = true;
            }
        }, "builder-fights-gt");
        t.setDaemon(true);
        t.start();
        com.moddingfromamod.test.RealTime.succeedWhen(helper, () -> {
            helper.assertTrue(done[0], Component.literal("still making and watching"));
            helper.assertTrue(verdict[0] == null, Component.literal(String.valueOf(verdict[0])));
        });
    }

    static String watch(GameTestHelper helper, MinecraftServer server, ServerPlayer p, BuilderSpec spec) throws Exception {
        if (!spec.powers().contains(BuilderFights.ABILITY) || !spec.opt(BuilderFights.OPT).equals("mob:" + FOE)) {
            return "the spec does not fight the vindicator: " + spec.toJson();
        }
        BuilderMake.Result made = BuilderAbilityGameTest.onServer(server,
                () -> BuilderMake.run(server, BuilderMake.Who.of(p), spec, BuilderAllowlist.REVIEWED, BuilderAbilityGameTest.protocol(),
                        false, false))
                .get(120, TimeUnit.SECONDS).get(120, TimeUnit.SECONDS);
        if (made.outcome() != BuilderMake.Outcome.MADE) {
            return "not made: " + made.outcome() + " " + made.detail() + " " + made.calls();
        }
        return goesForAVindicator(helper, server, p, made.madeId());
    }

    /**
     * Put a vindicator (no AI, cannot be hurt) beside the Builder creature {@code id} of {@code p}'s, at the far side of
     * the block 3 east of it, and wait up to 25 s
     * for the creature to hit it; null when it did, else what was seen. Off the server thread. Cleans both up.
     */
    /** Half a vindicator's width: the most of it that may stand past the block it is placed in. */
    static final double FOE_HALF_WIDTH = 0.3;

    /**
     * Where the foe stands across the plot from a creature at {@code x}: the FAR side of the block 3 east of its own,
     * or, when that would put any of the foe outside {@code [minX, maxX]}, the far side of the block 3 west.
     *
     * <p>Since 1.21.5 a plot is walled and roofed with barrier just outside its structure. A creature that had
     * wandered to the east of the plot (x 6 or more of 0 to 8) had its foe set inside that wall: ground navigation
     * lifts a path's goal out of a solid block, so the chase aimed at the roof nine blocks up, its path ended where
     * it stood, and it never hit (the "2.6 blocks off ... never hit" red of {@code RewishFightsGameTest}).
     */
    static double foeX(double x, double minX, double maxX) {
        double east = Math.floor(x) + 3.95;
        if (east + FOE_HALF_WIDTH <= maxX) {
            return east;
        }
        return Math.floor(x) - 2.95;
    }

    public static String goesForAVindicator(GameTestHelper helper, MinecraftServer server, ServerPlayer p, String id)
            throws Exception {
        ServerLevel level = helper.getLevel();
        Supplier<String> proof = BuilderAbilityGameTest.<Supplier<String>>onServer(server, () -> {
            Entity body = BuilderCreatureAbilityGameTest.creature(level, p, id);
            if (body == null) {
                return (Supplier<String>) () -> "no '" + id + "' to watch";
            }
            @SuppressWarnings("unchecked")
            Mob foe = ((EntityType<? extends Mob>) EntityType.byString(FOE).orElseThrow()).create(level, EntitySpawnReason.COMMAND);
            foe.setNoAi(true);
            foe.setPersistenceRequired();
            foe.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, -1, 4, false, false));
            // At the FAR side of its block, 3 off: the worst case for a chase that stops a block short (#469's red tier
            // stood a cat 1.5 to 1.7 blocks off a foe placed there by chance, and never hit it). East, or west when
            // east is the plot's barrier wall (foeX).
            foe.setPos(foeX(body.getX(), helper.getBounds().minX, helper.getBounds().maxX), body.getY(), body.getZ());
            foe.addTag(FOE_TAG);
            level.addFreshEntity(foe);
            return (Supplier<String>) () -> {
                Entity b = BuilderCreatureAbilityGameTest.creature(level, p, id);
                if (b == null) {
                    return "it is gone";
                }
                boolean aimed = foe.getUUID().equals(com.moddingfromamod.vanilla.RigInstincts.targetOf((Mob) b));
                return foe.getLastHurtByMob() == b ? null
                        : "the cat never hit the vindicator (going for it: " + aimed + ", "
                        + String.format(java.util.Locale.ROOT, "%.1f", b.distanceTo(foe)) + " blocks off; "
                        + com.moddingfromamod.vanilla.RigInstincts.chaseState((Mob) b, level.getGameTime())
                        + String.format(java.util.Locale.ROOT, "; it at %.3f %.3f %.3f, the foe at %.3f %.3f %.3f",
                                b.getX(), b.getY(), b.getZ(), foe.getX(), foe.getY(), foe.getZ()) + ")";
            };
        }).get(30, TimeUnit.SECONDS);
        String last = "never checked";
        long until = System.currentTimeMillis() + 25_000;
        while (System.currentTimeMillis() < until) {
            last = BuilderAbilityGameTest.onServer(server, proof::get).get(10, TimeUnit.SECONDS);
            if (last == null) {
                break;
            }
            Thread.sleep(250);
        }
        BuilderAbilityGameTest.onServer(server, () -> {
            for (Entity e : level.getEntitiesOfClass(Entity.class, p.getBoundingBox().inflate(48),
                    e -> e.getTags().contains(FOE_TAG))) {
                e.discard();
            }
            Entity b = BuilderCreatureAbilityGameTest.creature(level, p, id);
            if (b != null) {
                b.discard();
            }
            return null;
        }).get(10, TimeUnit.SECONDS);
        return last;
    }
}
