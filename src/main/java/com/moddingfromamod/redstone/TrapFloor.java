package com.moddingfromamod.redstone;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * <b>A trap floor</b>: a hatch of iron trapdoors set flush into the floor or the ground, over a pit that is dug under
 * it (a drop, water or lava at the bottom), the trapdoors swinging open while a switch is on.
 *
 * <p>Each trapdoor is a device of its own ({@link DeviceModule}): it is powered from a FEED block on the pit's rim
 * beside it, at the floor's own level, with the feed's torch column going down in the rim. So every trapdoor must touch
 * the rim, and no two feeds may stand side by side (each keeps the cells round its own redstone to itself): a hatch is
 * one row of up to three, or two by two (measured: a third column in two rows has no room for its redstone). The pit under the hatch is the
 * trapdoors' own cells (so the wiring keeps out of it); the walls and the floor of the pit are {@link #walls} casing,
 * added only where the wiring left a cell free.
 *
 * <p>The pit is dug only out of natural ground or air: a trap never digs into a block he placed (a basement, a chest).
 * Pure: it reads only a {@link WorldView}.
 */
public final class TrapFloor {

    /** What is at the bottom of the pit. */
    public enum Under {
        /** An empty pit, four blocks deep: a fall of five onto its floor. */
        DROP,
        /** A pit with a pool of water at the bottom: whoever falls in is caught, not hurt. */
        WATER,
        /** A pit with lava at the bottom. */
        LAVA;

