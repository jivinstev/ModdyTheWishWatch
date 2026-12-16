package com.moddingfromamod.redstone;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * <b>Hidden stairs</b>: a hatch of two iron trapdoors flush in the floor, over a stairway that goes down four steps to a
 * small room dug under it (a secret base under the house). A switch at the top opens the hatch; a button in the room
 * opens it from below, so nobody is shut in down there.
 *
 * <p>The stairs run {@code along} from {@code ground} (the floor block where the hatch starts). Each trapdoor is a device
 * fed from the floor beside it, on alternate sides, its torch column going down beside the stairway. The stairway and
 * the room are dug only out of plain ground: never into a block he placed. Pure: it reads only a {@link WorldView}.
 */
public final class HiddenStairs {

    /** Steps down from the floor to the room. */
    public static final int STEPS = 4;
    /** The room at the bottom: how far it runs on, how wide, how tall. */
    static final int ROOM_LONG = 3;
    static final int ROOM_WIDE = 3;
    static final int ROOM_TALL = 3;
    static final String DOOR = "minecraft:iron_trapdoor";

    /** The hatch as devices (the first carrying every cell dug or stepped), the walls as casing, where a switch goes below. */
    public record Plan(List<DeviceModule.Device> devices, List<RsCell> walls, List<RsPos> hatch, List<RsPos> below,
                       RsPos room, String why) {
        public boolean ok() {
            return why == null;
        }

        static Plan fail(String why) {
            return new Plan(List.of(), List.of(), List.of(), List.of(), null, why);
        }
    }

    private HiddenStairs() {
    }

    static RsPos at(RsPos g, RsDir along, int r, int c, int dy) {
        RsDir across = along.clockwise();
        return g.plus(along.dx() * r + across.dx() * c, dy, along.dz() * r + across.dz() * c);
    }

    /**
     * @param ground the floor block where the hatch starts
     * @param along  the way down: the stairs descend this way
     * @param stairs the stairs' block (its own material, e.g. "minecraft:stone_brick_stairs")
     */
    public static Plan plan(WorldView w, RsPos ground, RsDir along, String stairs) {
        Map<RsPos, RsCell> dug = new LinkedHashMap<>();     // every cell the stairway and the room take
        List<RsPos> hatch = List.of(at(ground, along, 0, 0, 0), at(ground, along, 1, 0, 0));
        for (RsPos h : hatch) {
            WorldView.Kind k = w.kind(h);
            if (k != WorldView.Kind.NATURAL && k != WorldView.Kind.SOLID && k != WorldView.Kind.AIR) {
                return Plan.fail("the floor at " + h + " is " + w.blockId(h) + " (the hatch goes in plain floor or "
                        + "ground)");
            }
            // something of his standing on that floor (a lantern, a bed, a chest) would drop when it opens
            WorldView.Kind above = w.kind(h.up(1));
            if (above != WorldView.Kind.AIR && above != WorldView.Kind.NATURAL) {
                return Plan.fail(w.blockId(h.up(1)) + " stands on the floor at " + h + " (the hatch only goes where "
                        + "nothing of his stands on it: pick a clear patch of floor)");
            }
        }
        String up = along.opposite().id();
        for (int r = 0; r < STEPS; r++) {
            RsPos step = at(ground, along, r, 0, -1 - r);
            dug.put(step, RsCell.of(step, stairs, RsCell.Role.PART, "facing", up, "half", "bottom", "shape", "straight",
                    "waterlogged", "false"));
            for (int dy = -r; dy <= -r + 1; dy++) {
                if (dy >= 0) {
                    continue;      // the hatch's own level and above: the hatch, the room he is in
                }
                RsPos p = at(ground, along, r, 0, dy);
                dug.put(p, RsCell.of(p, "minecraft:air", RsCell.Role.CLEAR));
            }
        }
        int floorY = -1 - STEPS;       // the room's floor, a step below the last stair
        int from = -(ROOM_WIDE - 1) / 2;
        for (int r = STEPS; r < STEPS + ROOM_LONG; r++) {
            for (int c = from; c < from + ROOM_WIDE; c++) {
                for (int dy = floorY + 1; dy <= floorY + ROOM_TALL; dy++) {
                    RsPos p = at(ground, along, r, c, dy);
                    dug.put(p, RsCell.of(p, "minecraft:air", RsCell.Role.CLEAR));
                }
            }
        }
        for (RsPos p : dug.keySet()) {
            WorldView.Kind k = w.kind(p);
            if (k != WorldView.Kind.NATURAL && k != WorldView.Kind.AIR) {
                return Plan.fail("the stairs would dig into " + w.blockId(p) + " at " + p + " (only plain ground is "
                        + "dug)");
            }
        }
        // the walls, floor and ceiling of what is dug, below the floor's own level
        Set<RsPos> inside = new LinkedHashSet<>(dug.keySet());
        inside.addAll(hatch);
        List<RsCell> walls = new ArrayList<>();
        Set<RsPos> seen = new LinkedHashSet<>();
        for (RsPos p : dug.keySet()) {
            List<RsPos> round = new ArrayList<>(List.of(p.up(1), p.up(-1)));
            for (RsDir d : RsDir.values()) {
                round.add(p.step(d));
            }
            for (RsPos n : round) {
                if (inside.contains(n) || n.y() >= ground.y() || !seen.add(n)) {
                    continue;
                }
                WorldView.Kind k = w.kind(n);
                if (k == WorldView.Kind.LOCKED || k == WorldView.Kind.OTHER || k == WorldView.Kind.FLUID) {
                    return Plan.fail("the stairs' wall would be " + w.blockId(n) + " at " + n);
                }
                walls.add(RsCell.of(n, "minecraft:stone", RsCell.Role.CASING));
            }
        }
        List<DeviceModule.Device> devs = new ArrayList<>();
        for (int i = 0; i < hatch.size(); i++) {
            RsPos h = hatch.get(i);
            RsPos feed = at(ground, along, i, i == 0 ? 1 : -1, 0);       // alternate sides: never side by side
            List<RsCell> cells = new ArrayList<>();
            // facing across the way down: an open trapdoor stands against the side of its cell it faces away from,
            // so facing along would stand it across the stairs, in the way of whoever goes down
            cells.add(RsCell.of(h, DOOR, RsCell.Role.PART, "facing", along.clockwise().id(), "half", "top", "open", "false",
                    "powered", "false", "waterlogged", "false"));
            if (i == 0) {
                cells.addAll(dug.values());
            }
            devs.add(new DeviceModule.Device(cells, List.of(new Expect(h, DOOR + "[open=false]", DOOR + "[open=true]",
                    "a trapdoor")), feed, "a trapdoor"));
        }
        // a button in the room, on its floor by the foot of the stairs (the ground it stands on), best first
        List<RsPos> below = new ArrayList<>();
        for (int c : new int[] {from, from + ROOM_WIDE - 1}) {
            below.add(at(ground, along, STEPS, c, floorY));
        }
        below.add(at(ground, along, STEPS + ROOM_LONG - 1, 0, floorY));
        return new Plan(devs, walls, hatch, below, at(ground, along, STEPS + 1, 0, floorY + 1), null);
    }
}
