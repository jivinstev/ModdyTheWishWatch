package com.moddingfromamod.wishbuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/**
 * Going to another player, both ways, with the real tools. The Magician's path: take_me_to with {@code player} takes Ava
 * to Sam. The Apprentice's, with no model: Sam types "take me to ava", the Apprentice opens the Players page narrowed to
 * her, and the Builder's make takes him to her. Under rules whose {@code player_reach} is not open the Players tile is
 * gone and the tool refuses, as a {@code tp} to her would be. Its own batch: the test rules are the server's while it runs.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class BuilderGoToPlayerGameTest {

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(ModdingFromAModMod.MODID);

    private BuilderGoToPlayerGameTest() {
    }

    @GameTest(template = "empty_test", batch = "builderGoToPlayer", timeoutTicks = 60000)
    public static void theMagicianAndTheApprenticeVisitEachOther(GameTestHelper helper) {
        BuilderAllowlist allow = BuilderAllowlist.REVIEWED;
        ServerPlayer ava = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, "gtava");
        ServerPlayer sam = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, "gtsam");
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        ava.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        sam.teleportTo(at.getX() + 40.5, at.getY(), at.getZ() + 0.5);
        var server = helper.getLevel().getServer();
        com.moddingfromamod.world.WorldRulesService.forTest(com.moddingfromamod.world.WorldRules.ALLOW_ALL);
        com.moddingfromamod.agent.VisitCooldown.SHARED.clear();
        com.moddingfromamod.testing.MockPlayerNetwork.afterTest(helper,
                () -> com.moddingfromamod.world.WorldRulesService.forTest(null));
        List<String> wrong = java.util.Collections.synchronizedList(new ArrayList<>());
        boolean[] done = {false};
        Thread t = new Thread(() -> {
            long rise = BuilderMake.riseMillis;
            BuilderMake.riseMillis = 0;
            try {
                // ── the Magician's path: Ava's wish calls take_me_to {player: gtsam}
                BuilderAbilityGameTest.onServer(server, () -> {
                    com.moddingfromamod.testing.MockPlayerNetwork.actingChildFor(helper, ava);
                    return null;
                }).get(10, TimeUnit.SECONDS);
                com.google.gson.JsonObject args = new com.google.gson.JsonObject();
                args.addProperty("player", "GTSAM");
                var r = new com.moddingfromamod.agent.tools.TakeMeToTool().call(args);
                if (r.isError()) {
                    wrong.add("take_me_to {player} refused on an open world: " + r);
                    return;
                }
                double near = BuilderAbilityGameTest.onServer(server, () -> (double) ava.distanceTo(sam)).get(10, TimeUnit.SECONDS);
                if (near > 3) {
                    wrong.add("Ava is " + (int) near + " blocks from Sam after going to him");
                }
                // ── the Apprentice's path, no model: Sam types "take me to ava" (far from her first)
                BuilderAbilityGameTest.onServer(server, () -> {
                    sam.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 60.5);
                    com.moddingfromamod.testing.MockPlayerNetwork.actingChildFor(helper, sam);
                    return null;
                }).get(10, TimeUnit.SECONDS);
                String said = ApprenticeVisit.placeTarget("take me to ava");
                boolean opened = BuilderAbilityGameTest.onServer(server, () -> BuilderMenus.openPlayers(sam,
                        new BuilderSettings(true, allow), said)).get(10, TimeUnit.SECONDS);
                BuilderFlow typed = BuilderMenus.flowOf(sam);
                // "ava" names nobody (the mock player is gtava): the words read her by her real name too
                if (opened) {
                    wrong.add("'take me to ava' opened a page though nobody is called ava");
                }
                String said2 = ApprenticeVisit.placeTarget("take me to gtava");
                opened = BuilderAbilityGameTest.onServer(server, () -> BuilderMenus.openPlayers(sam,
                        new BuilderSettings(true, allow), said2)).get(10, TimeUnit.SECONDS);
                typed = BuilderMenus.flowOf(sam);
                if (!opened || typed == null || typed.step() != BuilderFlow.Step.GO_PLAYERS
                        || !typed.page().tiles().stream().map(x -> x.id()).toList().equals(List.of("player:gtava"))) {
                    wrong.add("'take me to gtava' did not open Players with her: " + opened + " "
                            + (typed == null ? null : typed.step() + " " + typed.page().tiles()));
                    return;
                }
                BuilderFlow pick = typed;
                pick.press("player:gtava");
                BuilderAbilityGameTest.onServer(server, () -> {
                    sam.closeContainer();
                    return null;
                }).get(10, TimeUnit.SECONDS);
                BuilderSpec visit = pick.spec(Map.of());
                BuilderMake.Result went = BuilderAbilityGameTest.onServer(server, () -> BuilderMake.run(server,
                        BuilderMake.Who.of(sam), visit, allow, BuilderAbilityGameTest.protocol(), false, false))
                        .get(120, TimeUnit.SECONDS).get(120, TimeUnit.SECONDS);
                if (went.outcome() != BuilderMake.Outcome.MADE) {
                    wrong.add("Sam's visit was not made: " + went.outcome() + " " + went.detail() + " " + went.calls());
                    return;
                }
                near = BuilderAbilityGameTest.onServer(server, () -> (double) sam.distanceTo(ava)).get(10, TimeUnit.SECONDS);
                if (near > 3) {
                    wrong.add("Sam is " + (int) near + " blocks from Ava after going to her");
                }
                // ── rules whose player_reach is not open: no Players tile, and the tool refuses
                com.moddingfromamod.world.WorldRulesService.forTest(com.moddingfromamod.world.WorldRules.parse(
                        "{\"store\":\"world-rules\",\"v\":1,\"world\":\"gt\",\"rules\":[{\"id\":\"r\","
                                + "\"type\":\"player_reach\",\"params\":{\"mode\":\"off\"}}]}", "gt").rules());
                com.moddingfromamod.agent.VisitCooldown.SHARED.clear();
                BuilderFlow where = new BuilderFlow(allow, LibraryPresets.SHIPPED);
                where.press("go_to");
                List<String> tiles = drawn(server, sam, allow, where);
                if (tiles.contains(BuilderGoTo.PLAYERS_ID)) {
                    wrong.add("the Players tile shows where player_reach is off: " + tiles);
                }
                if (!tiles.contains(BuilderGoTo.MINE_ID)) {
                    wrong.add("My things went with it: " + tiles);
                }
                BuilderAbilityGameTest.onServer(server, () -> {
                    sam.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 60.5);
                    com.moddingfromamod.testing.MockPlayerNetwork.actingChildFor(helper, sam);
                    return null;
                }).get(10, TimeUnit.SECONDS);
                com.google.gson.JsonObject back = new com.google.gson.JsonObject();
                back.addProperty("player", "gtava");
                var refused = new com.moddingfromamod.agent.tools.TakeMeToTool().call(back);
                if (!refused.isError()) {
                    wrong.add("take_me_to {player} went where player_reach is off: " + refused);
                }
            } catch (Throwable e) {
                wrong.add("threw: " + e);
            } finally {
                BuilderMake.riseMillis = rise;
                LOGGER.info("builder go-to player GT: {}", wrong.isEmpty() ? "OK" : wrong);
                done[0] = true;
            }
        }, "builder-go-to-player-gt");
        t.setDaemon(true);
        t.start();
        helper.onEachTick(() -> {
            if (done[0] && !wrong.isEmpty()) {
                throw com.moddingfromamod.testing.gt.GameTestCompat.assertion(String.join("; ", wrong));
            }
        });
        com.moddingfromamod.test.RealTime.succeedWhen(helper, () -> {
            helper.assertTrue(done[0], Component.literal("still going"));
            helper.assertTrue(wrong.isEmpty(), Component.literal(String.join("; ", wrong)));
        });
    }

    /** The page {@code flow} is on, as this world draws it for {@code p}. */
    private static List<String> drawn(net.minecraft.server.MinecraftServer server, ServerPlayer p, BuilderAllowlist allow,
                                      BuilderFlow flow) throws Exception {
        long until = System.currentTimeMillis() + 60_000;
        while (true) {
            com.moddingfromamod.ui.PickPage page = BuilderAbilityGameTest.onServer(server, () -> BuilderPageFit.draw(flow,
                    flow.page(), BuilderPageFacts.forWorld(allow), BuilderMenus.world(p, flow))).get(10, TimeUnit.SECONDS);
            if (!BuilderPageFit.gettingReady(page)) {
                return page.tiles().stream().map(com.moddingfromamod.ui.PickPage.Tile::id).toList();
            }
            if (System.currentTimeMillis() > until) {
                throw new IllegalStateException("the page's facts were never worked out");
            }
            java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(1);
            BuilderPageFacts.need(allow, flow.snapshot(), ready::countDown);
            ready.await(5, TimeUnit.SECONDS);
        }
    }
}
