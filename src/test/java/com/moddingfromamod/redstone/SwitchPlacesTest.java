package com.moddingfromamod.redstone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Where a switch is, in a child's words. */
class SwitchPlacesTest {

    // a house from (0,0,0) to (10,6,10); its door in the north wall (z = 0) at x = 5..6, opening facing north:
    // u runs east (+x), in runs south (+z, into the house)
    static final int[] BOX = {0, 0, 0, 10, 6, 10};
    static final Frame DOOR = new Frame(new RsPos(5, 1, 0), RsDir.EAST, RsDir.SOUTH);

    @Test
    void rightByTheDoorOutside() {
        assertEquals("on the ground right by the door, outside",
                SwitchPlaces.describe(new RsPos(5, 1, -1), false, BOX, "the house", DOOR, 2));
    }

    @Test
    void leftAndRightAreAsSeenFacingTheDoor() {
        // outside (north of the wall), facing the door means facing south: east is on his LEFT
        String east = SwitchPlaces.describe(new RsPos(9, 1, -2), false, BOX, "the house", DOOR, 2);
        assertTrue(east.endsWith("on the left"), east);
        String west = SwitchPlaces.describe(new RsPos(2, 1, -2), false, BOX, "the house", DOOR, 2);
        assertTrue(west.endsWith("on the right"), west);
        // inside (south of the wall), facing the door means facing north: east is on his RIGHT
        String inEast = SwitchPlaces.describe(new RsPos(9, 2, 2), true, BOX, "the house", DOOR, 2);
        assertTrue(inEast.startsWith("on the wall at hand height") && inEast.contains("inside")
                && inEast.endsWith("on the right"), inEast);
    }

    @Test
    void noDoorSaysInsideOrOutsideAndWhichSide() {
        assertEquals("on the floor inside the house",
                SwitchPlaces.describe(new RsPos(5, 1, 5), false, BOX, "the house", null, 0));
        assertEquals("on the ground outside the ship, on its east side",
                SwitchPlaces.describe(new RsPos(14, 1, 5), false, BOX, "the ship", null, 0));
    }

    @Test
    void lowOnTheWall() {
        String s = SwitchPlaces.describe(new RsPos(5, 1, 3), true, BOX, "the house", null, 0);
        assertTrue(s.startsWith("low on the wall"), s);
    }

    @org.junit.jupiter.api.Test
    void aSwitchOnTheRoofIsNoWayOut() {
        // DOOR's bottom cell is y 1 and inside is south: the floor inside counts, the roof above it does not
        org.junit.jupiter.api.Assertions.assertTrue(ControlSpots.wayOut(DOOR, new RsPos(5, 0, 2)));
        org.junit.jupiter.api.Assertions.assertFalse(ControlSpots.wayOut(DOOR, new RsPos(5, 9, 4)), "a roof");
        org.junit.jupiter.api.Assertions.assertFalse(ControlSpots.wayOut(DOOR, new RsPos(5, 0, -2)), "outside");
    }
}
