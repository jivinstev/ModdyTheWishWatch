package com.moddingfromamod.agent.tools;

import java.util.HashMap;
import java.util.Map;

import com.moddingfromamod.item.LocateTargets;
import com.moddingfromamod.testing.GateShards;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * <b>An underground biome is landed in its caves, not on the ground above it</b> ({@link TakeMeToTool#landing}).
 *
 * <p>The bug: "take us to the Candy Cavity" (Alex's Caves) could not name the biome at all, and a biome found under
 * the surface was landed on the surface, which is some other biome. Here a block of stone hides a small cave off to
 * one side of where the search "found" the biome; the surface above is not that biome. He must land in the cave, on
 * its floor, and not on the stone's top.
 */
@GameTestHolder(GateShards.DEFAULT)
public final class TakeMeToCaveGameTest {

    private static final int SIZE = 15;

    private TakeMeToCaveGameTest() {
    }

    @GameTest(template = "empty_test", batch = "takeMeToCave", timeoutTicks = 200)
    public static void anUndergroundBiomeIsLandedInItsCave(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos plot = helper.absolutePos(new BlockPos(1, 0, 1));
        ChunkPos chunk = ChunkPos.containing(new BlockPos(plot.getX() - 30_000, 0, plot.getZ()));   // its own far chunk
        BlockPos base = new BlockPos(chunk.getMinBlockX(), level.getMinY() + 1, chunk.getMinBlockZ());
        Map<BlockPos, BlockState> was = new HashMap<>();
        level.setChunkForced(chunk.x(), chunk.z(), true);
        com.moddingfromamod.testing.MockPlayerNetwork.afterTest(helper, () -> {
            was.forEach((at, state) -> level.setBlock(at, state, 2));
            level.setChunkForced(chunk.x(), chunk.z(), false);
        });
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                for (int y = 0; y < SIZE; y++) {
                    BlockPos at = base.offset(x, y, z);
                    was.put(at, level.getBlockState(at));
                    level.setBlock(at, Blocks.STONE.defaultBlockState(), 2);
                }
            }
        }
        BlockPos floor = base.offset(10, 3, 4);   // the cave: 2 x 2 across, 2 high, over a stone floor
        for (int x = 0; x < 2; x++) {
            for (int z = 0; z < 2; z++) {
                for (int y = 1; y <= 2; y++) {
                    level.setBlock(floor.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
                }
            }
        }
        BlockPos found = base.offset(6, 2, 6);   // inside the rock, as the biome search's samples often are
        // A biome this world does not have: never the surface's, so the landing must treat it as underground.
        LocateTargets.Target cavity = LocateTargets.biomeTarget("moddingfromamod:test_candy_cavity");
        BlockPos landed = TakeMeToTool.landing(level, found, cavity);
        int top = base.getY() + SIZE;
        helper.assertTrue(landed.getY() < top,
                Component.literal("landed on the surface at y " + landed.getY() + ", not in the cave below y " + top));
        helper.assertTrue(landed.getX() - floor.getX() >= 0 && landed.getX() - floor.getX() < 2
                        && landed.getZ() - floor.getZ() >= 0 && landed.getZ() - floor.getZ() < 2
                        && landed.getY() == floor.getY() + 1,
                Component.literal("landed at " + landed.toShortString() + ", not on the cave's floor at "
                        + floor.above().toShortString()));
        helper.succeed();
    }
}
