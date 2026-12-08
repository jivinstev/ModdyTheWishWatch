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
 * #3043 A7: a Go-to make to another dimension, made through the Builder's own menus and {@link BuilderMake#run} with
 * the real tools. "The Nether" lands him in the Nether on ground he can stand on (not in lava, not in a wall), and "the
 * Overworld" brings him back.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class BuilderGoToGameTest {

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(ModdingFromAModMod.MODID);

    private BuilderGoToGameTest() {
    }

    @GameTest(template = "empty_test", batch = "builderGoTo", timeoutTicks = 60000)
    public static void aTripToTheNetherAndBack(GameTestHelper helper) {
        BuilderAllowlist allow = BuilderAllowlist.REVIEWED;
        ServerPlayer p = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, "gtgoto");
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
                BuilderFlow f = new BuilderFlow(allow, LibraryPresets.SHIPPED);
                f.press("go_to");
                if (f.step() != BuilderFlow.Step.GO_WHERE) {
                    wrong.add("Go somewhere opened on " + f.step());
                    return;
                }
                f.press(BuilderGoTo.DIM + "minecraft:the_nether");
                BuilderSpec nether = f.spec(Map.of());
                if (!allow.problems(nether).isEmpty()) {
                    wrong.add("the reviewed list refuses the Nether: " + allow.problems(nether));
                    return;
                }
                if (!make(server, p, nether, allow, wrong)) {
                    return;
                }
                BuilderAbilityGameTest.onServer(server, () -> {
                    if (p.level().dimension() != Level.NETHER) {
                        wrong.add("he is in " + p.level().dimension().identifier() + ", not the Nether");
                        return null;
                    }
                    BlockPos feet = p.blockPosition();
                    var level = p.level();
                    if (!level.getBlockState(feet).isAir() || !level.getBlockState(feet.above()).isAir()) {
                        wrong.add("he stands inside a block at " + feet.toShortString());
                    }
                    if (!level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), net.minecraft.core.Direction.UP)) {
                        wrong.add("no ground under him at " + feet.toShortString());
                    }
                    if (!level.getFluidState(feet).isEmpty() || !level.getFluidState(feet.below()).isEmpty()) {
                        wrong.add("he landed in lava at " + feet.toShortString());
                    }
                    return null;
                }).get(10, TimeUnit.SECONDS);
                if (!wrong.isEmpty()) {
                    return;
                }
                // ...and back home
                BuilderSpec home = BuilderSpec.read(com.google.gson.JsonParser.parseString(
                        "{\"builder\":1,\"kind\":\"go_to\",\"from\":\"dimension:minecraft:overworld\"}").getAsJsonObject());
                if (!make(server, p, home, allow, wrong)) {
                    return;
                }
                Level back = BuilderAbilityGameTest.onServer(server, () -> (Level) p.level()).get(10, TimeUnit.SECONDS);
                if (back.dimension() != Level.OVERWORLD) {
                    wrong.add("the Overworld make left him in " + back.dimension().identifier());
                }
            } catch (Throwable e) {
                wrong.add("threw: " + e);
            } finally {
                BuilderMake.riseMillis = rise;
                LOGGER.info("builder go-to GT: {}", wrong.isEmpty() ? "OK" : wrong);
                done[0] = true;
            }
        }, "builder-go-to-gt");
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

    private static boolean make(net.minecraft.server.MinecraftServer server, ServerPlayer p, BuilderSpec spec,
                                BuilderAllowlist allow, List<String> wrong) throws Exception {
        BuilderMake.Result r = BuilderAbilityGameTest.onServer(server, () -> BuilderMake.run(server, BuilderMake.Who.of(p),
                spec, allow, BuilderAbilityGameTest.protocol(), false, false))
                .get(120, TimeUnit.SECONDS).get(120, TimeUnit.SECONDS);
        if (r.outcome() != BuilderMake.Outcome.MADE) {
            wrong.add(spec.from() + " was not made: " + r.outcome() + " " + r.detail() + " " + r.calls());
            return false;
        }
        return true;
    }
}
