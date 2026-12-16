package com.moddingfromamod.redstone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Which sides of a door that rests shut need a switch, so nobody is shut in on either side. */
class ControlSpotsTest {

    /** A door in a wall at x 11, its inside to the west (x &lt; 11), its floor at y -60. */
    static final Frame DOOR = new Frame(new RsPos(11, -60, 4), RsDir.SOUTH, RsDir.WEST);

    @Test
    void aSwitchReachesTheSideItStandsOnAboutTheDoorsFloor() {
        assertTrue(ControlSpots.reaches(DOOR, new RsPos(9, -61, 4), 1), "west of the wall is the inside");
        assertTrue(ControlSpots.reaches(DOOR, new RsPos(13, -61, 4), -1), "east of the wall is the outside");
        assertFalse(ControlSpots.reaches(DOOR, new RsPos(13, -61, 4), 1));
        assertFalse(ControlSpots.reaches(DOOR, new RsPos(11, -61, 4), 1), "in the wall is neither side");
        assertFalse(ControlSpots.reaches(DOOR, new RsPos(9, -50, 4), 1), "a roof above the door is no way out");
    }

    @Test
    void anOuterDoorNeedsOnlyASwitchInside() {
        assertEquals(List.of(1), ControlSpots.missingSides(false, List.of(-1)), "outside only: add one inside");
        assertEquals(List.of(), ControlSpots.missingSides(false, List.of(1)), "a switch inside is the way out");
        assertEquals(List.of(1), ControlSpots.missingSides(false, List.of()));
    }

    @Test
    void anInnerDoorNeedsASwitchOnBothSides() {
        // measured (t026): "a front desk where you press a button and your room door opens" put the only button in the
        // lobby, so a guest in the room was shut in
        assertEquals(List.of(-1), ControlSpots.missingSides(true, List.of(1)));
        assertEquals(List.of(1), ControlSpots.missingSides(true, List.of(-1)));
        assertEquals(List.of(1, -1), ControlSpots.missingSides(true, List.of(0)), "a switch far from the door is neither");
        assertEquals(List.of(), ControlSpots.missingSides(true, List.of(-1, 1)));
    }
}
