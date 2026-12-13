package com.moddingfromamod.redstone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Mounted devices in a plain house: ground up to -61, walls of bricks -60..-57, a plank ceiling at -56. */
class MountsTest {

    /** A 9x9 house from 0..8 on x and z: walls round the edge, a 2-high doorway at x=4 on the north wall (z=0). */
    static final class House implements WorldView {
        final Map<RsPos, String> built = new HashMap<>();
        static final int[] BOX = {0, -61, 0, 8, -56, 8};

        House() {
            for (int x = 0; x <= 8; x++) {
                for (int z = 0; z <= 8; z++) {
                    built.put(new RsPos(x, -56, z), "minecraft:oak_planks");
                    boolean edge = x == 0 || x == 8 || z == 0 || z == 8;
                    for (int y = -60; y <= -57 && edge; y++) {
                        built.put(new RsPos(x, y, z), "minecraft:bricks");
                    }
                }
            }
            built.remove(new RsPos(4, -60, 0));
            built.remove(new RsPos(4, -59, 0));
            built.put(new RsPos(4, -60, 0), "minecraft:oak_door");
            built.put(new RsPos(4, -59, 0), "minecraft:oak_door");
        }

        /** A second layer of planks over the ceiling: a roof thick enough to hide a feed above a flush light. */
        House thick() {
            for (int x = 0; x <= 8; x++) {
                for (int z = 0; z <= 8; z++) {
                    built.put(new RsPos(x, -55, z), "minecraft:oak_planks");
                }
            }
            return this;
        }

        @Override
        public Kind kind(RsPos p) {
            String id = built.get(p);
            if (id != null) {
                return id.endsWith("_door") ? Kind.OTHER : Kind.SOLID;
            }
            return p.y() <= -61 ? Kind.NATURAL : Kind.AIR;
        }

        @Override
        public String blockId(RsPos p) {
            return built.getOrDefault(p, kind(p) == Kind.NATURAL ? "minecraft:dirt" : "minecraft:air");
        }

        @Override
        public boolean conductor(RsPos p) {
            return kind(p) == Kind.SOLID || kind(p) == Kind.NATURAL;
        }
    }

    @Test
    void ceilingLightsGoIntoTheCeilingWithTheirFeedCappedAbove() {
        House h = new House().thick();
        List<Mounts.Spot> spots = Mounts.ceiling(h, House.BOX, 4, Set.of(), 3, false);
        assertEquals(4, spots.size(), "" + spots);
        for (Mounts.Spot s : spots) {
            assertEquals(-56, s.device().y(), "flush in the ceiling: " + s);
            assertEquals(s.device().up(1), s.feed());
            assertTrue(s.caps().stream().anyMatch(c -> c.pos().equals(s.feed().up(1))), "capped above");
            assertTrue(s.caps().stream().allMatch(c -> c.block().equals("minecraft:oak_planks")),
                    "caps in the ceiling's own block: " + s.caps());
        }
    }

    @Test
    void aPendantHangsUnderTheCeilingAndItsFeedIsTheCeilingBlock() {
        House h = new House();
        List<Mounts.Spot> spots = Mounts.ceiling(h, House.BOX, 2, Set.of(), 3, true);
        assertFalse(spots.isEmpty());
        for (Mounts.Spot s : spots) {
            assertEquals(-57, s.device().y());
            assertEquals(new RsPos(s.device().x(), -56, s.device().z()), s.feed());
        }
    }

    @Test
    void aLowCeilingHasNoRoomForAPendant() {
        House h = new House();
        for (int x = 0; x <= 8; x++) {
            for (int z = 0; z <= 8; z++) {
                h.built.put(new RsPos(x, -58, z), "minecraft:oak_planks");     // ceiling 3 over the floor
            }
        }
        assertTrue(Mounts.ceiling(h, House.BOX, 2, Set.of(), 3, true).isEmpty());
        assertFalse(Mounts.ceiling(h, House.BOX, 2, Set.of(), 3, false).isEmpty());
    }

    @Test
    void wallLightsStandAgainstTheInnerFaceAwayFromTheDoor() {
        House h = new House();
        List<Mounts.Spot> spots = Mounts.wall(h, House.BOX, 4, 2, null, false, 3);
        assertEquals(4, spots.size(), "" + spots);
        for (Mounts.Spot s : spots) {
            assertEquals(-59, s.device().y(), "head height");
            assertEquals(WorldView.Kind.AIR, h.kind(s.device()), "inside the room");
            assertEquals(WorldView.Kind.SOLID, h.kind(s.feed()), "fed from the wall behind it");
            assertFalse(Math.abs(s.feed().x() - 4) <= 1 && s.feed().z() == 0, "not beside the door: " + s);
        }
    }

