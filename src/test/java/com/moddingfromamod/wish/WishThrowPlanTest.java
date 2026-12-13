package com.moddingfromamod.wish;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where a thrown wish is aimed, and when a library stack gets its use back (#203 step 4). */
class WishThrowPlanTest {

    /** A flat floor at y = 64: everything at or below is solid. */
    private static final WishAim.World FLOOR = new WishAim.World() {
        @Override
        public WishAim.Cell at(int x, int y, int z) {
            return y <= 64 ? WishAim.Cell.SOLID : WishAim.Cell.AIR;
        }

        @Override
        public int bottom() {
            return -64;
        }

        @Override
        public int top() {
            return 320;
        }
    };

    private static final WishAim.Snapshot ME = new WishAim.Snapshot(0.5, 65, 0.5, 66.6, 0f, 0f);

    @Test
    void aThrowOnTheFloorIsMadeOnTheFloorWhereItLanded() {
        WishAim.Spot s = WishAim.aim(ME, WishThrowPlan.onBlock(20, 64, 9, 0, 1, 0), FLOOR, true);
        assertEquals(20, s.x());
        assertEquals(65, s.y());
        assertEquals(9, s.z());
    }

    @Test
    void aThrowAgainstAWallIsMadeInFrontOfItSettledDown() {
        // the east face of a block at (30, 70, 0): the air in front is (31, 70, 0), settled onto the floor
        WishAim.Spot s = WishAim.aim(ME, WishThrowPlan.onBlock(30, 70, 0, 1, 0, 0), FLOOR, true);
        assertEquals(31, s.x());
        assertEquals(65, s.y());
    }

    @Test
    void aThrowThatHitsACreatureIsMadeWhereItStands() {
        WishAim.Hit h = WishThrowPlan.onEntity(12.7, 65.0, -3.2);
        assertEquals(12, h.x());
        assertEquals(64, h.y());
        assertEquals(-4, h.z());
        WishAim.Spot s = WishAim.aim(ME, h, FLOOR, true);
        assertEquals(65, s.y(), "on top of the block under its feet");
    }

    @Test
    void onlyALibraryStackGetsItsUseBackAndOnlyWhenNothingWasMade() {
        assertTrue(WishThrowPlan.giveBack(true, false));
        assertFalse(WishThrowPlan.giveBack(true, true));
        assertFalse(WishThrowPlan.giveBack(false, false), "a plain held wish is never spent by a throw");
        assertFalse(WishThrowPlan.giveBack(false, true));
    }
}
