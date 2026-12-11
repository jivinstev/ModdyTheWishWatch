package com.moddingfromamod.marshal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

/**
 * #446: the landing beside a creature, from its bounds alone. Sizes are the game's own hitboxes (a rabbit, a wolf, an
 * iron golem, a ravager, a warden, a ghast, the ender dragon's parts), and a creature a hundred blocks tall.
 */
class CreatureLandingTest {

    /** A creature standing at (0, 64, 0), this wide and this tall. */
    private static CreatureLanding.Box at(double width, double height, double y) {
        return new CreatureLanding.Box(-width / 2, y, -width / 2, width / 2, y + height, width / 2);
    }

    private static final double[][] SIZES = {
            {0.49, 0.6},    // rabbit
            {0.6, 0.85},    // wolf
            {1.95, 2.2},    // ravager
            {1.4, 2.7},     // iron golem
            {0.9, 2.9},     // warden
            {4.0, 4.0},     // ghast
            {16.0, 8.0},    // the ender dragon's parts, together
            {15.0, 90.0},   // a storm a hundred blocks tall
    };

    @Test
    void heStandsInFrontOfItOutsideItFacingItForEverySize() {
        for (double[] wh : SIZES) {
            var b = at(wh[0], wh[1], 64);
            for (float yaw : new float[] {0, 37, 90, 180, -135}) {
                var s = CreatureLanding.stands(b, yaw).get(0);
                // never inside it, never under it: outside its bounds on the ground plane, by at least the least gap
                assertFalse(b.overOrUnder(s.x(), s.z()), wh[0] + "x" + wh[1] + " yaw " + yaw);
                double outX = Math.max(0, Math.max(b.minX() - s.x(), s.x() - b.maxX()));
                double outZ = Math.max(0, Math.max(b.minZ() - s.z(), s.z() - b.maxZ()));
                assertTrue(Math.hypot(outX, outZ) >= CreatureLanding.MIN_GAP, "too close to a " + wh[0] + "x" + wh[1]);
                // in front: the way it faces (Minecraft's yaw: 0 is south, +z)
                double fx = -Math.sin(Math.toRadians(yaw));
                double fz = Math.cos(Math.toRadians(yaw));
                assertTrue((s.x() - b.centreX()) * fx + (s.z() - b.centreZ()) * fz > 0, "behind it, yaw " + yaw);
                // facing it: his yaw looks at its middle
                assertEquals(Landing.yawTowards(s.x(), s.z(), b.centreX(), b.centreZ()), s.yaw(), 1e-4);
                // at its feet
                assertEquals(64, s.wantY());
            }
        }
    }

    @Test
    void theStandOffGrowsWithItsSizeButNeverSoFarItLooksUnrelated() {
        double last = 0;
        for (double[] wh : SIZES) {
            var b = at(wh[0], wh[1], 64);
            var s = CreatureLanding.stands(b, 0).get(0);
            double fromEdge = s.z() - b.maxZ();
            assertTrue(fromEdge >= CreatureLanding.MIN_GAP && fromEdge <= CreatureLanding.MAX_GAP + 0.31,
                    wh[0] + "x" + wh[1] + ": " + fromEdge);
            assertTrue(fromEdge >= last - 1e-9, "a bigger creature is not further off");
            last = fromEdge;
        }
        // a rabbit: about three blocks from its middle, close enough that it is plainly what he asked for
        assertEquals(3.0, CreatureLanding.distance(0, CreatureLanding.stands(at(0.49, 0.6, 64), 0).get(0).z(), at(0.49, 0.6, 64)), 0.1);
        // the ender dragon: past its wings, under twenty blocks from its middle
        double dragon = CreatureLanding.distance(0, CreatureLanding.stands(at(16, 8, 64), 0).get(0).z(), at(16, 8, 64));
        assertTrue(dragon > 8 && dragon < 20, "dragon " + dragon);
    }

    @Test
    void neverInsideOrUnderAnyBoxFromAnySide() {
        Random r = new Random(446);
        for (int i = 0; i < 2000; i++) {
            double w = 0.2 + r.nextDouble() * 60;
            double d = 0.2 + r.nextDouble() * 60;
            double h = 0.2 + r.nextDouble() * 100;
            double x = r.nextDouble() * 200 - 100;
            double z = r.nextDouble() * 200 - 100;
            var b = new CreatureLanding.Box(x, 70, z, x + w, 70 + h, z + d);
            for (var s : CreatureLanding.stands(b, (float) (r.nextDouble() * 360 - 180))) {
                assertFalse(b.overOrUnder(s.x(), s.z()), "inside or under " + b + " at " + s);
                // and his own half-width stays out of it too
                assertFalse(new CreatureLanding.Box(b.minX() - 0.3, 0, b.minZ() - 0.3, b.maxX() + 0.3, 1, b.maxZ() + 0.3)
                        .overOrUnder(s.x(), s.z()), "his edge is inside " + b);
            }
        }
    }

    @Test
    void theFrontFirstThenTheSidesRound() {
        var stands = CreatureLanding.stands(at(1, 1, 64), 0);
        assertEquals(8, stands.size());
        assertTrue(stands.get(0).z() > 0 && Math.abs(stands.get(0).x()) < 1e-9, "the front is south for yaw 0");
        assertTrue(stands.get(7).z() < 0, "the last tried is behind it");
    }

