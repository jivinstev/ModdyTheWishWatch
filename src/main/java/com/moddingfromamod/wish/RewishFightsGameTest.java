package com.moddingfromamod.wish;

import java.util.concurrent.TimeUnit;

import com.google.gson.JsonParser;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.wishbuilder.BuilderFights;
import com.moddingfromamod.wishbuilder.BuilderFightsGameTest;
import com.moddingfromamod.wishbuilder.BuilderMake;
import com.moddingfromamod.wishbuilder.BuilderSettings;
import com.moddingfromamod.wishbuilder.BuilderSpec;
import com.moddingfromamod.wishbuilder.BuilderSpecStore;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * <b>"Make X fight Y" on a creature he already has, with no Magician</b> (#445). Typed, read by the local re-wish reader
 * and made by the Builder's own editor: "make Brawler fight the vindicator" turns on his Builder cat's "Fights…" move
 * with the vindicator as its foe (a creature the page lists no tile for, found by name like a mod's boss), and the cat
 * then goes for one. A REAL mob he made ("Goliath", an iron golem) keeps no Builder spec to change, but it is a creature
 * already in the world (#452): the same words find it by its name and tell it, the way the Builder's "A creature near
 * me" would, and it charges a zombie.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class RewishFightsGameTest {

    private RewishFightsGameTest() {
    }

    @GameTest(template = "empty_test", batch = "rewishFights", timeoutTicks = 60000)   // sets the acting child
    public static void aTypedChangeSendsHisCreatureAfterAFoeAndARealMobIsNotTheEditors(GameTestHelper helper) {
        if (!com.moddingfromamod.datapack.CbScriptCompiler.canBuildReadyMades()) {
            helper.succeed();
            return;
        }
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer p = MockPlayerNetwork.inLevel(helper, "rewish_fighter");
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        p.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        MockPlayerNetwork.actingChildFor(helper, p);
        MinecraftServer server = helper.getLevel().getServer();
        String owner = p.getUUID().toString();
        long rise = BuilderMake.riseMillis;
        boolean card = BuilderMake.takeCard;
        BuilderMake.riseMillis = 0;
        BuilderMake.takeCard = false;
        String builderWas = System.getProperty(BuilderSettings.ENABLED_PROPERTY);
        System.setProperty(BuilderSettings.ENABLED_PROPERTY, "true");
        CrafterService.forgetForTest(p.getUUID());
        Rewish.onForTest(true);
        MockPlayerNetwork.afterTest(helper, () -> {
            BuilderMake.riseMillis = rise;
            BuilderMake.takeCard = card;
            Rewish.onForTest(null); // flake-hygiene: ok TODO(flake-hygiene) null resets the seam; give it a named resetForTest()
            if (builderWas == null) {
                System.clearProperty(BuilderSettings.ENABLED_PROPERTY);
            } else {
                System.setProperty(BuilderSettings.ENABLED_PROPERTY, builderWas);
            }
            CrafterService.forgetForTest(p.getUUID());
        });
        String[] verdict = {null};
        boolean[] done = {false};
        Thread t = new Thread(() -> {
            try {
                verdict[0] = run(helper, server, p, owner);
            } catch (Throwable e) {
                verdict[0] = "threw: " + e;
            } finally {
                done[0] = true;
            }
        }, "rewish-fights-gt");
        t.setDaemon(true);
        t.start();
        com.moddingfromamod.test.RealTime.succeedWhen(helper, () -> {
            helper.assertTrue(done[0], Component.literal("still making, changing and watching"));
            helper.assertTrue(verdict[0] == null, Component.literal(String.valueOf(verdict[0])));
        });
    }

    private static <T> T onServer(MinecraftServer server, java.util.concurrent.Callable<T> c) throws Exception {
        java.util.concurrent.CompletableFuture<T> f = new java.util.concurrent.CompletableFuture<>();
        server.execute(() -> {
            try {
                f.complete(c.call());
            } catch (Throwable e) {
                f.completeExceptionally(e);
            }
        });
        return f.get(120, TimeUnit.SECONDS);
    }

    private static String run(GameTestHelper helper, MinecraftServer server, ServerPlayer p, String owner) throws Exception {
        BuilderSpec cat = BuilderSpec.read(JsonParser.parseString(
                "{\"builder\":1,\"kind\":\"creature\",\"from\":\"preset:species/cat\",\"size\":2,\"name\":\"Brawler\"}").getAsJsonObject());
        BuilderMake.Result made = onServer(server, () -> BuilderMake.run(server, BuilderMake.Who.of(p), cat, null,
                BuilderMake.protocolForTest(), false, false)).get(120, TimeUnit.SECONDS);
        if (made.outcome() != BuilderMake.Outcome.MADE && made.outcome() != BuilderMake.Outcome.PARTIAL) {
            return "the cat was not made: " + made.detail();
        }
        String id = made.madeId();
        // THE change, typed: answered at once, by the Builder's own editor
        if (!onServer(server, () -> Rewish.tryAnswer(p, "make Brawler fight the vindicator", WishSource.TYPED,
                WishRoute.Hint.AUTO))) {
            return "'make Brawler fight the vindicator' was not answered locally";
        }
        long until = System.currentTimeMillis() + 60_000;
        BuilderSpecStore.Made kept = null;
        while (System.currentTimeMillis() < until) {
            kept = onServer(server, () -> BuilderSpecStore.get(owner, id));
            if (kept != null && kept.spec().toString().contains(BuilderFights.ABILITY) && kept.spec().toString().contains("minecraft:vindicator")) {
                break;
            }
            Thread.sleep(250);
        }
        if (kept == null || !kept.spec().toString().contains("minecraft:vindicator")) {
            return "his cat was not changed to fight the vindicator: " + (kept == null ? null : kept.spec());
        }
        Thread.sleep(1_000);   // the changed cat stands up again
        String fought = BuilderFightsGameTest.goesForAVindicator(helper, server, p, id);
        if (fought != null) {
            return "after the change: " + fought;
        }
        // A real mob he made keeps nothing to change, but it is standing there (#452): the same words tell IT.
        BuilderSpec golem = BuilderSpec.read(JsonParser.parseString(
                "{\"builder\":1,\"kind\":\"creature\",\"from\":\"mob:minecraft:iron_golem\",\"size\":2,\"name\":\"Goliath\"}")
                .getAsJsonObject());
        BuilderMake.Result g = onServer(server, () -> BuilderMake.run(server, BuilderMake.Who.of(p), golem, null,
                BuilderMake.protocolForTest(), false, false)).get(120, TimeUnit.SECONDS);
        if (g.outcome() != BuilderMake.Outcome.MADE && g.outcome() != BuilderMake.Outcome.PARTIAL) {
            return "the golem was not made: " + g.detail();
        }
        if (!onServer(server, () -> Rewish.tryAnswer(p, "make Goliath fight the zombies", WishSource.TYPED, WishRoute.Hint.AUTO))) {
            return "'make Goliath fight the zombies' was not answered locally (#452: a creature already here is told)";
        }
        net.minecraft.world.entity.Mob goliath = com.moddingfromamod.wishbuilder.GuardAndFightEditsGameTest.named(server,
                helper.getLevel(), p, "Goliath");
        if (goliath == null) {
            return "no golem called Goliath";
        }
        long told = System.currentTimeMillis() + 60_000;
        while (System.currentTimeMillis() < told
                && !onServer(server, () -> com.moddingfromamod.wishbuilder.GuardAndFightEditsGameTest.fightTagged(goliath))) {
            Thread.sleep(250);
        }
        String charged = com.moddingfromamod.wishbuilder.GuardAndFightEditsGameTest.charges(helper, server, goliath);
        return charged == null ? null : "Goliath, told to fight the zombies: " + charged;
    }
}
