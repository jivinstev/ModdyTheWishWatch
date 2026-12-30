package com.moddingfromamod.species.mesh.draw;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Gate A: J4's pose ring (docs/MESH_CREATURES.md; plan A5, "J4 ring encoding, leapfrog"). The shader reads these
 * values back with the layout written down in {@link J4Ring}; this test reads them back the same way, so a change to
 * the encoding that the shader would misread goes red here first.
 */
class J4RingTest {

    /** {@code n} six-bit values from {@code v[at]}, lowest first (the shader's read). */
    private static long get(int[] v, int at, int n) {
        long x = 0;
        for (int k = n - 1; k >= 0; k--) {
            x = (x << 6) | v[at + k];
        }
        return x;
    }

    private static double[] pose(double x, double y, double z, double heading, double roll, double hurt,
                                 double... swings) {
        double[] p = new double[6 + swings.length];
        p[0] = x;
        p[1] = y;
        p[2] = z;
        p[3] = heading;
        p[4] = roll;
        p[5] = hurt;
        System.arraycopy(swings, 0, p, 6, swings.length);
        return p;
    }

    @Test
    void anEntryReadsBackAsThePose() {
        double[] p = pose(105.25, 64.5, -30.125, Math.PI / 2, -Math.PI / 4, 7, 0.5, -1.0);
        int[] e = J4Ring.entry(24005L, p, new int[]{2, 3}, 100, 64, -30);
        assertEquals(J4Ring.ENTRY, e.length);
        for (int v : e) {
            assertTrue(v >= 0 && v < 64, "every value fits a pixel's six bits: " + v);
        }
        assertEquals(5, get(e, 0, 3), "game time mod 24000");
        assertEquals(5.25, (get(e, 3, 3) - (1 << 17)) / 4096.0, 1e-9, "x relative to the frame");
        assertEquals(0.5, (get(e, 6, 3) - (1 << 17)) / 4096.0, 1e-9, "y relative to the frame");
        assertEquals(-0.125, (get(e, 9, 3) - (1 << 17)) / 4096.0, 1e-9, "z relative to the frame");
        assertEquals(1024, get(e, 12, 2), "a quarter turn of heading");
        assertEquals(2048 - 512, get(e, 14, 2), "roll -pi/4");
        assertEquals(7, e[16], "hurt");
        assertEquals(Math.round(0.5 / Math.PI * 2048) + 2048, get(e, 17, 2), "part 0's swing");
        assertEquals(2, e[19], "part 0's axis");
        assertEquals(Math.round(-1.0 / Math.PI * 2048) + 2048, get(e, 20, 2), "part 1's swing");
        assertEquals(3, e[22], "part 1's axis");
        assertEquals(0, get(e, 23, 3), "no part 2: zeros");
    }

    @Test
    void outOfRangeValuesAreClampedOrWrappedNotSpilled() {
        int[] e = J4Ring.entry(-1L, pose(0, 0, 0, -Math.PI / 2, 9, 40, 9, -9), null, 0, 0, 0);
        assertEquals(23999, get(e, 0, 3), "time before 0 wraps");
        assertEquals(3072, get(e, 12, 2), "a negative heading wraps to a full turn");
        assertEquals(4095, get(e, 14, 2), "roll past pi clamps");
        assertEquals(15, e[16], "hurt past 15 clamps");
        assertEquals(4095, get(e, 17, 2));
        assertEquals(0, get(e, 20, 2));
        assertEquals(0, e[19], "no selectors: 0");
    }

    @Test
    void onlyEightPartsFitAnEntry() {
        double[] swings = new double[12];
        java.util.Arrays.fill(swings, 1.0);
        int[] e = J4Ring.entry(0, pose(0, 0, 0, 0, 0, 0, swings), null, 0, 0, 0);
        assertTrue(19 + 3 * (J4Ring.PARTS - 1) < J4Ring.ENTRY, "the last part's selector is inside the entry");
        assertTrue(get(e, 17 + 3 * 7, 2) > 2048, "part 7 is there");
        assertEquals(0, e[J4Ring.ENTRY - 1], "and a ninth part is not written past it");
    }

    @Test
    void aNullPoseIsAllZeros() {
        assertArrayEquals(new int[J4Ring.ENTRY], J4Ring.entry(5, null, null, 1, 2, 3));
    }

    @Test
    void theRingsEntriesTileItsRowsWithoutOverlap() {
        Set<Integer> used = new HashSet<>();
        for (int k = 0; k < J4Ring.RING; k++) {
            int at = J4Ring.offsetInRows(k);
            assertEquals((J4Ring.row(k) - J4Ring.FIRST_ROW) * 128 + J4Ring.column(k), at,
                    "a whole-ring write and a one-entry patch put entry " + k + " in the same place");
            assertTrue(J4Ring.column(k) + J4Ring.ENTRY <= 128, "entry " + k + " stays in its row");
            assertTrue(J4Ring.row(k) < J4Ring.FIRST_ROW + J4Ring.ROWS, "entry " + k + " is in the ring's rows");
            for (int i = 0; i < J4Ring.ENTRY; i++) {
                assertTrue(used.add(at + i), "entry " + k + " overlaps another at " + (at + i));
            }
        }
        assertTrue(J4Ring.FIRST_ROW > 0, "row 0 holds the map's header (format, the shown flag at pixel 4)");
    }

    @Test
    void eachTickHasItsSlot() {
        assertEquals(0, J4Ring.slot(8));
        assertEquals(7, J4Ring.slot(-1));
        assertEquals(J4Ring.slot(100), J4Ring.slot(100 + J4Ring.RING));
    }

    @Test
    void theTwoSetsLeapfrog() {
        assertEquals(0, J4Ring.reanchor(-1, 0), "the first pose shows set 0");
        assertEquals(-1, J4Ring.reanchor(0, J4Ring.MOVE_AT), "within reach of its frame: stays");
        assertEquals(1, J4Ring.reanchor(0, J4Ring.MOVE_AT + 0.01), "walked away: the other set");
        assertEquals(0, J4Ring.reanchor(1, 3.0), "and back again");
    }
}
