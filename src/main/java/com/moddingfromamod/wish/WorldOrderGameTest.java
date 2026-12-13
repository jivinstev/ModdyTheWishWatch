package com.moddingfromamod.wish;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.wolf.Wolf;

/**
 * #452/#453: typed words that tell a creature already in the world what to do ("make that wolf guard me") find the
 * creature he means. "that wolf" names a KIND: a creature whose given name merely has the kind in it ("Noodle the
 * Wolf", another player's, further off) is one more wolf, not the one he named. Found on Bedrock (Gate BG
 * anim_guard_existing, 2026-12-12): the plain wolf six blocks in front of him was passed over for another player's
 * "Noodle the Wolf" twenty-four blocks away, and he was told it belongs to another player.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class WorldOrderGameTest {

    @GameTest(template = "empty_test", batch = "worldorder_kind", timeoutTicks = 100)
    public static void thatWolfIsTheWolfInFrontOfHimNotAnotherPlayersWolfNamedForItsKind(GameTestHelper helper) {
        ServerPlayer him = MockPlayerNetwork.inLevel(helper);
        BlockPos at = helper.absolutePos(new BlockPos(1, 1, 1));
        him.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        Wolf plain = helper.spawnWithNoFreeWill(net.minecraft.world.entity.EntityTypes.WOLF, new BlockPos(1, 1, 4));
        Wolf named = helper.spawnWithNoFreeWill(net.minecraft.world.entity.EntityTypes.WOLF, new BlockPos(1, 1, 12));
        named.setCustomName(Component.literal("Noodle the Wolf"));
        com.moddingfromamod.compat.Owners.set(named, UUID.fromString("00000000-0000-0000-0000-00000000a453"));
        MockPlayerNetwork.afterTest(helper, () -> {
            plain.discard();
            named.discard();
        });
        helper.runAfterDelay(2, () -> {
            Rewish.WorldOrder o = Rewish.worldOrder(him, "make that wolf guard me");
            helper.assertTrue(o != null, Component.literal("\"make that wolf guard me\" found no wolf at all"));
            helper.assertTrue(o.creature() == plain, Component.literal("\"that wolf\" picked "
                    + (o.creature() == named ? "another player's \"Noodle the Wolf\" (8 blocks further)" : o.creature())
                    + " over the plain wolf in front of him" + (o.refusal() == null ? "" : "; he was told: " + o.refusal())));
            helper.assertTrue(o.refusal() == null, Component.literal("he was refused: " + o.refusal()));
            helper.succeed();
        });
    }
}
