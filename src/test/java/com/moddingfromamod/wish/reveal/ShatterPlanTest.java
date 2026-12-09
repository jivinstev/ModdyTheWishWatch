package com.moddingfromamod.wish.reveal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The shatter death's sizes, stages and motion. */
class ShatterPlanTest {

    @Test
    void sizesFromTinyToGiant() {
        assertEquals(ShatterPlan.Tier.TINY, ShatterPlan.classify(0.4));
        assertEquals(ShatterPlan.Tier.MEDIUM, ShatterPlan.classify(1.8));
        assertEquals(ShatterPlan.Tier.GIANT, ShatterPlan.classify(3.0));
        assertEquals(ShatterPlan.Tier.GIANT, ShatterPlan.classify(40));
    }

    @Test
    void aTinyOnePopsIntoAFewPartsAndBigOnesAreCapped() {
        assertEquals(5, ShatterPlan.keep(ShatterPlan.Tier.TINY, 12));
        assertEquals(3, ShatterPlan.keep(ShatterPlan.Tier.TINY, 3));
        assertEquals(ShatterPlan.MAX_PARTS_MEDIUM, ShatterPlan.keep(ShatterPlan.Tier.MEDIUM, 200));
        assertEquals(ShatterPlan.MAX_PARTS_GIANT, ShatterPlan.keep(ShatterPlan.Tier.GIANT, 200));
        assertEquals(0, ShatterPlan.keep(ShatterPlan.Tier.GIANT, 0));
    }

    @Test
    void aGiantBreaksTopFirstInStagesOverAboutASecond() {
        int top = ShatterPlan.releaseTick(ShatterPlan.Tier.GIANT, 1.0);
        int feet = ShatterPlan.releaseTick(ShatterPlan.Tier.GIANT, 0.0);
        assertEquals(0, top, "the top goes first");
        assertTrue(feet > top, "the feet go last");
        assertTrue(feet <= 20, "all stages within a second");
        assertEquals(0, ShatterPlan.releaseTick(ShatterPlan.Tier.MEDIUM, 0.0), "a medium one comes apart at once");
        assertTrue(ShatterPlan.endTick(ShatterPlan.Tier.GIANT) <= 3 * 20, "every shatter is over within three seconds");
        assertTrue(ShatterPlan.endTick(ShatterPlan.Tier.TINY) < ShatterPlan.endTick(ShatterPlan.Tier.MEDIUM));
    }

    @Test
    void partsFlyOutwardAndUp() {
        double[] v = ShatterPlan.launch(ShatterPlan.Tier.MEDIUM, 1, 0.5, 0, 3);
        assertTrue(v[0] > 0 && Math.abs(v[2]) < 1e-9, "away from the middle, along its offset");
        assertTrue(v[1] > 0, "a kick up");
        double[] onAxis = ShatterPlan.launch(ShatterPlan.Tier.MEDIUM, 0, 1, 0, 3);
        assertTrue(Math.hypot(onAxis[0], onAxis[2]) > 0.05, "a part straight above still flies out");
        double[] again = ShatterPlan.launch(ShatterPlan.Tier.MEDIUM, 0, 1, 0, 3);
        assertEquals(onAxis[0], again[0], 0, "the same every time");
        double[] ax = ShatterPlan.axis(5);
        assertEquals(1, Math.sqrt(ax[0] * ax[0] + ax[1] * ax[1] + ax[2] * ax[2]), 1e-9);
    }

    @Test
    void aPartFallsBouncesAndSettlesNeverBelowTheFloor() {
        ShatterPlan.Part p = new ShatterPlan.Part(0, 2, 0, ShatterPlan.launch(ShatterPlan.Tier.MEDIUM, 1, 0, 0, 1));
        int hits = 0;
        for (int t = 0; t < ShatterPlan.life(ShatterPlan.Tier.MEDIUM); t += ShatterPlan.STEP) {
            if (ShatterPlan.step(p, ShatterPlan.Medium.AIR, 0, ShatterPlan.STEP)) {
                hits++;
            }
            assertTrue(p.y >= 0, "never through the floor");
        }
        assertTrue(hits >= 1, "it bounced");
        assertTrue(p.x > 0.5, "it scattered");
        assertTrue(p.settled(0) || Math.abs(p.vy) < 0.1, "it has come to rest by its fade");
    }

    @Test
    void inWaterPartsSinkSlowly() {
        ShatterPlan.Part air = new ShatterPlan.Part(0, 10, 0, new double[]{0, 0, 0});
        ShatterPlan.Part water = new ShatterPlan.Part(0, 10, 0, new double[]{0, 0, 0});
        ShatterPlan.step(air, ShatterPlan.Medium.AIR, -100, 20);
        ShatterPlan.step(water, ShatterPlan.Medium.WATER, -100, 20);
        assertTrue(10 - water.y < (10 - air.y) / 3, "water slows the fall: " + water.y + " vs " + air.y);
    }

    @Test
    void theFadeIsTheLastTicksOfALife() {
        int life = ShatterPlan.life(ShatterPlan.Tier.MEDIUM);
        assertTrue(!ShatterPlan.fading(ShatterPlan.Tier.MEDIUM, life - ShatterPlan.FADE - 1));
        assertTrue(ShatterPlan.fading(ShatterPlan.Tier.MEDIUM, life - ShatterPlan.FADE));
    }
}
