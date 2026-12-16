package com.moddingfromamod.redstone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The trap floor on the fake world (natural ground y <= -61, air above). */
class TrapFloorTest {

    static WorldView ground(Set<RsPos> his) {
        return new WorldView() {
            @Override
            public Kind kind(RsPos p) {
                return his.contains(p) ? Kind.SOLID : p.y() <= -61 ? Kind.NATURAL : Kind.AIR;
            }

            @Override
            public String blockId(RsPos p) {
                return kind(p).name();
            }
        };
    }

    static final RsPos AT = new RsPos(0, -61, 0);

    @Test
    void theShapeOfAHatch() {
        assertEquals(List.of(1, 1), List.of(TrapFloor.shape(1)[0], TrapFloor.shape(1)[1]));
        assertEquals(List.of(1, 3), List.of(TrapFloor.shape(3)[0], TrapFloor.shape(3)[1]));
        assertEquals(List.of(2, 2), List.of(TrapFloor.shape(4)[0], TrapFloor.shape(4)[1]));
        assertEquals(List.of(2, 2), List.of(TrapFloor.shape(99)[0], TrapFloor.shape(99)[1]));
    }

    @Test
    void aTwoByTwoHatchOverWaterIsWired() {
        TrapFloor.Plan p = TrapFloor.plan(ground(Set.of()), AT, RsDir.SOUTH, 4, TrapFloor.Under.WATER);
        assertTrue(p.ok(), p.why());
        assertEquals(4, p.devices().size());
        Set<RsPos> feeds = new HashSet<>();
        for (DeviceModule.Device d : p.devices()) {
            RsPos h = d.cells().get(0).pos();
            assertEquals(1, h.manhattan(d.feed()), "a feed touches its trapdoor");
            assertFalse(p.hatch().contains(d.feed()), "a feed is on the rim");
            assertTrue(feeds.add(d.feed()));
            assertTrue(d.cells().stream().anyMatch(c -> c.pos().equals(h.up(-4)) && c.block().equals("minecraft:water")));
        }
        DeviceModule.Result r = DeviceModule.planDriven(ground(Set.of()), "trap floor", p.devices(), true, Set.of(),
                new ArrayList<>());
        assertTrue(r.ok(), r.why());
        // the wiring never runs through the pit
        Set<RsPos> pit = new HashSet<>();
        for (RsPos h : p.hatch()) {
            for (int d = 1; d <= 4; d++) {
                pit.add(h.up(-d));
            }
        }
        for (RsCell c : r.module().cells()) {
            if (pit.contains(c.pos())) {
                assertTrue(c.block().equals("minecraft:air") || c.block().equals("minecraft:water"), c.toString());
            }
        }
        List<RsCell> walls = TrapFloor.freeWalls(p.walls(), r.module().cells());
        assertTrue(walls.size() > 8);
        for (RsCell c : walls) {
            assertFalse(pit.contains(c.pos()));
        }
    }

    @Test
    void everySizeIsWiredEveryWayRound() {
        for (RsDir along : RsDir.values()) {
            for (int n = 1; n <= TrapFloor.MAX; n++) {
                TrapFloor.Plan p = TrapFloor.plan(ground(Set.of()), AT, along, n, null);
                assertTrue(p.ok(), p.why());
                assertEquals(n, p.devices().size());
                DeviceModule.Result r = DeviceModule.planDriven(ground(Set.of()), "trap floor", p.devices(), true,
                        Set.of(), new ArrayList<>());
                assertTrue(r.ok(), n + " " + along + ": " + r.why());
            }
        }
    }

    @Test
    void itNeverDigsIntoWhatHeBuilt() {
        TrapFloor.Plan p = TrapFloor.plan(ground(Set.of(AT.up(-2))), AT, RsDir.SOUTH, 1, TrapFloor.Under.DROP);
        assertFalse(p.ok());
        assertTrue(p.why().contains("dig into"), p.why());
    }

    @Test
    void itNeverGoesUnderSomethingOfHisStandingOnTheFloor() {
        var p = TrapFloor.plan(ground(Set.of(new RsPos(0, -60, 0))), AT, RsDir.SOUTH, 1, TrapFloor.Under.DROP);
        assertFalse(p.ok());
        assertTrue(p.why().contains("stands on the floor"), p.why());
    }
}
