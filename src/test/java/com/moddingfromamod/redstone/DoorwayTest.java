package com.moddingfromamod.redstone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The doorway finder on the fake world: a stone-brick wall along x at z=0, its 2x2 opening at x=0..1, y=-60. */
class DoorwayTest {

    static MechanismPlannerTest.FakeWorld wall() {
        return new MechanismPlannerTest.FakeWorld().wall(-10, 11);
    }

    @Test
    void aSpotOnTheGroundIsNeverTheCellOfHisDoor() {
        // measured: a school's bell went into its own front doorway and knocked his oak door out (both halves)
        MechanismPlannerTest.FakeWorld w = wall();
        for (int x = 0; x <= 1; x++) {
            w.put(new RsPos(x, -60, 0), WorldView.Kind.OTHER, "minecraft:oak_door");
            w.put(new RsPos(x, -59, 0), WorldView.Kind.OTHER, "minecraft:oak_door");
        }
        java.util.List<RsPos> spots = Devices.groundRing(w, new RsPos(1, -61, 1), 1, 1);
        assertFalse(spots.isEmpty());
        for (RsPos g : spots) {
            assertEquals(WorldView.Kind.AIR, w.kind(g.up(1)), "a device would stand in " + w.blockId(g.up(1)) + " at " + g.up(1));
        }
    }

    @Test
    void findsTheExistingOpeningStraightAhead() {
        Doorway.Found d = Doorway.find(wall(), new RsPos(0, -60, -5), RsDir.SOUTH, 2);
        assertTrue(d.ok(), d.why());
        assertTrue(d.existing());
        assertEquals(2, d.width());
        assertEquals(RsDir.SOUTH, d.frame().in());
        // its two bottom cells are the opening's
        assertEquals(java.util.Set.of(new RsPos(0, -60, 0), new RsPos(1, -60, 0)),
                java.util.Set.of(d.frame().at(0, 0, 0), d.frame().at(1, 0, 0)));
        assertEquals("minecraft:stone_bricks", d.wallBlock());
    }

    @Test
    void findsAnOpeningOffToOneSide() {
        Doorway.Found d = Doorway.find(wall(), new RsPos(4, -60, -3), RsDir.SOUTH, 2);
        assertTrue(d.ok(), d.why());
        assertTrue(d.existing());
        assertEquals(2, d.width());
    }

    @Test
    void theGroundIsNeverTakenForAWall() {
        Doorway.Found d = Doorway.find(wall(), new RsPos(0, -60, -12), RsDir.SOUTH, 2);
        assertTrue(d.ok(), d.why());
        assertEquals(0, d.frame().origin().z());
        assertEquals(-60, d.frame().origin().y());
    }

    @Test
    void aWholeWallGetsANewOpening() {
        MechanismPlannerTest.FakeWorld w = wall();
        for (int x = 0; x <= 1; x++) {
            for (int y = -60; y <= -59; y++) {
                w.put(new RsPos(x, y, 0), WorldView.Kind.SOLID, "minecraft:stone_bricks");
            }
        }
        Doorway.Found d = Doorway.find(w, new RsPos(-5, -60, -4), RsDir.SOUTH, 2);
        assertTrue(d.ok(), d.why());
        assertFalse(d.existing());
        assertEquals(2, d.width());
        assertEquals(0, d.frame().origin().z());
    }

    @Test
    void aWideOpeningIsRefusedWithItsWidth() {
        MechanismPlannerTest.FakeWorld w = wall();
        for (int y = -60; y <= -59; y++) {
            w.kinds.remove(new RsPos(2, y, 0));
        }
        Doorway.Found d = Doorway.find(w, new RsPos(1, -60, -5), RsDir.SOUTH, 2);
        assertFalse(d.ok());
        assertTrue(d.why().contains("3 wide"), d.why());
    }

    @Test
    void noWallIsRefused() {
        Doorway.Found d = Doorway.find(new MechanismPlannerTest.FakeWorld(), new RsPos(0, -60, -5), RsDir.SOUTH, 2);
        assertFalse(d.ok());
        assertTrue(d.why().contains("no wall"), d.why());
    }

    /** A hollow 17x13 building (box 0..16, 0..12, floor y -61) with its front door at x 8, and a partition at x 11. */
    static MechanismPlannerTest.FakeWorld twoRooms() {
        MechanismPlannerTest.FakeWorld w = new MechanismPlannerTest.FakeWorld();
        for (int y = -60; y <= -56; y++) {
            for (int x = 0; x <= 16; x++) {
                for (int z = 0; z <= 12; z++) {
                    boolean outer = x == 0 || x == 16 || z == 0 || z == 12;
                    if (outer || x == 11) {
                        w.put(new RsPos(x, y, z), WorldView.Kind.SOLID, "minecraft:stone_bricks");
                    }
                }
            }
        }
        w.put(new RsPos(8, -60, 0), WorldView.Kind.OTHER, "minecraft:oak_door");
        w.put(new RsPos(8, -59, 0), WorldView.Kind.OTHER, "minecraft:oak_door");
        return w;
    }

    static final int[] TWO_ROOMS = {0, -61, 0, 16, -56, 12};

    @Test
    void aHiddenDoorAskedFromInsideARoomGoesInItsInnerWall() {
        // measured (t095): "a hidden chest room in my castle" was asked three times and every new opening went in an
        // outer wall, so the room behind the partition could only be reached through a gap
        Doorway.Found d = Doorway.inBuilding(twoRooms(), TWO_ROOMS, new RsPos(12, -60, 6), 1, true, 4);
        assertTrue(d.ok(), d.why());
        assertEquals(11, d.frame().origin().x(), "cut at " + d.frame().origin());
        assertEquals(RsDir.WEST, d.frame().in());
        assertEquals(-60, d.frame().origin().y());
        assertTrue(d.inner(), "a door cut in a partition is an inner door: it needs a way through from both rooms");
    }

    @Test
    void aRoomsOwnDoorIsUsedWhenItIsTheNearest() {
        // measured (t026): "press a button at the front desk and your room door opens" got the hotel's entrance
        MechanismPlannerTest.FakeWorld w = twoRooms();
        w.put(new RsPos(11, -60, 4), WorldView.Kind.OTHER, "minecraft:oak_door");
        w.put(new RsPos(11, -59, 4), WorldView.Kind.OTHER, "minecraft:oak_door");
        Doorway.Found d = Doorway.inBuilding(w, TWO_ROOMS, new RsPos(14, -60, 8), 1, false, 1);
        assertTrue(d.ok(), d.why());
        assertEquals(new RsPos(11, -60, 4), d.frame().origin());
        assertTrue(d.inner(), "a room's own door is an inner door");
        // ...and the entrance is still the answer for a spot at the front
        Doorway.Found front = Doorway.inBuilding(w, TWO_ROOMS, new RsPos(8, -60, -2), 1, false, 1);
        assertEquals(new RsPos(8, -60, 0), front.frame().origin());
        assertFalse(front.inner(), "the entrance is an outer door");
        // ...and a new opening asked from outside still goes in the outer wall
        Doorway.Found out = Doorway.inBuilding(twoRooms(), TWO_ROOMS, new RsPos(20, -60, 6), 1, true, 4);
        assertTrue(out.ok(), out.why());
        assertEquals(16, out.frame().origin().x());
        assertFalse(out.inner(), "a new opening in an outer wall is an outer door");
    }
}