    /** A column with ground at {@code ground} (the block under feet at ground), air above, solid or open below as asked. */
    private static CreatureLanding.Column ground(int groundFeet) {
        return new CreatureLanding.Column() {
            @Override
            public boolean standable(int y) {
                return y == groundFeet;
            }

            @Override
            public boolean open(int y) {
                return y >= groundFeet;
            }

            @Override
            public boolean floorWithin(int y, int n) {
                return y - n <= groundFeet - 1 && y > groundFeet - 1;
            }
        };
    }

    private static final CreatureLanding.Column WALL = new CreatureLanding.Column() {
        @Override
        public boolean standable(int y) {
            return false;
        }

        @Override
        public boolean open(int y) {
            return false;
        }

        @Override
        public boolean floorWithin(int y, int n) {
            return true;
        }
    };

    @Test
    void groundAtItsHeightIsWhereHeStands() {
        assertEquals(new CreatureLanding.Feet(64, false), CreatureLanding.feet(64, ground(64)));
        // a step up or down within a few blocks: the ground, not a pad
        assertEquals(new CreatureLanding.Feet(66, false), CreatureLanding.feet(64, ground(66)));
        assertEquals(new CreatureLanding.Feet(61, false), CreatureLanding.feet(64, ground(61)));
    }

    @Test
    void flyingOrOverADropHeGetsAPadAtItsHeight() {
        // a ghast twenty blocks up: the ground is far below, so a pad at its height, not a fall to the grass
        assertEquals(new CreatureLanding.Feet(84, true), CreatureLanding.feet(84, ground(64)));
        // four below is past "a few": a pad
        assertEquals(new CreatureLanding.Feet(68, true), CreatureLanding.feet(68, ground(64)));
        // shut in (a hill): no landing on this side
        assertNull(CreatureLanding.feet(64, WALL));
    }

    @Test
    void aSideThatWorksIsChosenAndNoneMeansTheFrontCleared() {
        var stands = CreatureLanding.stands(at(1, 1, 64), 0);
        // the front is in a hill; the next side has ground
        var c = CreatureLanding.choose(stands, s -> s == stands.get(0) ? WALL : ground(64));
        assertEquals(stands.get(1), c.stand());
        assertFalse(c.carve());
        var none = CreatureLanding.choose(stands, s -> WALL);
        assertEquals(stands.get(0), none.stand());
        assertTrue(none.carve());
        assertNotNull(none.feet());
    }

    @Test
    void heLooksAtItsMiddleWithinReason() {
        var golem = at(1.4, 2.7, 64);
        var s = CreatureLanding.stands(golem, 0).get(0);
        float pitch = CreatureLanding.pitchTowards(s.x(), 64 + 1.62, s.z(), golem);
        assertTrue(Math.abs(pitch) < 10, "an iron golem is about eye height: " + pitch);
        var storm = at(15, 90, 64);
        var t = CreatureLanding.stands(storm, 0).get(0);
        assertEquals(-CreatureLanding.MAX_PITCH, CreatureLanding.pitchTowards(t.x(), 64 + 1.62, t.z(), storm), 1e-4);
    }

    @Test
    void aBoxIsTheUnionOfItsParts() {
        var body = new CreatureLanding.Box(-2.5, 64, -2.5, 2.5, 67, 2.5);
        var wing = new CreatureLanding.Box(4, 65, -2, 8, 67, 2);
        var head = new CreatureLanding.Box(-0.5, 65, 6, 0.5, 66, 7);
        var all = body.union(wing).union(head);
        assertEquals(List.of(-2.5, 64.0, -2.5, 8.0, 67.0, 7.0),
                List.of(all.minX(), all.minY(), all.minZ(), all.maxX(), all.maxY(), all.maxZ()));
    }

    @Test
    void aCreatureOfPartsIsMetFromTheSideHeComesFrom() {
        var dragon = new CreatureLanding.Box(-8, 70, -8, 8, 78, 8);
        // he is due north (-z) of it; it faces south (yaw 0), so its own front would put him behind it from his view
        float front = CreatureLanding.front(dragon, 0f, true, true, 0, -60);
        var s = CreatureLanding.stands(dragon, front).get(0);
        assertTrue(s.z() < dragon.minZ(), "on his side of it (north), not its facing side: z " + s.z());
        assertEquals(0.0, s.x(), 1e-6);
        // a creature of one piece keeps its own facing; in another world, or at its middle, so does a dragon
        assertEquals(0f, CreatureLanding.front(dragon, 0f, false, true, 0, -60));
        assertEquals(0f, CreatureLanding.front(dragon, 0f, true, false, 0, -60));
        assertEquals(0f, CreatureLanding.front(dragon, 0f, true, true, 0, 0));
        // every side round: he always lands between where he was and it
        for (int deg = 0; deg < 360; deg += 30) {
            double px = 100 * Math.cos(Math.toRadians(deg));
            double pz = 100 * Math.sin(Math.toRadians(deg));
            var at = CreatureLanding.stands(dragon, CreatureLanding.front(dragon, 90f, true, true, px, pz)).get(0);
            assertTrue(at.x() * px + at.z() * pz > 0, "from " + deg + " degrees he lands on his own side");
        }
    }
}
