package com.moddingfromamod.wish;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A long piece of work inside one step (a detailed creature) shows what it is really doing on the bar, fills within that
 * step, and gives the bar back to the plan when it is over.
 */
class WishPlanDetourTest {

    private static WishPlan plan() {
        WishPlan p = WishPlan.of(List.of("Dreaming up your dragon", "Sculpting your dragon", "Finishing"));
        p.startStep(2);
        return p;
    }

    @Test
    void theBarReadsTheDetourAndFillsWithinTheStep() {
        WishPlan p = plan();
        assertEquals("Sculpting your dragon (2 of 3)", p.progressLabel(""));
        float before = p.fraction();
        p.detour("Teaching your dragon to walk...", 0.5f);
        assertTrue(p.detouring());
        assertEquals("Teaching your dragon to walk...", p.progressLabel(""));
        assertEquals("Teaching your dragon to walk...", p.shownLabel());
        assertTrue(p.fraction() > before, "it moves while the work runs");
        p.detour("Almost", 1f);
        assertTrue(p.fraction() < 2f / 3, "never past its own step: the step is not done until the next starts");
    }

    @Test
    void itNeverMovesBackwards() {
        WishPlan p = plan();
        p.detour("Sculpting...", 0.6f);
        float at = p.fraction();
        p.detour("Sculpting...", 0.2f);
        assertEquals(at, p.fraction(), 1e-6);
        p.detour("", 0.8f);
        assertEquals("Sculpting...", p.shownLabel(), "blank words keep the last");
        assertTrue(p.fraction() > at);
    }

    @Test
    void itReconvergesWithThePlan() {
        WishPlan p = plan();
        float before = p.fraction();
        p.detour("Imagining your dragon...", 0.4f);
        p.endDetour();
        assertFalse(p.detouring());
        assertEquals("Sculpting your dragon (2 of 3)", p.progressLabel(""));
        assertEquals(before, p.fraction(), 1e-6);
        p.detour("Bringing your dragon into Minecraft...", 0.9f);
        p.startStep(3);
        assertEquals("Finishing (3 of 3)", p.progressLabel(""), "the plan moving on ends the detour");
        p.detour("Again", 0.5f);
        p.markComplete();
        assertEquals(1f, p.fraction(), 1e-6);
    }

    @Test
    void blankWordsStartNoDetour() {
        WishPlan p = plan();
        p.detour("  ", 0.5f);
        assertFalse(p.detouring());
    }
}
