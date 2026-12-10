package com.moddingfromamod.wish.reveal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.moddingfromamod.event.EventOrigin.Family;
import org.junit.jupiter.api.Test;

/** The event build-up's shapes, size, clock and budget, decided without a game. */
class BuildUpTest {

    private static double flat(double[] q) {
        return Math.hypot(q[0], q[2]);
    }

    @Test
    void theRingsCloseInOnThePointAndEachFamilyHasItsOwnShape() {
        for (Family f : new Family[] {Family.SKY, Family.GROUND, Family.VORTEX}) {
            for (int j = 0; j < BuildUp.RINGS; j++) {
                for (int i = 0; i < BuildUp.RING_PANES; i++) {
                    assertTrue(flat(BuildUp.ring(f, j, i, 0)) > 5, f + ": ring " + j + " starts out wide");
                    assertTrue(flat(BuildUp.ring(f, j, i, BuildUp.GATHER)) < 0.6, f + ": and ends at the point");
                    assertTrue(flat(BuildUp.ring(f, j, i, BuildUp.GATHER / 2)) < flat(BuildUp.ring(f, j, i, 2)),
                            f + ": travelling inward");
                    assertTrue(flat(BuildUp.ringOut(f, j, i)) > flat(BuildUp.ring(f, j, i, 0)), f + ": the pulse flies out");
                }
            }
        }
        // sky: wider, bobbing; ground: flat on the ground; vortex: the second ring climbs into a funnel
        assertTrue(flat(BuildUp.ring(Family.SKY, 0, 0, 0)) > flat(BuildUp.ring(Family.GROUND, 0, 0, 0)));
        assertTrue(BuildUp.ring(Family.SKY, 0, 0, BuildUp.GATHER / 2)[1] > 0.2, "a sky ring bobs");
        for (int t = 0; t <= BuildUp.GATHER; t += 6) {
            assertEquals(0.05, BuildUp.ring(Family.GROUND, 1, 3, t)[1], 1e-9, "a ground ring lies on the ground");
            assertEquals(0.05, BuildUp.ring(Family.VORTEX, 0, 3, t)[1], 1e-9, "a vortex's first ring too");
        }
        assertTrue(BuildUp.ring(Family.VORTEX, 1, 3, BuildUp.GATHER)[1] > 2, "its second ring climbs");
        // a vortex's rings turn a whole turn together; the sky's counter-turn
        double a0 = Math.atan2(BuildUp.ring(Family.VORTEX, 0, 0, 0)[2], BuildUp.ring(Family.VORTEX, 0, 0, 0)[0]);
        double a1 = Math.atan2(BuildUp.ring(Family.VORTEX, 0, 0, BuildUp.GATHER)[2],
                BuildUp.ring(Family.VORTEX, 0, 0, BuildUp.GATHER)[0]);
        assertEquals(0, Math.sin(a1 - a0), 1e-6, "a whole turn");
    }

    @Test
    void theSeasWallStandsAcrossTheWavesWidthToItsHeight() {
        double width = 40, height = 9;
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE, tallest = 0;
        for (int i = 0; i < BuildUp.SEA_POSTS; i++) {
            double[] start = BuildUp.post(0, i, 0, width, height, 1.8);
            assertTrue(start[2] < 0.1, "a post starts flat on the ground");
            double[] up = BuildUp.post(0, i, BuildUp.GATHER, width, height, 1.8);
            lo = Math.min(lo, up[0]);
            hi = Math.max(hi, up[0]);
            tallest = Math.max(tallest, up[2]);
            assertTrue(up[2] >= height * 0.5, "at full height a post is near the wave's height: " + up[2]);
            assertEquals(0, up[1], 1e-9, "the front row stands on the line");
            assertTrue(BuildUp.post(1, i, BuildUp.GATHER, width, height, 1.8)[1] < 0, "the back row stands behind it");
        }
        assertTrue(hi - lo >= width * 0.7, "the wall spans the wave's width: " + (hi - lo));
        assertTrue(tallest <= height * 1.01 + 0.05, "no taller than the wave");
    }

    @Test
    void everywhereClosesAtEachPlayersFeetAndFliesOut() {
        for (int i = 0; i < BuildUp.FEET_PANES; i++) {
            assertTrue(flat(BuildUp.feet(i, 0, false)) > 3, "starts out");
            assertTrue(flat(BuildUp.feet(i, BuildUp.GATHER, false)) < 0.8, "tight at his feet");
            assertEquals(6, flat(BuildUp.feet(i, BuildUp.GATHER, true)), 1e-9, "the pulse flies out");
        }
        assertEquals(1, BuildUp.feetRings(0), "nobody near: one ring at the spot");
        assertEquals(BuildUp.MAX_PLAYERS, BuildUp.feetRings(20), "at most four players");
    }

    @Test
    void itIsAsBigAsItsEventLikeTheRippleWas() {
        assertEquals(PillarLook.rippleScale(0), BuildUp.scale(0), 1e-9);
        assertEquals(1, BuildUp.scale(3), 1e-9, "a meteor's: 1x");
        assertEquals(PillarLook.rippleScale(16), BuildUp.scale(16), 1e-9, "a wave's: its own");
        assertTrue(BuildUp.scale(18) >= 2 - 1e-9, "a gigantic tornado's: 2x");
        assertEquals(2.6, BuildUp.scale(500), 1e-9, "capped");
    }

    @Test
    void everyFamilyFitsTheHandoffsBudget() {
        for (Family f : Family.values()) {
            int d = BuildUp.displays(f, 99);
            assertTrue(d > 0, f + " draws something");
            // under a pillar the bolt and beam are gone before the build-up starts
            assertTrue(d <= PillarLook.MAX_HANDOFF_DISPLAYS, f + ": " + d + " displays, over a handoff's cap");
        }
        assertEquals(25, BuildUp.displays(Family.SKY, 0));
        assertEquals(24, BuildUp.displays(Family.SEA, 0));
        assertEquals(32, BuildUp.displays(Family.EVERYWHERE, 4));
        // its busiest gather step sends one or two particles a pane, within a handoff's own allowance
        assertTrue(BuildUp.RINGS * BuildUp.RING_PANES <= PillarLook.MAX_PARTICLES_PER_TICK);
        assertTrue(2 * BuildUp.SEA_ROWS * BuildUp.SEA_POSTS <= PillarLook.MAX_PARTICLES_PER_TICK);
        assertTrue(BuildUp.GATHER < BuildUp.PULSE && BuildUp.PULSE < BuildUp.FADE && BuildUp.FADE < BuildUp.END);
    }

    @Test
    void theHumRises() {
        assertTrue(BuildUp.humPitch(BuildUp.GATHER) > BuildUp.humPitch(0));
    }
}
