package com.moddingfromamod.world;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * <b>A world module places a joining player before his client is told where he is</b>
 * ({@link WorldModule#beforeFirstPosition}, {@code mixin/PlayerFirstPositionMixin}). Drives the real
 * {@code PlayerList.placeNewPlayer}: a mock player is placed through it, exactly as a join is.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class FirstPositionGameTest {

    /**
     * The module moves him inside {@code placeNewPlayer}, before anything is sent: he has no connection yet, and he is
     * where the module put him once he is in. A module that throws does not stop the join.
     */
    @GameTest(template = "empty_test", batch = "firstPosition")   // pins the running world module: its own batch
    public static void aModuleMovesAJoiningPlayerBeforeHisClientIsTold(GameTestHelper helper) {
        MockPlayerNetwork.clearStaleMocks(helper);
        BlockPos target = helper.absolutePos(new BlockPos(2, 2, 2));
        boolean[] hadConnection = {true};
        int[] calls = {0};
        boolean[] fail = {false};
        WorldModuleHost.moduleForTest(new WorldModule() {
            @Override
            public String id() {
                return "gt_first_position";
            }

            @Override
            public Bases start(net.minecraft.server.MinecraftServer server) {
                return null;
            }

            @Override
            public void beforeFirstPosition(ServerPlayer player) {
                calls[0]++;
                if (fail[0]) {
                    throw new IllegalStateException("a module that breaks");
                }
                hadConnection[0] = player.connection != null;
                player.snapTo(target.getX() + 0.5, target.getY(), target.getZ() + 0.5, 0f, 0f);
            }
        });
        MockPlayerNetwork.afterTest(helper, () -> WorldModuleHost.moduleForTest(null)); // flake-hygiene: ok TODO(flake-hygiene) null resets the seam; give it a named resetForTest()
        ServerPlayer p = MockPlayerNetwork.inLevel(helper, "gtfirstpos");
        helper.assertTrue(calls[0] == 1, Component.literal("the hook ran once in placeNewPlayer: " + calls[0]));
        helper.assertFalse(hadConnection[0], Component.literal("he had no connection yet: nothing was sent before"));
        helper.assertTrue(p.blockPosition().equals(target),
                Component.literal("he is where the module put him: " + p.blockPosition() + " vs " + target));
        fail[0] = true;
        ServerPlayer q = MockPlayerNetwork.inLevel(helper, "gtfirstpos2");
        helper.assertTrue(calls[0] == 2 && q.connection != null,
                Component.literal("a module that throws: the join still went on"));
        helper.succeed();
    }
}