        /** {@code "drop" | "water" | "lava"} (anything else is null). */
        public static Under parse(String s) {
            if (s == null || s.isBlank()) {
                return null;
            }
            try {
                return valueOf(s.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    /** The pit's depth under the floor (the trapdoor's level is 0), the bottom cell included. */
    static final int DEPTH = 4;
    /** The most trapdoors in one hatch. */
    public static final int MAX = 4;
    static final String DOOR = "minecraft:iron_trapdoor";

    /**
     * A hatch: the trapdoors as devices (each carrying its own column of the pit), the walls and floor of the pit
     * as casing, and the cells of the hatch; or why there is none.
     */
    public record Plan(List<DeviceModule.Device> devices, List<RsCell> walls, List<RsPos> hatch, String why) {
        public boolean ok() {
            return why == null;
        }

        static Plan fail(String why) {
            return new Plan(List.of(), List.of(), List.of(), why);
        }
    }

    private TrapFloor() {
    }

    /** Rows along the way in, and trapdoors across it, for {@code count} trapdoors. */
    static int[] shape(int count) {
        int n = Math.max(1, Math.min(MAX, count));
        int rows = n <= 3 ? 1 : 2;
        return new int[] {rows, (n + rows - 1) / rows};
    }

    /** The hatch's cells: centred across {@code ground}, starting at it and running {@code along}. */
    static List<RsPos> hatch(RsPos ground, RsDir along, int count) {
        int[] s = shape(count);
        RsDir across = along.clockwise();
        int from = -(s[1] - 1) / 2;
        List<RsPos> out = new ArrayList<>();
        for (int r = 0; r < s[0]; r++) {
            for (int c = from; c < from + s[1]; c++) {
                out.add(ground.plus(along.dx() * r + across.dx() * c, 0, along.dz() * r + across.dz() * c));
            }
        }
        return out;
    }

    /**
     * @param ground the floor (or ground) block where the hatch starts
     * @param along  the way in: a hatch of two rows runs this way from {@code ground}
     */
    public static Plan plan(WorldView w, RsPos ground, RsDir along, int count, Under under) {
        Under u = under == null ? Under.DROP : under;
        List<RsPos> hatch = hatch(ground, along, count);
        Set<RsPos> foot = new LinkedHashSet<>(hatch);
        int rows = shape(count)[0];
        for (RsPos h : hatch) {
            WorldView.Kind k = w.kind(h);
            if (k != WorldView.Kind.NATURAL && k != WorldView.Kind.SOLID && k != WorldView.Kind.AIR) {
                return Plan.fail("the floor at " + h + " is " + w.blockId(h) + " (a trapdoor goes in plain floor or "
                        + "ground)");
            }
            // something of his standing on that floor (a lantern, a bed, a chest) would drop when it opens
            WorldView.Kind above = w.kind(h.up(1));
            if (above != WorldView.Kind.AIR && above != WorldView.Kind.NATURAL) {
                return Plan.fail(w.blockId(h.up(1)) + " stands on the floor at " + h + " (a trapdoor only goes where "
                        + "nothing of his stands on it: pick a clear patch of floor)");
            }
            for (int d = 1; d <= DEPTH; d++) {
                RsPos p = h.up(-d);
                WorldView.Kind pk = w.kind(p);
                if (pk != WorldView.Kind.NATURAL && pk != WorldView.Kind.AIR) {
                    return Plan.fail("the pit would dig into " + w.blockId(p) + " at " + p + " (only plain ground is "
                            + "dug)");
                }
            }
        }
        // walls: every cell round the pit's side that is not the pit, and the floor under it
        List<RsCell> walls = new ArrayList<>();
        Set<RsPos> seen = new LinkedHashSet<>();
        for (RsPos h : hatch) {
            for (int d = 1; d <= DEPTH + 1; d++) {
                List<RsPos> round = new ArrayList<>();
                if (d <= DEPTH) {
                    for (RsDir dir : RsDir.values()) {
                        round.add(h.up(-d).step(dir));
                    }
                } else {
                    round.add(h.up(-d));
                }
                for (RsPos p : round) {
                    if (foot.contains(new RsPos(p.x(), h.y(), p.z())) && d <= DEPTH) {
                        continue;     // another column of the pit
                    }
                    if (!seen.add(p)) {
                        continue;
                    }
                    WorldView.Kind k = w.kind(p);
                    if (k == WorldView.Kind.LOCKED || k == WorldView.Kind.OTHER || k == WorldView.Kind.FLUID) {
                        return Plan.fail("the pit's wall would be " + w.blockId(p) + " at " + p);
                    }
                    walls.add(RsCell.of(p, "minecraft:stone", RsCell.Role.CASING));
                }
            }
        }
        List<DeviceModule.Device> devs = new ArrayList<>();
        for (RsPos h : hatch) {
            int r = (h.x() - ground.x()) * along.dx() + (h.z() - ground.z()) * along.dz();
            RsDir across = along.clockwise();
            int c = (h.x() - ground.x()) * across.dx() + (h.z() - ground.z()) * across.dz();
            // the rim beside it: behind the first row, beyond the second; a single row's feeds take turns behind and
            // beyond, so no two feeds stand side by side (each feed keeps the cells round it to itself)
            boolean ahead = rows == 2 ? r == 1 : Math.floorMod(c, 2) == 1;
            RsPos feed = ahead ? h.step(along) : h.step(along.opposite());
            List<RsCell> cells = new ArrayList<>();
            cells.add(RsCell.of(h, DOOR, RsCell.Role.PART, "facing", along.id(), "half", "top", "open", "false",
                    "powered", "false", "waterlogged", "false"));
            for (int d = 1; d <= DEPTH; d++) {
                RsPos p = h.up(-d);
                String block = d < DEPTH || u == Under.DROP ? "minecraft:air"
                        : u == Under.WATER ? "minecraft:water" : "minecraft:lava";
                cells.add(RsCell.of(p, block, block.equals("minecraft:air") ? RsCell.Role.CLEAR : RsCell.Role.PART));
            }
            devs.add(new DeviceModule.Device(cells, List.of(new Expect(h, DOOR + "[open=false]", DOOR + "[open=true]",
                    "a trapdoor")), feed, "a trapdoor"));
        }
        return new Plan(devs, walls, hatch, null);
    }

    /**
     * Where a switch for the trap stands (the ground under it), best first: on the way in, one block clear of the
     * hatch, so whoever steps on a plate there walks on into the open floor. {@code fromAhead}: the way in comes from
     * beyond the hatch's far end (a trap outside a building, the hatch running away from it); else from behind
     * {@code ground}.
     */
    public static List<RsPos> switchSpots(RsPos ground, RsDir along, int count, boolean fromAhead) {
        int rows = shape(count)[0];
        RsPos centre = fromAhead ? ground.plus(along.dx() * (rows + 1), 0, along.dz() * (rows + 1))
                : ground.plus(-along.dx() * 2, 0, -along.dz() * 2);
        RsDir across = along.clockwise();
        List<RsPos> out = new ArrayList<>();
        out.add(centre);
        out.add(centre.step(across));
        out.add(centre.step(across.opposite()));
        RsPos further = fromAhead ? centre.step(along) : centre.step(along.opposite());
        out.add(further);
        return out;
    }

    /** The casing cells the wiring left free (a wall cell the wiring uses stays the wiring's). */
    public static List<RsCell> freeWalls(List<RsCell> walls, List<RsCell> module) {
        Set<RsPos> used = new LinkedHashSet<>();
        module.forEach(c -> used.add(c.pos()));
        List<RsCell> out = new ArrayList<>();
        for (RsCell c : walls) {
            if (!used.contains(c.pos())) {
                out.add(c);
            }
        }
        return out;
    }
}
