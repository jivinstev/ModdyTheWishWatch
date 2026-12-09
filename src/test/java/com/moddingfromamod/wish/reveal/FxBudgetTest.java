package com.moddingfromamod.wish.reveal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The shared speed budget of the Go somewhere ring and the shatter death. */
class FxBudgetTest {

    @Test
    void displaysAreGrantedUpToTheCapAndGivenBack() {
        FxBudget b = new FxBudget(30, 100);
        assertTrue(b.takeDisplays(28), "a whole ring fits");
        assertFalse(b.takeDisplays(28), "a second whole ring does not: it is all or none");
        assertEquals(2, b.grantDisplays(24), "a shatter gets what is left");
        assertEquals(0, b.grantDisplays(5), "nothing is left");
        b.giveBack(28);
        assertEquals(2, b.displays());
        b.giveBack(100);
        assertEquals(0, b.displays(), "never below zero");
    }

    @Test
    void particlesAreCappedPerTickAndTheCountStartsAgainEachTick() {
        FxBudget b = new FxBudget(10, 100);
        assertEquals(60, b.particles(7, 60));
        assertEquals(40, b.particles(7, 60), "the rest of tick 7's budget");
        assertEquals(0, b.particles(7, 1), "tick 7 is spent");
        assertEquals(60, b.particles(8, 60), "a new tick, a new budget");
    }

    @Test
    void theSharedBudgetHoldsFourRingsOrTwoGiantShatters() {
        assertTrue(FxBudget.MAX_DISPLAYS >= 4 * 2 * TravelPlan.RING_SEGMENTS, "four trips at once");
        assertTrue(FxBudget.MAX_DISPLAYS >= 2 * ShatterPlan.MAX_PARTS_GIANT, "two giant shatters at once");
        assertTrue(FxBudget.MAX_PARTICLES_PER_TICK <= 256, "the per-tick particle cap stays small");
    }
}
