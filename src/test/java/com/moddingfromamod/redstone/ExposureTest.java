package com.moddingfromamod.redstone;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class ExposureTest {

    static final Predicate<String> OPEN = id -> id.equals("minecraft:air") || id.endsWith("_door");
    static final Predicate<String> WANTED = id -> id.equals("minecraft:redstone_lamp") || id.equals("minecraft:lever");

    /** Ground: stone at y <= 0, air above. */
    static Map<RsPos, String> world() {
        return new HashMap<>();
    }

    static String at(Map<RsPos, String> w, RsPos p) {
        return w.getOrDefault(p, p.y() <= 0 ? "minecraft:stone" : "minecraft:air");
    }

    @Test
    void aBuriedWireIsHiddenAndAnOpenOneIsSeen() {
        Map<RsPos, String> w = world();
        Map<RsPos, String> mech = new HashMap<>();
        RsPos buried = new RsPos(0, -2, 0);
        w.put(buried, "minecraft:redstone_wire");
        mech.put(buried, "minecraft:stone");
        var r = Exposure.measure(p -> at(w, p), OPEN, mech, WANTED);
        assertEquals(0, r.facesSeen());

        RsPos onTop = new RsPos(3, 1, 0);
        w.put(onTop, "minecraft:redstone_wire");
        mech.put(onTop, "minecraft:air");
        r = Exposure.measure(p -> at(w, p), OPEN, mech, WANTED);
        assertEquals(1, r.cellsSeen());
        assertEquals(5, r.facesSeen(), "up and four sides open; the ground below is not");
    }

    @Test
    void aSealedAirPocketIsNotOpenSpace() {
        Map<RsPos, String> w = world();
        Map<RsPos, String> mech = new HashMap<>();
        RsPos torch = new RsPos(0, -3, 0);
        w.put(torch, "minecraft:redstone_torch");
        w.put(new RsPos(1, -3, 0), "minecraft:air");       // a pocket beside it, sealed by stone
        mech.put(torch, "minecraft:stone");
        assertEquals(0, Exposure.measure(p -> at(w, p), OPEN, mech, WANTED).facesSeen());
    }

    @Test
    void aPistonBehindAWallBlockIsHiddenButShowsWithoutIt() {
        Map<RsPos, String> w = world();
        Map<RsPos, String> mech = new HashMap<>();
        RsPos piston = new RsPos(0, 1, 0);
        w.put(piston, "minecraft:sticky_piston[facing=east]");
        mech.put(piston, "minecraft:bricks");
        // enclosed on every side but east (the doorway, which is a door)
        for (int[] d : new int[][]{{-1, 0, 0}, {0, 1, 0}, {0, 0, 1}, {0, 0, -1}}) {
            w.put(piston.plus(d[0], d[1], d[2]), "minecraft:bricks");
        }
        w.put(piston.plus(1, 0, 0), "minecraft:oak_door");
        var r = Exposure.measure(p -> at(w, p), OPEN, mech, WANTED);
        assertEquals(1, r.facesSeen(), "only its head side, at the door");
        w.remove(piston.plus(0, 0, 1));
        assertEquals(2, Exposure.measure(p -> at(w, p), OPEN, mech, WANTED).facesSeen());
    }

    @Test
    void aCasingBlockStandingInTheOpenIsAddedInTheOpenButALampIsNot() {
        Map<RsPos, String> w = world();
        Map<RsPos, String> mech = new HashMap<>();
        RsPos casing = new RsPos(0, 1, 0), lamp = new RsPos(4, 1, 0), filled = new RsPos(8, -1, 0);
        w.put(casing, "minecraft:bricks");
        mech.put(casing, "minecraft:air");
        w.put(lamp, "minecraft:redstone_lamp[lit=false]");
        mech.put(lamp, "minecraft:air");
        w.put(filled, "minecraft:bricks");
        mech.put(filled, "minecraft:stone");     // was solid: not added in the open
        var r = Exposure.measure(p -> at(w, p), OPEN, mech, WANTED);
        assertEquals(1, r.addedInOpen());
        assertEquals(0, r.facesSeen());
    }

    @Test
    void lumpsCountFaceConnectedGroups() {
        java.util.Set<RsPos> cells = new java.util.HashSet<>();
        cells.add(new RsPos(0, 1, 0));
        cells.add(new RsPos(0, 2, 0));          // one pillar
        cells.add(new RsPos(3, 1, 0));          // another
        cells.add(new RsPos(4, 2, 1));          // diagonal to nothing: its own
        assertEquals(3, Exposure.lumps(cells));
    }
}
