package com.moddingfromamod.redstone;

import java.util.ArrayList;
import java.util.List;

/**
 * A flush sticky-piston door, 1 or 2 wide and 2 tall, set into a wall. Proven in a vanilla 1.21.8 lab before it was
 * written here (docs/REDSTONE.md §3):
 * <ul>
 *   <li>Each side has two sticky pistons stacked in the wall, facing the opening, with the door's blocks parked in the
 *       wall beside the opening while the door is open.</li>
 *   <li>Behind each column is a torch tower: block, torch, block, torch, block, from channel depth up. The lower torch
 *       inverts the channel, and the upper torch inverts it back, so both pistons follow the channel. The upper torch
 *       powers the lower piston directly, and the top block, strongly powered by that torch, powers the upper piston.
 *       Nothing depends on quasi-connectivity.</li>
 *   <li>At channel depth (3 below the floor) a wire bridge runs under the doorway between the two towers. A wire
 *       arrives at the bridge from in front or from behind.</li>
 * </ul>
 * Polarity, chosen per door: {@code opensOnPower = false} (a switch that CLOSES it: two torches, channel 3 below the
 * floor; at rest the door is open) or {@code true} (a button, plate or switch that OPENS it: three torches, channel 5
 * below; at rest the door is shut). An odd number of torches inverts, an even number does not.
 *
 * <p>Local frame ({@link Frame}): the opening's lower-left cell is (0, 0, 0); u runs along the wall; w = 0 is the wall's
 * outer layer.
 */
public final class PistonDoor {

    public static final int CHANNEL_DY = -3;
    /** The channel's depth for a door that OPENS on power (one more inversion, two more blocks of tower). */
    public static final int CHANNEL_DY_OPENS = -5;

    private PistonDoor() {
    }

    /**
     * @param f        the frame
     * @param width    1 or 2
     * @param material the door's block (also the casing at floor level); should be a full solid block
     * @param towerTop a full solid conducting block for the top of each tower (the wall's own block where it conducts)
     */
    public static Module plan(Frame f, int width, String material, String towerTop) {
        return plan(f, width, material, towerTop, towerTop, false);
    }

    public static Module plan(Frame f, int width, String material, String towerTop, String wallBlock) {
        return plan(f, width, material, towerTop, wallBlock, false);
    }

    /**
     * {@code material} is what the door is made of (it fills the doorway when shut); {@code wallBlock} is the wall's
     * own block, which every visible casing is made of so the mechanism reads as wall.
     */
    public static Module plan(Frame f, int width, String material, String towerTop, String wallBlock,
                              boolean opensOnPower) {
        int cdy = opensOnPower ? CHANNEL_DY_OPENS : CHANNEL_DY;
        if (width < 1 || width > 2) {
            throw new IllegalArgumentException("a piston door is 1 or 2 wide, not " + width);
        }
        List<RsCell> cells = new ArrayList<>();
        List<Expect> expects = new ArrayList<>();
        // the opening: clear at rest (open); filled with the door's blocks when the channel is on (closed)
        for (int u = 0; u < width; u++) {
            for (int dy = 0; dy < 2; dy++) {
                cells.add(RsCell.of(f.at(u, dy, 0), "minecraft:air", RsCell.Role.CLEAR));
                expects.add(opensOnPower ? new Expect(f.at(u, dy, 0), material, "minecraft:air", "the doorway")
                        : new Expect(f.at(u, dy, 0), "minecraft:air", material, "the doorway"));
            }
        }
        side(f, cells, expects, -1, f.alongPlus(), material, towerTop, wallBlock, cdy, opensOnPower);
        if (width == 2) {
            side(f, cells, expects, width, f.alongMinus(), material, towerTop, wallBlock, cdy, opensOnPower);
        }
        // the bridge under the doorway at channel depth, from the left tower to the right tower (or to u=0 when 1 wide)
        int bridgeTo = width == 2 ? width + 1 : 0;
        for (int u = -2; u <= bridgeTo; u++) {
            cells.add(RsCell.of(f.at(u, cdy - 1, 0), "minecraft:stone", RsCell.Role.CASING));
            cells.add(RsCell.of(f.at(u, cdy, 0), "minecraft:redstone_wire", RsCell.Role.CHANNEL));
        }
        // ports: in front of and behind the bridge's INNER cells, so several switches can join. Never beside an end
        // cell that feeds a tower: a wire joining there turns the end into a corner, and a corner no longer points
        // into the tower's block, so the tower is never powered (measured: every door fired that way stayed put).
        List<RsPos> ports = new ArrayList<>();
        int lastInner = width == 2 ? bridgeTo - 1 : bridgeTo;
        for (int u = -1; u <= lastInner; u++) {
            ports.add(f.at(u, cdy, -1));
            ports.add(f.at(u, cdy, 1));
        }
        List<String> notes = List.of("a flush sticky-piston door " + width + " wide and 2 tall: "
                + (opensOnPower ? "switched on (or pressed, or stood on) it OPENS, and it is shut the rest of the time"
                        : "switched on it CLOSES, switched off it opens"));
        return new Module("piston_door", cells, expects, ports, f.origin().y() + cdy, notes);
    }

