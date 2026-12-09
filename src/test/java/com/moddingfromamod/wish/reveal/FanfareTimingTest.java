package com.moddingfromamod.wish.reveal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The feel of a served wish's fanfare, decided here rather than in play. */
class FanfareTimingTest {

    @Test
    void theWholeMomentIsAboutFourSeconds() {
        // The owner's budget: the slowest reveal (a creature's summon, climax at 44) after the full
        // rise lands its creature within five seconds of the tap, and never before the reveal.
        for (Reveals.Look look : Reveals.Look.values()) {
            int total = FanfareTiming.rise(false, false) + FanfareTiming.climax(look);
            assertTrue(total <= 5 * 20, look + " takes " + total + " ticks from tap to arrival");
        }
        assertTrue(FanfareTiming.rise(false, false) >= 3 * 20, "the classic full rise keeps its three beats");
    }

    @Test
    void aServedWishIsTheApprenticesAndRisesInHisTime() {
        // owner 2026-12-10: a served wish draws the Apprentice's snap, so it waits his 1 s, as a make does
        assertEquals(FanfareTiming.APPRENTICE_RISE, FanfareTiming.rise(false, true));
        assertEquals(FanfareTiming.makeRiseMillis(-1, true), FanfareTiming.rise(false, true) * 50L,
                "a served wish and a Builder or Apprentice make rise alike");
        assertEquals(FanfareTiming.makeRiseMillis(-1, false), FanfareTiming.rise(false, false) * 50L,
                "and alike under the kill switch");
        assertTrue(FanfareTiming.rise(true, true) <= FanfareTiming.rise(false, true), "a second tap is never slower");
        float last = -1;
        int changes = 0;
        for (int age = 0; age <= FanfareTiming.APPRENTICE_RISE; age++) {
            float f = FanfareTiming.fraction(age, false, true);
            assertTrue(f >= last, "the helix never shrinks");
            if (f != last) {
                changes++;
            }
            last = f;
        }
        assertEquals(1f, last, "whole by the reveal");
        assertEquals(4, changes, "still three beats, only quicker");
    }

    @Test
    void aSecondTapIsQuick() {
        assertTrue(FanfareTiming.rise(true, false) <= 20 && FanfareTiming.rise(true, true) <= 20,
                "the quick pillar is under a second");
        assertTrue(FanfareTiming.quick(true, -1), "another on its way: quick");
        assertTrue(FanfareTiming.quick(false, 10), "the last revealed half a second ago: quick");
        assertFalse(FanfareTiming.quick(false, FanfareTiming.QUICK_WINDOW), "long enough ago: full");
        assertFalse(FanfareTiming.quick(false, -1), "the first tap: full");
    }

    @Test
    void theHelixClimbsInThreeBeatsAndIsWholeAtTheReveal() {
        float last = -1;
        int changes = 0;
        for (int age = 0; age <= FanfareTiming.FULL_RISE; age++) {
            float f = FanfareTiming.fraction(age, false, false);
            assertTrue(f >= last, "the helix never shrinks");
            if (f != last) {
                changes++;
            }
            last = f;
        }
        assertEquals(1f, last, "whole by the reveal");
        assertEquals(4, changes, "0, a third, two thirds, whole");
        assertEquals(1f, FanfareTiming.fraction(FanfareTiming.QUICK_RISE, true, false));
        assertEquals(1f, FanfareTiming.fraction(FanfareTiming.QUICK_RISE, true, true));
    }

    @Test
    void theThingArrivesAtTheClimaxNotBefore() {
        // Each climax sits inside its reveal: after the start and no later than its flash.
        assertTrue(FanfareTiming.climax(Reveals.Look.CREATURE) >= 30 && FanfareTiming.climax(Reveals.Look.CREATURE) <= 50);
        assertTrue(FanfareTiming.climax(Reveals.Look.EVENT) <= 24);
        // The frame flashes at Frame.TICKS - 6 = 20; the picture appears in the flash, not after it.
        assertTrue(FanfareTiming.climax(Reveals.Look.PICTURE) >= 14 && FanfareTiming.climax(Reveals.Look.PICTURE) <= 20);
        assertEquals(0, FanfareTiming.climax(null), "a building goes up at once: the whirlwind is its moment");
    }

    @Test
    void everythingLandsInFrontOfHimAndABuildingFurther() {
        for (Reveals.Look look : Reveals.Look.values()) {
            assertTrue(FanfareTiming.forward(look) >= 3 && FanfareTiming.forward(look) <= 8, look.name());
        }
        assertEquals(12, FanfareTiming.forward(null), "where wishbuild has always placed a building");
    }

    @Test
    void anApprenticeMakeRisesInAboutASecondAndTheClassicPillarKeepsItsThreeBeats() {
        assertEquals(1000, FanfareTiming.makeRiseMillis(-1, true), "the evolved pillar: the Apprentice's quick look");
        assertEquals(FanfareTiming.FULL_RISE * 50L, FanfareTiming.makeRiseMillis(-1, false), "the kill switch: as before");
        assertEquals(0, FanfareTiming.makeRiseMillis(0, true), "a test's own setting wins");
        org.junit.jupiter.api.Assertions.assertTrue(
                FanfareTiming.APPRENTICE_RISE * 50L > PillarLook.snapRingTick(PillarLook.APP_RINGS - 1) * 50L,
                "the make waits until his three rings are on");
    }
}
