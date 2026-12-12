package com.moddingfromamod.wish.reveal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The boss entrance (#3063): who is big, from the game's data; its sizes; its clock; its budget. */
class BossPlanTest {

    @Test
    void bigIsTheGamesBossSignalOrTheSizeItStands() {
        assertTrue(BossPlan.big(true, 0.9, 2.9), "a warden: a boss by its health");
        assertTrue(BossPlan.big(true, 0.9, 3.5), "a wither: in c:bosses");
        assertTrue(BossPlan.big(false, 1.4 * 4, 2.7 * 4), "an iron golem at scale 4");
        assertTrue(BossPlan.big(false, 3.0, 1), "a very wide one");
        assertFalse(BossPlan.big(false, 1.4, 2.7), "a plain iron golem");
        assertFalse(BossPlan.big(false, 1.95, 2.2), "a ravager");
        assertFalse(BossPlan.big(false, 2.0, 2.0), "an elder guardian is not big (80 health, 2 blocks)");
    }

    @Test
    void sizesComeFromTheCreature() {
        assertEquals(6, Math.round(BossPlan.radius(0.9, 2.9)), "a warden");
        assertEquals(20, BossPlan.radius(16, 8), 1e-9, "an ender dragon, capped");
        assertEquals(18, Math.round(BossPlan.radius(5.6, 10.8)), "an iron golem at scale 4");
        assertEquals(5, BossPlan.radius(0.1, 0.1), 1e-9, "never under 5");
        assertEquals(10, BossPlan.radius(0.9, 2.9, 7), 1e-9, "several creatures: the ring covers their spread");
        assertEquals(3, BossPlan.depth(2.9, BossPlan.Mode.GROUND), 1e-9, "a warden rises 3");
        assertEquals(8, BossPlan.depth(10.8, BossPlan.Mode.GROUND), 1e-9, "a giant rises at most 8");
        assertEquals(8, BossPlan.depth(3.5, BossPlan.Mode.AIR), 1e-9, "a wither comes down 8");
        assertEquals(12, BossPlan.depth(30, BossPlan.Mode.AIR), 1e-9, "a flier at most 12");
        assertEquals(2, BossPlan.depth(0.5, BossPlan.Mode.WATER), 1e-9);
    }

    @Test
    void theModeIsWhatItIs() {
        assertEquals(BossPlan.Mode.AIR, BossPlan.mode(true, false, false));
        assertEquals(BossPlan.Mode.AIR, BossPlan.mode(true, false, true), "a flier over water still comes down");
        assertEquals(BossPlan.Mode.WATER, BossPlan.mode(false, true, false));
        assertEquals(BossPlan.Mode.WATER, BossPlan.mode(false, false, true));
        assertEquals(BossPlan.Mode.GROUND, BossPlan.mode(false, false, false));
    }

    @Test
    void itRisesSmoothlyAndLandsOnItsSpot() {
        double d = 3;
        assertEquals(-d, BossPlan.offset(d, BossPlan.Mode.GROUND, 0), 1e-9, "under the ground until it rises");
        assertEquals(-d, BossPlan.offset(d, BossPlan.Mode.GROUND, BossPlan.RISE), 1e-9);
        assertEquals(0, BossPlan.offset(d, BossPlan.Mode.GROUND, BossPlan.LAND), 1e-9, "on its spot when it lands");
        assertEquals(d, BossPlan.offset(d, BossPlan.Mode.AIR, BossPlan.RISE), 1e-9, "a flier comes down from above");
        double prev = BossPlan.offset(d, BossPlan.Mode.GROUND, BossPlan.RISE);
        for (int t = BossPlan.RISE + 1; t <= BossPlan.LAND; t++) {
            double now = BossPlan.offset(d, BossPlan.Mode.GROUND, t);
            assertTrue(now >= prev, "never sinks back at " + t);
            assertTrue(now - prev < d / 6, "no jump at " + t);
            prev = now;
        }
    }

    @Test
    void theBeatsComeInOrderAndTheTilesSlideOut() {
        assertTrue(BossPlan.RUMBLE < BossPlan.RING && BossPlan.RING < BossPlan.RISE && BossPlan.RISE < BossPlan.LAND);
        assertTrue(BossPlan.END >= BossPlan.LAND + RingPlan.END, "the ring plays out before it is over");
        assertTrue((PillarLook.COMMIT_TICKS + BossPlan.LAND) < SummonWatch.MAX_HIDDEN, "it lands before a hidden mob is shown anyway");
        assertEquals(0, BossPlan.tileOut(6, BossPlan.RING), 1e-9);
        assertEquals(6, BossPlan.tileOut(6, BossPlan.RISE), 1e-9);
        assertEquals(16, BossPlan.tiles(5));
        assertEquals(24, BossPlan.tiles(6));
        assertTrue(BossPlan.tileSize(20) <= 3 && BossPlan.tileSize(5) >= 1);
    }

    @Test
    void anEntranceFitsOneHandoffsAllowance() {
        for (double r = 5; r <= 20; r += 0.5) {
            assertTrue(BossPlan.peakDisplays(r) <= PillarLook.MAX_HANDOFF_DISPLAYS, "radius " + r);
            assertTrue(BossPlan.PEBBLES <= BossPlan.tiles(r));
        }
        assertEquals(40, BossPlan.peakDisplays(20), "the design's 40 at the peak");
    }
}
