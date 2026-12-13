package com.moddingfromamod.world;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * #412 "Moddy can't find me": with it off ({@code /moddy findme off}), on a world where players visit each other, she
 * is on nobody's Players page, take_me_to does not find her, a visit to her is refused, and the compass cannot point at
 * her; {@code /moddy findme on} puts everything back. Its own batch: the test rules are the server's while it runs.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class FindableGameTest {

    private FindableGameTest() {
    }

    @GameTest(template = "empty_test", batch = "findable")
    public static void findmeOffHidesHerFromEveryWayToReachHer(GameTestHelper helper) {
        WorldRulesService.forTest(WorldRules.ALLOW_ALL);
        com.moddingfromamod.agent.VisitCooldown.SHARED.clear();
        ServerPlayer ava = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, "gtfava");
        ServerPlayer sam = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, "gtfsam");
        com.moddingfromamod.testing.MockPlayerNetwork.afterTest(helper, () -> {
            WorldRulesService.forTest(null);
            Findable.hide(ava, false);
        });
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        ava.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        sam.teleportTo(at.getX() + 30.5, at.getY(), at.getZ() + 0.5);
        var server = helper.getLevel().getServer();
        // she turns it off herself, through the command a player has
        server.getCommands().performPrefixedCommand(ava.createCommandSourceStack(), "moddy findme off");
        helper.assertTrue(Findable.hidden(ava), Component.literal("/moddy findme off did not hide her"));
        helper.assertFalse(com.moddingfromamod.wishbuilder.BuilderMenus.othersOf(sam).contains("gtfava"),
                Component.literal("the Players page lists her"));
        helper.assertFalse(PlayerVisits.decide(sam, ava), Component.literal("a visit to her went ahead"));
        helper.assertTrue(com.moddingfromamod.item.Locate.askPlayer(sam, "gtfava") == null,
                Component.literal("the compass pointed at her"));
        com.moddingfromamod.testing.MockPlayerNetwork.actingChildFor(helper, sam);
        java.util.List<String> wrong = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        boolean[] done = {false};
        Thread t = new Thread(() -> {
            try {
                com.google.gson.JsonObject args = new com.google.gson.JsonObject();
                args.addProperty("player", "gtfava");
                var r = new com.moddingfromamod.agent.tools.TakeMeToTool().call(args);
                double far = onServer(server,
                        () -> (double) sam.distanceTo(ava)).get(10, java.util.concurrent.TimeUnit.SECONDS);
                if (!r.text().startsWith("Nobody called") || far < 20) {
                    wrong.add("take_me_to found her or moved him: " + r.text() + " (" + (int) far + " blocks)");
                }
                // and back on
                onServer(server, () -> {
                    server.getCommands().performPrefixedCommand(ava.createCommandSourceStack(), "moddy findme on");
                    if (Findable.hidden(ava)) {
                        wrong.add("/moddy findme on did not show her");
                    }
                    if (!com.moddingfromamod.wishbuilder.BuilderMenus.othersOf(sam).contains("gtfava")) {
                        wrong.add("back on, the Players page does not list her");
                    }
                    com.moddingfromamod.agent.VisitCooldown.SHARED.clear();
                    if (!PlayerVisits.decide(sam, ava)) {
                        wrong.add("back on, a visit to her is refused");
                    }
                    return null;
                }).get(10, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Throwable e) {
                wrong.add("threw: " + e);
            } finally {
                done[0] = true;
            }
        }, "findable-gt");
        t.setDaemon(true);
        t.start();
        com.moddingfromamod.test.RealTime.succeedWhen(helper, () -> {
            helper.assertTrue(done[0], Component.literal("still going"));
            helper.assertTrue(wrong.isEmpty(), Component.literal(String.join("; ", wrong)));
        });
    }

    /** Run on the server thread and wait (this test's worker thread is never the server's). */
    private static <T> java.util.concurrent.CompletableFuture<T> onServer(net.minecraft.server.MinecraftServer server,
                                                                       java.util.concurrent.Callable<T> job) {
        java.util.concurrent.CompletableFuture<T> f = new java.util.concurrent.CompletableFuture<>();
        server.execute(() -> {
            try {
                f.complete(job.call());
            } catch (Throwable e) {
                f.completeExceptionally(e);
            }
        });
        return f;
    }
}
