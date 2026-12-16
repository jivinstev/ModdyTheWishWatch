package com.moddingfromamod.redstone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The sorter's row on the fake world (natural ground y <= -61, air above). */
class SorterTest {

    static final RsPos AT = new RsPos(0, -61, 0);

    @Test
    void aRowOfChestsWayInFirstEverythingElseLastFacingHim() {
        for (RsDir in : RsDir.values()) {
            Sorter.Plan p = Sorter.plan(TrapFloorTest.ground(Set.of()), AT, in, 3);
            assertTrue(p.ok(), p.why());
            assertEquals(3, p.chests().size());
            assertEquals(in.opposite(), p.front(), "the chests face back the way he came");
            // one straight row: way in, the three, the rest
            RsDir a = RsDir.between(p.input(), p.chests().get(0));
            RsPos c = p.input();
            for (RsPos next : p.chests()) {
                c = c.step(a);
                assertEquals(c, next);
            }
            assertEquals(c.step(a), p.rest());
            long chests = p.cells().stream().filter(x -> x.block().equals("minecraft:chest")).count();
            assertEquals(5, chests);
            assertTrue(p.cells().stream().anyMatch(x -> x.block().equals("minecraft:hopper")
                    && x.pos().equals(p.input().up(1))), "a hopper on the way in");
            // chests stand on the floor at his feet
            assertEquals(AT.y() + 1, p.input().y());
        }
    }

    @Test
    void itNeverReplacesAnythingAndPrefersAWallBehind() {
        // a wall running east-west one block north of the spot, at feet height
        Set<RsPos> wall = new HashSet<>();
        for (int x = -8; x <= 8; x++) {
            wall.add(new RsPos(x, -60, -1));
            wall.add(new RsPos(x, -59, -1));
        }
        Sorter.Plan p = Sorter.plan(TrapFloorTest.ground(wall), AT, RsDir.NORTH, 2);
        assertTrue(p.ok(), p.why());
        for (RsCell c : p.cells()) {
            assertFalse(wall.contains(c.pos()), "replaced his " + c.pos());
        }
        assertEquals(RsDir.SOUTH, p.front());
        assertTrue(wall.contains(p.input().step(p.front().opposite())), "backed onto his wall");
    }

    @Test
    void tooManyKindsOrNoRoomSaySo() {
        assertFalse(Sorter.plan(TrapFloorTest.ground(Set.of()), AT, RsDir.NORTH, Sorter.MAX + 1).ok());
        assertFalse(Sorter.plan(TrapFloorTest.ground(Set.of()), AT, RsDir.NORTH, 0).ok());
        // a closet: air only in one cell
        WorldView closet = new WorldView() {
            @Override
            public Kind kind(RsPos p) {
                return p.equals(AT.up(1)) || p.equals(AT.up(2)) ? Kind.AIR : Kind.SOLID;
            }

            @Override
            public String blockId(RsPos p) {
                return kind(p).name();
            }
        };
        Sorter.Plan p = Sorter.plan(closet, AT, RsDir.NORTH, 2);
        assertFalse(p.ok());
        assertTrue(p.why().contains("no straight run"), p.why());
    }
}