    @Test
    void aPortIsInTheWallFacingOutAndFedFromTheWallUnderIt() {
        House h = new House();
        List<Mounts.Spot> spots = Mounts.wall(h, House.BOX, 2, 1, RsDir.EAST, true, 2);
        assertEquals(2, spots.size(), "" + spots);
        for (Mounts.Spot s : spots) {
            assertEquals(8, s.device().x(), "in the east wall");
            assertEquals("east", s.facing());
            assertEquals(s.device().up(-1), s.feed());
        }
    }

    @Test
    void mountedLampsPlanAndHaveNoTorchColumn() {
        House h = new House().thick();
        List<DeviceModule.Device> devs = new ArrayList<>();
        for (Mounts.Spot s : Mounts.ceiling(h, House.BOX, 4, Set.of(), 3, false)) {
            devs.add(Devices.lamp(s.device()).direct(s.feed(), s.caps()));
        }
        DeviceModule.Result r = DeviceModule.planDriven(h, "lamps", devs, true, Set.of(), new ArrayList<>());
        assertTrue(r.ok(), r.why());
        assertEquals(4, r.module().ports().size());
        assertTrue(r.module().cells().stream().noneMatch(c -> c.block().contains("torch")), "no column");
        MechanismPlan p = MechanismPlanner.planLinked(h, r.module(),
                List.of(new MechanismPlanner.ControlAsk("lever", new RsPos(4, -61, -3))), Set.of());
        assertTrue(p.ok(), p.why());
        // the feeds are pockets in the roof: nothing of the mechanism is under the ceiling but the lamps
        assertTrue(p.cells().stream().filter(c -> c.role() != RsCell.Role.CONTROL)
                .allMatch(c -> c.pos().y() >= -56), "" + p.cells());
    }

    @Test
    void underARoofOneBlockThickCeilingLightsHangJustUnderItFedFromTheRoof() {
        House h = new House();                       // planks at -56 and open sky above
        List<Mounts.Spot> spots = Mounts.ceiling(h, House.BOX, 2, Set.of(), 3, false);
        assertEquals(2, spots.size(), "" + spots);
        for (Mounts.Spot s : spots) {
            assertEquals(-57, s.device().y(), "hung just under the roof: " + s);
            assertEquals(-56, s.feed().y(), "fed from the roof block itself: " + s);
        }
    }

    @Test
    void aLampOnAtRestCannotBeFedDirectly() {
        House h = new House();
        List<DeviceModule.Device> devs = new ArrayList<>();
        for (Mounts.Spot s : Mounts.ceiling(h, House.BOX, 1, Set.of(), 3, false)) {
            devs.add(Devices.lamp(s.device()).direct(s.feed(), s.caps()));
        }
        DeviceModule.Result r = DeviceModule.planDriven(h, "lamps", devs, false, Set.of(), new ArrayList<>());
        assertFalse(r.ok());
        assertTrue(r.why().contains("floor or a post"), r.why());
    }

    @Test
    void aBellOnAThinRoofIsFedFromTheRoofNotATorchColumnHangingInTheRoom() {
        House h = new House();
        RsPos on = new RsPos(4, -55, 4);                   // standing on the plank roof, the room below
        List<DeviceModule.Device> devs = List.of(Devices.noteBlock(on, 12, "bell"));
        DeviceModule.Result r = DeviceModule.planDriven(h, "note blocks", devs, true, Set.of(), new ArrayList<>());
        assertTrue(r.ok(), r.why());
        assertTrue(r.module().cells().stream().noneMatch(c -> c.block().contains("torch") || c.block().contains("repeater")),
                "no column in the room: " + r.module().cells());
        assertEquals(on.up(-1), r.module().ports().get(0), "fed from the roof block under it");
        assertTrue(r.module().cells().stream().filter(c -> c.role() == RsCell.Role.CASING)
                .allMatch(c -> c.block().equals("minecraft:oak_planks")), "capped in the roof's own block");
        // on at rest it still needs a column, and says why it cannot have one rather than hanging it in the room
        assertFalse(DeviceModule.planDriven(h, "note blocks", devs, false, Set.of(), new ArrayList<>()).ok()
                && DeviceModule.planDriven(h, "note blocks", devs, false, Set.of(), new ArrayList<>()).module().cells()
                .stream().noneMatch(c -> c.block().contains("torch")));
    }

    @Test
    void theMenuParses() {
        assertEquals(Mounts.Mount.PENDANT, Mounts.Mount.parse("Pendant"));
        assertEquals(null, Mounts.Mount.parse(""));
        assertTrue(Mounts.Mount.WALL.direct());
        assertFalse(Mounts.Mount.POST.direct());
    }
}
