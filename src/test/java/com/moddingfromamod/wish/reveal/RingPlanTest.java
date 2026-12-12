package com.moddingfromamod.wish.reveal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The shared dust shockwave ring (#3065): one radius decides it, its clock and its budget. */
class RingPlanTest {

    @Test
    void theRadiusIsKeptInRangeAndDecidesTheClass() {
        assertEquals(2, RingPlan.radius(0.5), 1e-9);
        assertEquals(20, RingPlan.radius(80), 1e-9);
        assertEquals(2, RingPlan.radius(Double.NaN), 1e-9);
        assertEquals(RingPlan.Size.SMALL, RingPlan.size(4));
        assertEquals(RingPlan.Size.MEDIUM, RingPlan.size(5));
        assertEquals(RingPlan.Size.MEDIUM, RingPlan.size(9.5));
        assertEquals(RingPlan.Size.LARGE, RingPlan.size(10));
        assertEquals(RingPlan.Size.LARGE, RingPlan.size(500));
        assertEquals(8, RingPlan.Size.SMALL.pieces);
        assertEquals(12, RingPlan.Size.MEDIUM.pieces);
        assertEquals(16, RingPlan.Size.LARGE.pieces);
    }

    @Test
    void theWaveRunsOutFastThenSlows() {
        double r = 10;
        assertEquals(3, RingPlan.waveRadius(r, 1), 1e-9, "starts at 30%");
        assertEquals(10, RingPlan.waveRadius(r, RingPlan.WAVE_END), 1e-9, "ends at the radius");
        double prevStep = Double.MAX_VALUE;
        for (int t = 2; t <= RingPlan.WAVE_END; t++) {
            double step = RingPlan.waveRadius(r, t) - RingPlan.waveRadius(r, t - 1);
            assertTrue(step > 0 && step < prevStep, "fast then slowing at " + t);
            prevStep = step;
        }
    }

    @Test
    void itIsOverInASecond() {
        assertTrue(RingPlan.WAVE_END < RingPlan.RISE_END + 7);
        assertTrue(RingPlan.RISE_END < RingPlan.DROP_END && RingPlan.DROP_END < RingPlan.END);
        assertTrue(RingPlan.END <= 20, "one second");
    }

    @Test
    void everyTickFitsOneHandoffsAllowance() {
        for (RingPlan.Size s : RingPlan.Size.values()) {
            assertTrue(RingPlan.waveParticles(s, true) <= PillarLook.MAX_PARTICLES_PER_TICK, s + " wave");
            assertTrue(RingPlan.impactParticles(s) <= PillarLook.MAX_PARTICLES_PER_TICK, s + " impact");
            assertTrue(s.pieces <= PillarLook.MAX_HANDOFF_DISPLAYS, s + " pieces");
            assertTrue(RingPlan.waveParticles(s, false) < RingPlan.waveParticles(s, true), "plain dust has no seam");
        }
        // the design's worst realistic case: a boss lands while three wished creatures stomp
        assertTrue(4 * RingPlan.Size.LARGE.pieces <= FxBudget.MAX_DISPLAYS);
        assertTrue(4 * RingPlan.waveParticles(RingPlan.Size.LARGE, true) <= FxBudget.MAX_PARTICLES_PER_TICK);
    }

    @Test
    void biggerIsLouderAndLower() {
        assertTrue(RingPlan.thudVolume(18) > RingPlan.thudVolume(3));
        assertTrue(RingPlan.thudPitch(18) < RingPlan.thudPitch(3));
    }

    @Test
    void ringsCloseInSpaceAndTimeAreOne() {
        assertTrue(RingPlan.merges(1.5, 4));
        assertFalse(RingPlan.merges(3.5, 4), "far enough apart: two rings");
        assertFalse(RingPlan.merges(1.5, RingPlan.MERGE_TICKS), "long enough apart: two rings");
        assertFalse(RingPlan.merges(1.5, -1));
    }

    @Test
    void piecesGoRoundTheWholeRing() {
        int n = RingPlan.Size.MEDIUM.pieces;
        double sx = 0, sz = 0;
        for (int i = 0; i < n; i++) {
            sx += Math.cos(RingPlan.pieceAngle(i, n));
            sz += Math.sin(RingPlan.pieceAngle(i, n));
        }
        assertTrue(Math.hypot(sx, sz) < n * 0.15, "spread round, not bunched on one side");
        assertTrue(RingPlan.apexOut(10) < 10 && RingPlan.apexUp(10) > 1);
    }

    @Test
    void itsCallersSizeItFromTheirOwnData() {
        assertTrue(RingPlan.lands(5.6, 4), "a giant golem dropping four blocks");
        assertFalse(RingPlan.lands(0.6, 30), "a wolf is never a shockwave");
        assertFalse(RingPlan.lands(5.6, 1), "a step down is not a landing");
        assertTrue(RingPlan.landingRadius(5.6, 10) > RingPlan.landingRadius(5.6, 3), "a longer fall rings wider");
        assertTrue(RingPlan.landingRadius(5.6, 40) == RingPlan.landingRadius(5.6, 20), "no wider past 20");
        assertTrue(RingPlan.landingRadius(30, 30) <= RingPlan.MAX_RADIUS);
        assertTrue(RingPlan.impactRadius(4) > 4, "past the crater's rim");
        assertEquals(5.5, RingPlan.slamRadius(5.5), 1e-9, "out to the slam's reach");
        assertTrue(RingPlan.assemblyRadius(12) > RingPlan.assemblyRadius(4));
    }
}