    /** One side: parked blocks, two pistons and the torch tower. {@code parkU} is the parked column's u. */
    private static void side(Frame f, List<RsCell> cells, List<Expect> expects, int parkU, RsDir toOpening,
                             String material, String towerTop, String wallBlock, int cdy, boolean opensOnPower) {
        int step = parkU < 0 ? -1 : 1;                 // away from the opening along u
        int pistonU = parkU + step;
        int towerU = pistonU + step;
        String facing = toOpening.id();
        for (int dy = 0; dy < 2; dy++) {
            cells.add(RsCell.of(f.at(parkU, dy, 0), material, RsCell.Role.PART));
            cells.add(RsCell.of(f.at(pistonU, dy, 0), "minecraft:sticky_piston", RsCell.Role.PART,
                    "facing", facing, "extended", "false"));
            String ret = "minecraft:sticky_piston[extended=false]", ext = "minecraft:sticky_piston[extended=true]";
            expects.add(opensOnPower ? new Expect(f.at(pistonU, dy, 0), ext, ret, "a door piston")
                    : new Expect(f.at(pistonU, dy, 0), ret, ext, "a door piston"));
        }
        // the tower, channel depth up to the top piston's height: a block at the channel, then torch and block
        // alternately, the last torch at floor level beside the lower piston and the top block beside the upper one.
        // Each torch is placed in its RESTING state (the channel off): the lowest is lit, then they alternate. Placed
        // lit when it should be out, a torch pulses the sticky pistons for the 2 ticks it takes to go out, and a
        // sticky piston given a short pulse spits its block (measured: the doorway built shut).
        cells.add(RsCell.of(f.at(towerU, cdy - 1, 0), "minecraft:stone", RsCell.Role.CASING));
        boolean lit = true;
        for (int dy = cdy; dy <= 0; dy++) {
            if ((dy - cdy) % 2 == 0) {
                cells.add(RsCell.of(f.at(towerU, dy, 0), "minecraft:stone", RsCell.Role.PART));
            } else {
                cells.add(RsCell.of(f.at(towerU, dy, 0), "minecraft:redstone_torch", RsCell.Role.PART,
                        "lit", String.valueOf(lit)));
                lit = !lit;
            }
        }
        cells.add(RsCell.of(f.at(towerU, 1, 0), towerTop, RsCell.Role.PART));
        // casing: round the buried torch, and a pillar of the wall's own blocks over the pistons and the tower on
        // both faces, so neither a piston's side nor a torch shows (measured on film: both did, and stone casing
        // stood proud of the grass). The row at floor level -1 is the wall's material too, in case it is exposed.
        for (int w : new int[]{-1, 1}) {
            for (int dy = cdy + 1; dy <= -2; dy++) {
                cells.add(RsCell.of(f.at(towerU, dy, w), "minecraft:stone", RsCell.Role.CASING));
            }
            cells.add(RsCell.of(f.at(towerU, -1, w), wallBlock, RsCell.Role.CASING));
            for (int u : new int[]{pistonU, towerU}) {
                for (int dy = 0; dy < 2; dy++) {
                    cells.add(RsCell.of(f.at(u, dy, w), wallBlock, RsCell.Role.CASING));
                }
            }
        }
        // and the block beyond the tower, so the tower's torches touch nothing but their own blocks
        for (int dy = cdy + 1; dy <= 0; dy++) {
            cells.add(RsCell.of(f.at(towerU + step, dy, 0), dy >= -1 ? wallBlock : "minecraft:stone", RsCell.Role.CASING));
        }
    }

