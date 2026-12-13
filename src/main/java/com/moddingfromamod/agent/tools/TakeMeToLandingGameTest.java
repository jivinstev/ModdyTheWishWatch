package com.moddingfromamod.agent.tools;

import java.util.List;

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

/**
 * <b>A far place is landed on its surface, even when its chunk was not loaded</b> ({@link TakeMeToTool#landing}).
 *
 * <p>The bug: "take me to a woodland mansion" found one thousands of blocks off, in a chunk nobody had loaded, and
 * read the landing height from that chunk's empty heightmap: the bottom of the world. With the ring off he landed in
 * the bedrock at y −63; with it on, its safe-spot search put him in a cave near the bottom.
 *
 * <p>Here a far chunk gets a stone column much taller than the safe-spot climb (so the climb cannot hide the bug), is
 * let go until the server no longer has it, and then the landing is asked for: it must be on top of the column.
 */
@GameTestHolder(GateShards.DEFAULT)
public final class TakeMeToLandingGameTest {

    /** Well past the 24 blocks {@code safeSpotAbove} climbs. */
    private static final int COLUMN = 60;

    private TakeMeToLandingGameTest() {
    }

    @GameTest(template = "empty_test", batch = "takeMeToLanding", timeoutTicks = 1200)
    public static void aPlaceInAnUnloadedChunkIsLandedOnItsSurface(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos plot = helper.absolutePos(new BlockPos(1, 0, 1));
        BlockPos far = new BlockPos(plot.getX(), 0, plot.getZ() - 30_000);   // this test's own far column
        ChunkPos chunk = ChunkPos.containing(far);
        int bottom = level.getMinY() + 1;
        int[] topAt = {bottom + COLUMN};
        var mansion = new LocateTargets.Target("woodland_mansion", LocateTargets.Kind.STRUCTURE,
                List.of("minecraft:woodland_mansion"), "woodland mansion");
        BlockPos[] landed = new BlockPos[1];
        helper.startSequence()
                .thenExecute(() -> {
                    level.setChunkForced(chunk.x(), chunk.z(), true);
                    com.moddingfromamod.testing.MockPlayerNetwork.afterTest(helper,
                            () -> level.setChunkForced(chunk.x(), chunk.z(), false));
                    // The column's top must be the highest block there, above the test world's own ground: 26.3's
                    // test world is a desert of sandstone up to y 2 (its surface y 3), far above the old flat grass.
                    level.getChunk(chunk.x(), chunk.z());
                    int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                            far.getX(), far.getZ());
                    topAt[0] = Math.max(bottom + COLUMN, ground + 4);
                    int top = topAt[0];
                    for (int y = bottom; y < top; y++) {
                        level.setBlock(new BlockPos(far.getX(), y, far.getZ()), Blocks.STONE.defaultBlockState(), 2);
                    }
                    for (int y = top; y < top + 3; y++) {
                        level.setBlock(new BlockPos(far.getX(), y, far.getZ()), Blocks.AIR.defaultBlockState(), 2);
                    }
                    level.setChunkForced(chunk.x(), chunk.z(), false);   // let it go: nobody else is near it
                })
                .thenWaitUntil(() -> helper.assertTrue(!level.hasChunk(chunk.x(), chunk.z()),
                        Component.literal("the far chunk is still loaded")))
                .thenExecute(() -> {
                    landed[0] = TakeMeToTool.landing(level, new BlockPos(far.getX(), 0, far.getZ()), mansion);
                    int top = topAt[0];
                    helper.assertTrue(landed[0].getY() == top,
                            Component.literal("landed at y " + landed[0].getY() + ", not on the column's top at y " + top
                                    + " (the bottom of the world is y " + level.getMinY() + ")"));
                    helper.assertTrue(landed[0].getX() == far.getX() && landed[0].getZ() == far.getZ(),
                            Component.literal("landed beside the column: " + landed[0].toShortString()));
                })
                .thenSucceed();
    }
}
