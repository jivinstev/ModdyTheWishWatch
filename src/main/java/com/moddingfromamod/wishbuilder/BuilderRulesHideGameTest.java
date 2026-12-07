package com.moddingfromamod.wishbuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.ui.PickPage;
import com.moddingfromamod.world.WorldRules;
import com.moddingfromamod.world.WorldRulesService;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * #3043 A7, where it runs: a world's RULES take off its menus what would break them, through the one gate every make
 * passes ({@code MakeGate}), with no world module answering and no list of kinds. Under the closed rules (an islands
 * world's: a wish stays on your own base, no rule for the whole world), the Builder's kind page has no rules and still
 * has Go somewhere; Go somewhere's page has "My things" and no place or dimension; and "My things" takes him to a
 * building he made, from forty blocks off. Its own batch: the test rules are the server's for as long as it runs.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class BuilderRulesHideGameTest {

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(ModdingFromAModMod.MODID);

    private BuilderRulesHideGameTest() {
    }

    @GameTest(template = "empty_test", batch = "builderRulesHide", timeoutTicks = 60000)
    public static void closedRulesHideRulesAndTripsAndMyThingsGoesHome(GameTestHelper helper) {
        BuilderAllowlist allow = BuilderAllowlist.REVIEWED;
        ServerPlayer p = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, "gtrulehide");
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        p.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        com.moddingfromamod.testing.MockPlayerNetwork.actingChildFor(helper, p);
        var server = helper.getLevel().getServer();
        List<String> wrong = java.util.Collections.synchronizedList(new ArrayList<>());
        List<String> built = java.util.Collections.synchronizedList(new ArrayList<>());
        BuilderMakeGameTest.takeDownWhenDone(helper, () -> built);
        boolean[] done = {false};
        Thread t = new Thread(() -> {
            long rise = BuilderMake.riseMillis;
            BuilderMake.riseMillis = 0;
            try {
                // ── a building of his, made with no rules in force
                BuilderSpec house = BuilderSpec.read(com.google.gson.JsonParser.parseString(BuilderExamples.ONE_PER_KIND
                        .stream().filter(e -> e.contains("\"building\"")).findFirst().orElseThrow()).getAsJsonObject());
                BuilderMake.Result made = make(server, p, house, allow);
                if (made.outcome() != BuilderMake.Outcome.MADE || made.madeId() == null) {
                    wrong.add("the building was not made: " + made.outcome() + " " + made.detail());
                    return;
                }
                built.add(made.madeId());

                // ── the closed rules
                WorldRulesService.forTest(WorldRules.CLOSED);
                if (!com.moddingfromamod.wish.MakeGate.anyWorld()) {
                    wrong.add("closed rules are not asked about makes");
                    return;
                }
                BuilderFlow kinds = new BuilderFlow(allow, LibraryPresets.SHIPPED);
                List<String> kindTiles = drawn(server, p, allow, kinds);
                if (kindTiles.contains("rule")) {
                    wrong.add("the kind page offers rules under the closed rules: " + kindTiles);
                }
                if (!kindTiles.contains("go_to")) {
                    wrong.add("the kind page lost Go somewhere, though My things is on his own base: " + kindTiles);
                }
                BuilderFlow where = new BuilderFlow(allow, LibraryPresets.SHIPPED);
                where.press("go_to");
                List<String> whereTiles = drawn(server, p, allow, where);
                if (!whereTiles.equals(List.of(BuilderGoTo.MINE_ID))) {
                    wrong.add("Where to? should be My things alone, it is " + whereTiles);
                }

                // ── typed: "take me to my <its name>" opens My things, narrowed to it
                String name = com.moddingfromamod.builder.BuildRegistry.get(made.madeId()).name();
                String said = ApprenticeVisit.target("take me to my " + name.toLowerCase(java.util.Locale.ROOT));
                boolean opened = BuilderAbilityGameTest.onServer(server, () -> BuilderMenus.openMine(p,
                        new BuilderSettings(true, allow, "world"), said)).get(10, TimeUnit.SECONDS);
                BuilderFlow typed = BuilderMenus.flowOf(p);
                if (!opened || typed == null || typed.step() != BuilderFlow.Step.GO_MINE
                        || typed.page().tiles().stream().noneMatch(x -> x.id().equals(BuilderGoTo.OWN + made.madeId()))) {
                    wrong.add("'take me to my " + name + "' did not open My things with it: " + opened + " "
                            + (typed == null ? null : typed.step() + " " + typed.page().tiles()));
                }
                BuilderAbilityGameTest.onServer(server, () -> {
                    p.closeContainer();
                    return null;
                }).get(10, TimeUnit.SECONDS);

                // ── My things → his building, from forty blocks off
                BuilderAbilityGameTest.onServer(server, () -> {
                    p.teleportTo(at.getX() + 40.5, at.getY() + 10, at.getZ() + 0.5);
                    return null;
                }).get(10, TimeUnit.SECONDS);
                BuilderFlow mine = new BuilderFlow(allow, LibraryPresets.SHIPPED);
                mine.press("go_to");
                mine.mineTo(BuilderAbilityGameTest.onServer(server, () -> BuilderMenus.mineOf(p.getUUID().toString()))
                        .get(10, TimeUnit.SECONDS));
                mine.press(BuilderGoTo.MINE_ID);
                String tile = BuilderGoTo.OWN + made.madeId();
                if (mine.page().tiles().stream().noneMatch(x -> x.id().equals(tile))) {
                    wrong.add("My things does not list his building " + made.madeId() + ": " + mine.page().tiles());
                    return;
                }
                mine.press(tile);
                BuilderSpec trip = mine.spec(Map.of());
                BuilderMake.Result went = make(server, p, trip, allow);
                if (went.outcome() != BuilderMake.Outcome.MADE) {
                    wrong.add("the trip to his building was not made: " + went.outcome() + " " + went.detail() + " " + went.calls());
                    return;
                }
                double far = BuilderAbilityGameTest.onServer(server, () -> {
                    Long anchor = com.moddingfromamod.builder.BuildRegistry.anchorOf(made.madeId());
                    return anchor == null ? 1e9 : Math.sqrt(p.blockPosition().distSqr(BlockPos.of(anchor)));
                }).get(10, TimeUnit.SECONDS);
                if (far > 24) {
                    wrong.add("he is " + (int) far + " blocks from his building after going to it");
                }
            } catch (Throwable e) {
                wrong.add("threw: " + e);
            } finally {
                WorldRulesService.forTest(null);
                BuilderMake.riseMillis = rise;
                LOGGER.info("builder rules-hide GT: {}", wrong.isEmpty() ? "OK" : wrong);
                done[0] = true;
            }
        }, "builder-rules-hide-gt");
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

    private static BuilderMake.Result make(net.minecraft.server.MinecraftServer server, ServerPlayer p, BuilderSpec spec,
                                           BuilderAllowlist allow) throws Exception {
        return BuilderAbilityGameTest.onServer(server, () -> BuilderMake.run(server, BuilderMake.Who.of(p), spec, allow,
                BuilderAbilityGameTest.protocol(), false, false)).get(120, TimeUnit.SECONDS).get(120, TimeUnit.SECONDS);
    }

    /** The page {@code flow} is on, as this world draws it for {@code p} (its facts worked out first, as a page waits). */
    private static List<String> drawn(net.minecraft.server.MinecraftServer server, ServerPlayer p, BuilderAllowlist allow,
                                      BuilderFlow flow) throws Exception {
        long until = System.currentTimeMillis() + 60_000;
        while (true) {
            PickPage page = BuilderAbilityGameTest.onServer(server, () -> BuilderPageFit.draw(flow, flow.page(),
                    BuilderPageFacts.forWorld(allow), BuilderMenus.world(p, flow))).get(10, TimeUnit.SECONDS);
            if (!BuilderPageFit.gettingReady(page)) {
                return page.tiles().stream().map(PickPage.Tile::id).toList();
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
