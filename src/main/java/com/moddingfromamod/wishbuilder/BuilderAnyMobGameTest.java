package com.moddingfromamod.wishbuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.rules.WorldRules;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.fox.Fox;

/**
 * #376 / #377, where they run: a creature on neither of the Builder's old lists (a fox: not a farm animal, not one of
 * a rule's nine mobs) found with 🔍 Find on a shipped world's own menus, then made by {@link BuilderMake#run} through
 * the real tools. The creature page's fox stands in the world; the WHO page's "when a fox appears, it glows" fires on a
 * fox that appears. The Gate A twin ({@code BuilderAnyMobTest}) does the same with a mod's creature, which a Gate B
 * server has none of.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class BuilderAnyMobGameTest {

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(ModdingFromAModMod.MODID);

    private BuilderAnyMobGameTest() {
    }

    @GameTest(template = "empty_test", batch = "builderAnyMob", timeoutTicks = 60000)
    public static void aFoundCreatureIsMadeAndARuleAboutOneFires(GameTestHelper helper) {
        BuilderAllowlist allow = BuilderSuppliesGameTest.shippedWorldBuilder();
        ServerPlayer p = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, "gtanymob");
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        p.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        com.moddingfromamod.testing.MockPlayerNetwork.actingChildFor(helper, p);
        var server = helper.getLevel().getServer();
        List<String> wrong = java.util.Collections.synchronizedList(new ArrayList<>());
        boolean[] done = {false};
        Thread t = new Thread(() -> {
            long rise = BuilderMake.riseMillis;
            BuilderMake.riseMillis = 0;
            try {
                // ── #376: the creature page
                BuilderFlow f = new BuilderFlow(allow, LibraryPresets.SHIPPED);
                f.press("creature");
                if (!f.findable()) {
                    wrong.add("the creature page has no 🔍 Find");
                    return;
                }
                f.find("fox");
                BuilderFind.Result fox = f.found().stream().filter(r -> r.id().equals("minecraft:fox")).findFirst().orElse(null);
                if (fox == null) {
                    wrong.add("Find did not offer a fox: " + f.found());
                    return;
                }
                f.press(BuilderFind.tileId(fox));
                BuilderSpec spec = f.spec(Map.of("count", "1"));
                if (!allow.problems(spec).isEmpty()) {
                    wrong.add("the world refuses a found fox: " + allow.problems(spec));
                    return;
                }
                int before = BuilderAbilityGameTest.onServer(server, () -> foxes(helper, p).size()).get(10, TimeUnit.SECONDS);
                BuilderMake.Result made = BuilderAbilityGameTest.onServer(server, () -> BuilderMake.run(server,
                        BuilderMake.Who.of(p), spec, allow, BuilderAbilityGameTest.protocol(), false, false))
                        .get(120, TimeUnit.SECONDS).get(120, TimeUnit.SECONDS);
                if (made.outcome() != BuilderMake.Outcome.MADE) {
                    wrong.add("the fox was not made: " + made.outcome() + " " + made.detail());
                    return;
                }
                int after = BuilderAbilityGameTest.onServer(server, () -> foxes(helper, p).size()).get(10, TimeUnit.SECONDS);
                if (after != before + 1) {
                    wrong.add("one fox should have come, " + (after - before) + " did");
                }
                BuilderAbilityGameTest.onServer(server, () -> {
                    foxes(helper, p).forEach(net.minecraft.world.entity.Entity::discard);
                    return null;
                }).get(10, TimeUnit.SECONDS);

                // ── #377: a rule about a fox (the shipped world makes no rules; the reviewed list does)
                BuilderAllowlist rules = BuilderAllowlist.REVIEWED;
                BuilderFlow g = new BuilderFlow(rules, LibraryPresets.SHIPPED);
                g.press("rule");
                g.press("when:mob_spawns");
                if (g.step() != BuilderFlow.Step.WHO || !g.findable()) {
                    wrong.add("the WHO page has no 🔍 Find (at " + g.step() + ")");
                    return;
                }
                g.find("fox");
                BuilderFind.Result who = g.found().stream().filter(r -> r.id().equals("minecraft:fox")).findFirst().orElse(null);
                if (who == null) {
                    wrong.add("WHO's Find did not offer a fox: " + g.found());
                    return;
                }
                g.press(BuilderFind.tileId(who));
                g.press("rule:glow");
                BuilderSpec rule = g.spec(Map.of());
                if (!rules.problems(rule).isEmpty()) {
                    wrong.add("the world refuses a rule about a fox: " + rules.problems(rule));
                    return;
                }
                BuilderMake.Result r = BuilderAbilityGameTest.onServer(server, () -> BuilderMake.run(server,
                        BuilderMake.Who.of(p), rule, rules, BuilderAbilityGameTest.protocol(), false, false))
                        .get(120, TimeUnit.SECONDS).get(120, TimeUnit.SECONDS);
                if (r.outcome() != BuilderMake.Outcome.MADE) {
                    wrong.add("the rule was not made: " + r.outcome() + " " + r.detail() + " " + r.calls());
                    return;
                }
                // THE CONTROL: a cow appears beside the fox, and a rule about foxes must not make it glow.
                Fox[] spawned = new Fox[1];
                net.minecraft.world.entity.animal.cow.Cow[] control = new net.minecraft.world.entity.animal.cow.Cow[1];
                BuilderAbilityGameTest.onServer(server, () -> {
                    var level = helper.getLevel();
                    spawned[0] = net.minecraft.world.entity.EntityTypes.FOX.create(level,
                            net.minecraft.world.entity.EntitySpawnReason.COMMAND);
                    spawned[0].snapTo(at.getX() + 2.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
                    level.addFreshEntity(spawned[0]);
                    control[0] = net.minecraft.world.entity.EntityTypes.COW.create(level,
                            net.minecraft.world.entity.EntitySpawnReason.COMMAND);
                    control[0].snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 2.5, 0f, 0f);
                    level.addFreshEntity(control[0]);
                    return null;
                }).get(10, TimeUnit.SECONDS);
                boolean glowed = false;
                long until = System.currentTimeMillis() + 20_000;
                while (System.currentTimeMillis() < until && !glowed) {
                    glowed = BuilderAbilityGameTest.onServer(server,
                            () -> spawned[0].hasEffect(net.minecraft.world.effect.MobEffects.GLOWING)).get(10, TimeUnit.SECONDS);
                    if (!glowed) {
                        Thread.sleep(250);
                    }
                }
                boolean cowGlows = BuilderAbilityGameTest.onServer(server,
                        () -> control[0].hasEffect(net.minecraft.world.effect.MobEffects.GLOWING)).get(10, TimeUnit.SECONDS);
                if (!glowed) {
                    wrong.add("the fox appeared and did not glow: " + WorldRules.lastError(r.madeId()));
                }
                if (cowGlows) {
                    wrong.add("a cow glows: the rule is not about foxes only");
                }
                BuilderAbilityGameTest.onServer(server, () -> {
                    spawned[0].discard();
                    control[0].discard();
                    WorldRules.remove(server, r.madeId());
                    return null;
                }).get(10, TimeUnit.SECONDS);
            } catch (Throwable e) {
                wrong.add("threw: " + e);
            } finally {
                BuilderMake.riseMillis = rise;
                LOGGER.info("builder any-mob GT: {}", wrong.isEmpty() ? "OK" : wrong);
                done[0] = true;
            }
        }, "builder-any-mob-gt");
        t.setDaemon(true);
        t.start();
        helper.onEachTick(() -> {
            if (done[0] && !wrong.isEmpty()) {
                throw com.moddingfromamod.testing.gt.GameTestCompat.assertion(String.join("; ", wrong));
            }
        });
        com.moddingfromamod.test.RealTime.succeedWhen(helper, () -> {
            helper.assertTrue(done[0], Component.literal("still making"));
            helper.assertTrue(wrong.isEmpty(), Component.literal(String.join("; ", wrong)));
        });
    }

    private static List<Fox> foxes(GameTestHelper helper, ServerPlayer p) {
        return helper.getLevel().getEntitiesOfClass(Fox.class, p.getBoundingBox().inflate(48));
    }
}
