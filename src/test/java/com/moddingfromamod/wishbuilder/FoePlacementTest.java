package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Gate A: <b>the foe a fight test stands beside a creature is inside the plot</b>, wherever in the plot the creature
 * has wandered ({@code BuilderFightsGameTest.foeX}). Set 3 blocks east of a creature standing at x 6 or more of a
 * 9-wide plot, it stood inside the plot's barrier wall, where no path reaches: the creature chased a goal on the
 * roof and never hit it.
 */
class FoePlacementTest {

    /** A test plot 9 blocks wide, as {@code empty_test} is, somewhere far out. */
    static final double MIN = 14_831_184;
    static final double MAX = MIN + 9;

    @Test
    void theFoeIsInsideThePlotAndThreeBlocksOffWhereverTheCreatureStands() {
        for (double x = MIN + 0.3; x <= MAX - 0.3; x += 0.05) {
            double foe = BuilderFightsGameTest.foeX(x, MIN, MAX);
            assertTrue(foe - BuilderFightsGameTest.FOE_HALF_WIDTH >= MIN
                            && foe + BuilderFightsGameTest.FOE_HALF_WIDTH <= MAX,
                    String.format("a creature at plot x %.2f had its foe set at %.2f, outside 0 to 9", x - MIN, foe - MIN));
            double off = Math.abs(foe - x);
            assertTrue(off >= 2.0 && off <= 4.0,
                    String.format("a creature at plot x %.2f had its foe %.2f blocks off", x - MIN, off));
        }
    }

    @Test
    void eastAsBeforeWhileThereIsRoom() {
        assertEquals(MIN + 4.95, BuilderFightsGameTest.foeX(MIN + 1.5, MIN, MAX), 1e-9);
        // the red: at x 6.3 the old east foe was at 9.95, inside the wall; now 3 west
        assertEquals(MIN + 3.05, BuilderFightsGameTest.foeX(MIN + 6.3, MIN, MAX), 1e-9);
    }
}
