package com.moddingfromamod.testing;

import com.moddingfromamod.wishbuilder.BuilderMake;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

/**
 * <b>This test's players make without the pillar's rise, until the test ends</b> (passed, failed or timed out).
 *
 * <p>For a test that is not about the look: its makes land at once instead of after the pillar's second. The skip is
 * per player ({@link BuilderMake#noRiseForTest}), so a neighbour test's makes keep their rise, their pillar and their
 * reveal. It used to be one process-wide number each test saved, set to 0 and put back; two overlapping tests restored
 * each other's 0, the rise stayed off for the rest of the run, and every later reveal test waited out its timeout.
 *
 * <p>Call it once the player exists and before its first make.
 */
public final class NoRiseForTest {
    private NoRiseForTest() {
    }

    /** These players' makes skip the rise until this test ends. */
    public static void forPlayer(GameTestHelper helper, ServerPlayer... players) {
        for (ServerPlayer p : players) {
            var id = p.getUUID();
            BuilderMake.noRiseForTest(id);
            MockPlayerNetwork.afterTest(helper, () -> BuilderMake.riseAgainForTest(id));
        }
    }
}
