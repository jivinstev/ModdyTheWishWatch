package com.moddingfromamod.wish.reveal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.moddingfromamod.event.EventOrigin;
import org.junit.jupiter.api.Test;

/** The one parametric build-up: any envelope drawn by the same rules, its clock and its budget. */
class BuildUpTest {

    /** A tornado-like envelope: 12 across at its foot, 40 tall, flaring to 16/6 of its foot at the top. */
    private static final EventOrigin FUNNEL = new EventOrigin(0, 64, 0, 0, 0, 12, 12, 40, 16 / 6.0, null, false);
    /** A wave-like one: a thin wall 48 wide, 5 deep, 9 tall, rolling north. */
    private static final EventOrigin WALL = new EventOrigin(0, 64, 0, 0, -1, 48, 5, 9, 1, "minecraft:water", false);
    private static final EventOrigin DISC = EventOrigin.flat(0, 64, 0, 12, null);
    private static final EventOrigin DIP = new EventOrigin(0, 64, 0, 0, 0, 22, 22, -6, 0.05, null, false);

    private static double flat(double[] q) {
        return Math.hypot(q[0], q[2]);
    }

    /** Where a point is against ring axes {@code ab}: 1 on the outline, more outside. */
    private static double inside(BuildUp.Shape s, double[] ab, double[] q) {
        double across = q[0] * s.ax() + q[2] * s.az(), along = q[0] * s.lx() + q[2] * s.lz();
        return Math.sqrt(Math.pow(across / ab[0], 2) + Math.pow(along / ab[1], 2));
    }

    @Test
    void panesStartOutsideAndGatherOntoTheOutline() {
        for (EventOrigin o : new EventOrigin[] {FUNNEL, WALL, DISC, DIP}) {
            BuildUp.Shape s = BuildUp.shape(o, 1);
            for (int k = 0; k < s.rings(); k++) {
                double[] ab = BuildUp.axes(s, k);
                for (int i = 0; i < s.perRing(); i++) {
                    double start = inside(s, ab, BuildUp.pane(s, k, i, 0));
                    double end = inside(s, ab, BuildUp.pane(s, k, i, BuildUp.GATHER));
                    assertTrue(start > 1.5, o + " ring " + k + " pane " + i + " starts outside its outline: " + start);
                    assertEquals(1, end, 1e-6, "and ends on it");
                    assertTrue(inside(s, ab, BuildUp.out(s, k, i)) > 1.2, "the pulse flies it out");
                }
            }
        }
    }

    @Test
    void aFlatEnvelopeIsAFlatRingOnItsFoot() {
        BuildUp.Shape s = BuildUp.shape(DISC, 1);
        assertEquals(2, s.rings());
        for (int k = 0; k < s.rings(); k++) {
            for (int t = 0; t <= BuildUp.GATHER; t += 6) {
                assertTrue(Math.abs(BuildUp.pane(s, k, 3, t)[1]) < 0.5, "it lies on its foot");
            }
        }
        assertEquals(6, flat(BuildUp.pane(s, 0, 0, BuildUp.GATHER)), 1e-6, "as wide as the event");
    }

    @Test
    void aTallEnvelopeRisesAndWidensToItsRealHeightAndTop() {
        BuildUp.Shape s = BuildUp.shape(FUNNEL, 1);
        assertTrue(s.rings() >= 3, "it stands in several rings");
        int top = s.rings() - 1;
        assertEquals(0, BuildUp.pane(s, top, 0, 0)[1], 1e-9, "every ring rises from the foot");
        assertEquals(40, BuildUp.pane(s, top, 0, BuildUp.GATHER)[1], 1e-6, "the top ring reaches its real height");
        assertEquals(6, flat(BuildUp.pane(s, 0, 0, BuildUp.GATHER)), 1e-6, "the foot ring is its foot's width");
        assertEquals(16, flat(BuildUp.pane(s, top, 0, BuildUp.GATHER)), 1e-6, "the top ring its top's");
        assertTrue(BuildUp.paneSize(s, top) >= BuildUp.paneSize(s, 0), "panes fill the wider rings");
    }

    @Test
    void aWallStandsAcrossItsHeadingAndADipGoesDown() {
        BuildUp.Shape s = BuildUp.shape(WALL, 1);
        double xs = 0, zs = 0;
        for (int i = 0; i < s.perRing(); i++) {
            double[] q = BuildUp.pane(s, 0, i, BuildUp.GATHER);
            xs = Math.max(xs, Math.abs(q[0]));
            zs = Math.max(zs, Math.abs(q[2]));
        }
        assertEquals(24, xs, 0.5, "heading north, it spans east to west, its width");
        assertTrue(zs <= 2.5 + 1e-6, "and is thin along the way it rolls: " + zs);
        assertEquals(9, BuildUp.pane(s, s.rings() - 1, 0, BuildUp.GATHER)[1], 1e-6, "as tall as the wave");
        BuildUp.Shape d = BuildUp.shape(DIP, 1);
        assertEquals(-6, BuildUp.pane(d, d.rings() - 1, 0, BuildUp.GATHER)[1], 1e-6, "a whirlpool's goes down");
        assertTrue(BuildUp.coreY(d) < 0);
    }

    @Test
    void oneCapForEveryEventAndTheBudgetHolds() {
        EventOrigin huge = new EventOrigin(0, 0, 0, 0, 0, 500, 500, 500, 3, null, false);
        BuildUp.Shape s = BuildUp.shape(huge, 1);
        assertEquals(BuildUp.MAX_SPAN, s.width(), 1e-9);
        assertEquals(BuildUp.MAX_TALL, s.height(), 1e-9);
        for (EventOrigin o : new EventOrigin[] {FUNNEL, WALL, DISC, DIP, huge}) {
            int n = BuildUp.displays(o, 1);
            assertTrue(n <= BuildUp.TALL_PANES + 1 && n <= PillarLook.MAX_HANDOFF_DISPLAYS, n + " displays");
            assertTrue(BuildUp.shape(o, 1).panes() <= PillarLook.MAX_PARTICLES_PER_TICK, "one mote a pane a step fits");
        }
        EventOrigin feet = EventOrigin.atFeet(0, 0, 0);
        assertEquals(BuildUp.FLAT_PANES, BuildUp.displays(feet, 1));
        assertTrue(BuildUp.displays(feet, 4) <= BuildUp.TALL_PANES, "four players' rings share the budget");
        assertEquals(BuildUp.MAX_PLAYERS, BuildUp.feetRings(20));
        assertEquals(1, BuildUp.feetRings(0));
        for (int h = 0; h <= 70; h += 5) {
            assertTrue(BuildUp.rings(h) >= 2 && BuildUp.rings(h) <= BuildUp.MAX_RINGS);
        }
        assertTrue(BuildUp.GATHER < BuildUp.PULSE && BuildUp.PULSE < BuildUp.FADE && BuildUp.FADE < BuildUp.END);
        assertTrue(BuildUp.humPitch(BuildUp.GATHER) > BuildUp.humPitch(0));
    }
}