    /** How far the thick door's surround reaches along the wall on each side of the opening (pistons, tower, beyond). */
    public static final int THICK_REACH = 4;

    /**
     * The THICK door (spike A): the same mechanism set back one block into the building, so the wall's outer face stays
     * flat with a doorway one block deep, and on the inside the mechanism is one solid block of wall 3 deep and 3 tall
     * (a lintel over the opening), the same on both sides of the doorway, instead of a pillar beside each piston on
     * both faces. {@code trim}, when given, is what the visible surround is made of (a vault surround in iron, a
     * gatehouse in stone bricks): the frame round the opening on the outer face and the whole inner face. Otherwise it
     * is the wall's own block and only fills what is not wall already.
     *
     * <p>Cells it needs clear: {@code thickRoom} lists them. The caller checks them before choosing this style.
     */
    public static Module thick(Frame f, int width, String material, String towerTop, String wallBlock,
                               boolean opensOnPower, String trim) {
        Frame back = new Frame(f.at(0, 0, 1), f.alongPlus(), f.inward());
        Module inner = plan(back, width, material, towerTop, wallBlock, opensOnPower);
        java.util.LinkedHashMap<RsPos, RsCell> cells = new java.util.LinkedHashMap<>();
        for (RsCell c : inner.cells()) {
            cells.putIfAbsent(c.pos(), c);
        }
        boolean trimmed = trim != null && !trim.isEmpty();
        String face = trimmed ? trim : wallBlock;
        RsCell.Role faceRole = trimmed ? RsCell.Role.PART : RsCell.Role.CASING;
        int lo = -THICK_REACH, hi = width - 1 + THICK_REACH;
        for (int u = lo; u <= hi; u++) {
            boolean opening = u >= 0 && u < width;
            for (int dy = 0; dy <= 2; dy++) {
                // the outer face (the wall itself): the opening clear; a frame of trim round it; the rest kept wall
                if (opening && dy < 2) {
                    cells.put(f.at(u, dy, 0), RsCell.of(f.at(u, dy, 0), "minecraft:air", RsCell.Role.CLEAR));
                } else if (trimmed && u >= -1 && u <= width) {
                    cells.put(f.at(u, dy, 0), RsCell.of(f.at(u, dy, 0), trim, RsCell.Role.PART));
                } else {
                    cells.putIfAbsent(f.at(u, dy, 0), RsCell.of(f.at(u, dy, 0), wallBlock, RsCell.Role.CASING));
                }
                // the mechanism's own layer: whatever the mechanism does not use is wall, and the lintel over all
                cells.putIfAbsent(f.at(u, dy, 1), RsCell.of(f.at(u, dy, 1), wallBlock, RsCell.Role.CASING));
                // the inner face: the opening clear, the rest the surround
                if (opening && dy < 2) {
                    cells.put(f.at(u, dy, 2), RsCell.of(f.at(u, dy, 2), "minecraft:air", RsCell.Role.CLEAR));
                } else {
                    cells.put(f.at(u, dy, 2), RsCell.of(f.at(u, dy, 2), face, faceRole));
                }
            }
        }
        List<String> notes = new ArrayList<>(inner.notes());
        notes.add("set back in a thick wall: the outside stays flat, and inside the mechanism is one block of "
                + (trimmed ? Exposure.base(trim).replace("minecraft:", "").replace('_', ' ') : "wall")
                + " 3 deep round the doorway");
        return new Module(inner.kind(), new ArrayList<>(cells.values()), inner.expects(), inner.ports(),
                inner.channelY(), notes);
    }

    /** The cells the thick door builds into on the inside (they must be open room), and the step in past it. */
    public static List<RsPos> thickRoom(Frame f, int width) {
        List<RsPos> out = new ArrayList<>();
        for (int u = -THICK_REACH; u <= width - 1 + THICK_REACH; u++) {
            for (int dy = 0; dy <= 2; dy++) {
                out.add(f.at(u, dy, 1));
                out.add(f.at(u, dy, 2));
            }
        }
        for (int u = 0; u < width; u++) {
            out.add(f.at(u, 0, 3));
            out.add(f.at(u, 1, 3));
        }
        return out;
    }
}
