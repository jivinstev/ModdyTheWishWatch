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

    private static double flat(BuildUp.Pose q) {
        return Math.hypot(q.x(), q.z());
    }

    /** Where a point is against ring axes {@code ab}: 1 on the outline, more outside. */
    private static double inside(BuildUp.Shape s, double[] ab, BuildUp.Pose q) {
        double across = q.x() * s.ax() + q.z() * s.az(), along = q.x() * s.lx() + q.z() * s.lz();
        return Math.sqrt(Math.pow(across / ab[0], 2) + Math.pow(along / ab[1], 2));
    }

    @Test
    void panesStartOutsideAndGatherOntoTheOutline() {
        for (EventOrigin o : new EventOrigin[] {FUNNEL, WALL, DISC, DIP}) {
            BuildUp.Shape s = BuildUp.shape(o, 1);
            for (int k = 0; k < s.rings(); k++) {
                double[] ab = BuildUp.axes(s, k);
                for (int i = 0; i < s.perRing(); i++) {
                    BuildUp.Pose start = BuildUp.pane(s, k, i, 0);
                    assertTrue(inside(s, ab, start) > 1.05, o + " ring " + k + " pane " + i + " starts outside its outline");
                    double[] far = {ab[0] + BuildUp.MAX_START, ab[1] + BuildUp.MAX_START};
                    assertTrue(inside(s, far, start) <= 1 + 1e-6, o + " ring " + k + " starts no more than "
                            + BuildUp.MAX_START + " blocks outside its outline");
                    assertEquals(BuildUp.ringY(s, k), start.y(), 1e-9, "on its own ring's level from the start");
                    assertEquals(1, inside(s, ab, BuildUp.pane(s, k, i, BuildUp.GATHER)), 1e-6, "and ends on it");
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
                assertTrue(Math.abs(BuildUp.pane(s, k, 3, t).y()) < 0.5, "it lies on its foot");
            }
        }
        assertEquals(6, flat(BuildUp.pane(s, 0, 0, BuildUp.GATHER)), 1e-6, "as wide as the event");
    }

    @Test
    void aTallEnvelopeRisesAndWidensToItsRealHeightAndTop() {
        BuildUp.Shape s = BuildUp.shape(FUNNEL, 1);
        assertTrue(s.rings() >= 3, "it stands in several rings");
        int top = s.rings() - 1;
        assertEquals(40, BuildUp.pane(s, top, 0, 0).y(), 1e-6, "the top ring stands at its real height");
        assertEquals(6, flat(BuildUp.pane(s, 0, 0, BuildUp.GATHER)), 1e-6, "the foot ring is its foot's width");
        assertEquals(16, flat(BuildUp.pane(s, top, 0, BuildUp.GATHER)), 1e-6, "the top ring its top's");
    }

    @Test
    void everyRingIsASolidBandAtAnySize() {
        EventOrigin huge = new EventOrigin(0, 64, 0, 0, 0, 12, 12, 40, 34 / 12.0, null, false);
        for (EventOrigin o : new EventOrigin[] {FUNNEL, WALL, DISC, DIP, huge, EventOrigin.flat(0, 0, 0, 36, null),
                EventOrigin.atFeet(0, 0, 0)}) {
            BuildUp.Shape s = BuildUp.shape(o, 1);
            assertTrue(BuildUp.thickness(s) >= 0.4 && BuildUp.thickness(s) <= 1.5, "a band's short side stays bounded");
            for (int k = 0; k < s.rings(); k++) {
                double[] ab = BuildUp.axes(s, k);
                double around = BuildUp.around(ab[0], ab[1]);
                BuildUp.Pose q = BuildUp.pane(s, k, 0, BuildUp.GATHER);
                assertTrue(q.length() * s.perRing() >= 0.85 * around, o + " ring " + k + ": its panes cover "
                        + q.length() * s.perRing() + " of " + around);
                assertTrue(q.length() * s.perRing() <= around + 1e-6 || q.length() == BuildUp.PANE_MIN, "without overlapping");
            }
        }
    }

    @Test
    void aPaneLiesAlongItsRing() {
        BuildUp.Shape s = BuildUp.shape(DISC, 1);
        for (int i = 0; i < s.perRing(); i++) {
            BuildUp.Pose q = BuildUp.pane(s, 0, i, BuildUp.GATHER);
            // its long side (x turned by yaw) is square to the way out from the middle
            double lx = Math.cos(q.yaw()), lz = -Math.sin(q.yaw());
            assertEquals(0, (lx * q.x() + lz * q.z()) / flat(q), 1e-6, "pane " + i + " is tangent to its ring");
        }
    }

    @Test
    void aWallStandsAcrossItsHeadingAndADipGoesDown() {
        BuildUp.Shape s = BuildUp.shape(WALL, 1);
        double xs = 0, zs = 0;
        for (int i = 0; i < s.perRing(); i++) {
            BuildUp.Pose q = BuildUp.pane(s, 0, i, BuildUp.GATHER);
            xs = Math.max(xs, Math.abs(q.x()));
            zs = Math.max(zs, Math.abs(q.z()));
        }
        assertEquals(24, xs, 0.5, "heading north, it spans east to west, its width");
        assertTrue(zs <= 2.5 + 1e-6, "and is thin along the way it rolls: " + zs);
        assertEquals(9, BuildUp.pane(s, s.rings() - 1, 0, BuildUp.GATHER).y(), 1e-6, "as tall as the wave");
        BuildUp.Shape d = BuildUp.shape(DIP, 1);
        assertEquals(-6, BuildUp.pane(d, d.rings() - 1, 0, BuildUp.GATHER).y(), 1e-6, "a whirlpool's goes down");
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
