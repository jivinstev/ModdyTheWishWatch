package com.moddingfromamod.wishbuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.event.EventDirector;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.monster.warden.Warden;

/**
 * #379, where it runs: "a crowd of wardens" made through the Builder's own event pages (the boss found with 🔍 Find, its
 * tile saying it is a boss), asking for ten, brings exactly ONE (SpawnBudget's boss wave), and the game's own boss
 * signals hold: the {@code c:bosses} tag and a boss's health say boss, an iron golem's do not.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class BuilderEventBossGameTest {

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(ModdingFromAModMod.MODID);

    private BuilderEventBossGameTest() {
    }

    @GameTest(template = "empty_test", batch = "builderEventBoss", timeoutTicks = 60000)
    public static void aCrowdOfBossesBringsOne(GameTestHelper helper) {
        helper.assertTrue(com.moddingfromamod.mob.GameBosses.isBoss("minecraft:ender_dragon"),
                Component.literal("the c:bosses tag does not mark the ender dragon"));
        helper.assertFalse(com.moddingfromamod.mob.GameBosses.isBoss("minecraft:iron_golem"),
                Component.literal("an iron golem (100 health) is no boss"));
        helper.assertFalse(com.moddingfromamod.mob.GameBosses.isBoss("minecraft:zombie"), Component.literal("a zombie is no boss"));
        var p = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, "gtboss");
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        p.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        com.moddingfromamod.testing.MockPlayerNetwork.actingChildFor(helper, p);
        var server = helper.getLevel().getServer();
        List<String> wrong = java.util.Collections.synchronizedList(new ArrayList<>());
        boolean[] done = {false};
        Thread t = new Thread(() -> {
            long rise = BuilderMake.riseMillis;
            BuilderMake.riseMillis = 0;
            String madeId = null;
            try {
                BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
                f.press("event");
                f.press("event:crowd");
                if (f.step() != BuilderFlow.Step.EVENT_WHAT || !f.findable()) {
                    wrong.add("no event page with a Find (at " + f.step() + ")");
                    return;
                }
                f.find("warden");
                BuilderFind.Result w = f.found().stream().filter(r -> r.id().equals("minecraft:warden")).findFirst().orElse(null);
                if (w == null) {
                    wrong.add("a crowd's Find does not offer a warden: " + f.found());
                    return;
                }
                boolean marked = f.page().tiles().stream().anyMatch(x -> x.label().endsWith(BuilderEvents.BOSS_MARK));
                if (!marked) {
                    wrong.add("the warden's tile does not say it is a boss: " + f.page().tiles());
                }
                f.press(BuilderFind.tileId(w));
                BuilderSpec spec = f.spec(Map.of("count", "10"));
                int before = BuilderAbilityGameTest.onServer(server, () -> wardens(helper, p).size()).get(10, TimeUnit.SECONDS);
                BuilderMake.Result made = BuilderAbilityGameTest.onServer(server, () -> BuilderMake.run(server,
                        BuilderMake.Who.of(p), spec, BuilderAllowlist.REVIEWED, BuilderAbilityGameTest.protocol(), false, false))
                        .get(120, TimeUnit.SECONDS).get(120, TimeUnit.SECONDS);
                if (made.outcome() != BuilderMake.Outcome.MADE) {
                    wrong.add("not made: " + made.outcome() + " " + made.detail() + " " + made.calls());
                    return;
                }
                madeId = made.madeId();
                // The crowd arrives over a few ticks: wait for the first, then a while longer for any more.
                long until = System.currentTimeMillis() + 30_000;
                int n = before;
                while (System.currentTimeMillis() < until && n == before) {
                    n = BuilderAbilityGameTest.onServer(server, () -> wardens(helper, p).size()).get(10, TimeUnit.SECONDS);
                    Thread.sleep(250);
                }
                Thread.sleep(3_000);
                n = BuilderAbilityGameTest.onServer(server, () -> wardens(helper, p).size()).get(10, TimeUnit.SECONDS);
                if (n - before != 1) {
                    wrong.add("a crowd of ten wardens should bring one boss, " + (n - before) + " came");
                }
            } catch (Throwable e) {
                wrong.add("threw: " + e);
            } finally {
                String id = madeId;
                try {
                    BuilderAbilityGameTest.onServer(server, () -> {
                        wardens(helper, p).forEach(net.minecraft.world.entity.Entity::discard);
                        if (id != null) {
                            EventDirector.all(server).stream().filter(x -> x.id().startsWith(id)).toList()
                                    .forEach(x -> EventDirector.undo(server, x.id()));
                        }
                        return null;
                    }).get(10, TimeUnit.SECONDS);
                } catch (Exception ignored) {
                    // the test's verdict is already written
                }
                BuilderMake.riseMillis = rise;
                LOGGER.info("builder event boss GT: {}", wrong.isEmpty() ? "OK" : wrong);
                done[0] = true;
            }
        }, "builder-event-boss-gt");
        t.setDaemon(true);
        t.start();
        helper.onEachTick(() -> {
            if (done[0] && !wrong.isEmpty()) {
                throw com.moddingfromamod.testing.gt.GameTestCompat.assertion(String.join("; ", wrong));
            }
        });
        com.moddingfromamod.test.RealTime.succeedWhen(helper, () -> {
            helper.assertTrue(done[0], Component.literal("still staging"));
            helper.assertTrue(wrong.isEmpty(), Component.literal(String.join("; ", wrong)));
        });
    }

    private static List<Warden> wardens(GameTestHelper helper, net.minecraft.server.level.ServerPlayer p) {
        return helper.getLevel().getEntitiesOfClass(Warden.class, p.getBoundingBox().inflate(96));
    }
}
