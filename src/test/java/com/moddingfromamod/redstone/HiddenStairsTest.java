package com.moddingfromamod.redstone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Hidden stairs on the fake world (natural ground y <= -61, air above). */
class HiddenStairsTest {

    static final RsPos AT = new RsPos(0, -61, 0);

    @Test
    void theStairsGoDownToARoomAndAreWiredEveryWayRound() {
        for (RsDir along : RsDir.values()) {
            HiddenStairs.Plan p = HiddenStairs.plan(TrapFloorTest.ground(Set.of()), AT, along,
                    "minecraft:stone_brick_stairs");
            assertTrue(p.ok(), p.why());
            assertEquals(2, p.hatch().size());
            long steps = p.devices().get(0).cells().stream().filter(c -> c.block().endsWith("_stairs")).count();
            assertEquals(HiddenStairs.STEPS, steps);
            // each step is one lower than the last, running along
            for (int r = 0; r < HiddenStairs.STEPS; r++) {
                RsPos step = HiddenStairs.at(AT, along, r, 0, -1 - r);
                assertTrue(p.devices().get(0).cells().stream().anyMatch(c -> c.pos().equals(step)
                        && c.block().endsWith("_stairs")), "step " + r);
            }
            DeviceModule.Result r = DeviceModule.planDriven(TrapFloorTest.ground(Set.of()), "hidden stairs",
                    p.devices(), true, Set.of(), new ArrayList<>());
            assertTrue(r.ok(), along + ": " + r.why());
            // the button's place in the room is dug, with its floor under it
            for (RsPos g : p.below()) {
                assertTrue(p.devices().get(0).cells().stream().anyMatch(c -> c.pos().equals(g.up(1))
                        && c.role() == RsCell.Role.CLEAR), "air over " + g);
            }
            // no wiring in the stairway or the room
            for (RsCell c : r.module().cells()) {
                if (c.block().contains("torch") || c.block().contains("repeater")) {
                    assertFalse(p.devices().get(0).cells().stream().anyMatch(d -> d.pos().equals(c.pos())), c.toString());
                }
            }
        }
    }

    @Test
    void itNeverDigsIntoWhatHeBuilt() {
        HiddenStairs.Plan p = HiddenStairs.plan(TrapFloorTest.ground(Set.of(new RsPos(0, -64, 3))), AT, RsDir.SOUTH,
                "minecraft:stone_brick_stairs");
        assertFalse(p.ok());
        assertTrue(p.why().contains("dig into"), p.why());
    }

    @Test
    void itNeverGoesUnderSomethingOfHisStandingOnTheFloor() {
        var p = HiddenStairs.plan(TrapFloorTest.ground(Set.of(new RsPos(0, -60, 0))), AT, RsDir.SOUTH,
                "minecraft:stone_brick_stairs");
        assertFalse(p.ok());
        assertTrue(p.why().contains("stands on the floor"), p.why());
    }
}
