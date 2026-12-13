package com.moddingfromamod.redstone;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * How a device is MOUNTED in a building or outside: a small named menu the agent picks from the wish's words, and the
 * geometry of each, which code works out. Pure.
 *
 * <ul>
 *   <li>{@code floor}: set flush into the floor (or the ground), its redstone in a column under it.</li>
 *   <li>{@code post}: standing on a post two blocks up (a lamp post); the column runs down through the post.</li>
 *   <li>{@code ceiling}: set flush into the ceiling (a ceiling light; a dispenser facing down: a shower).</li>
 *   <li>{@code pendant}: hanging one block under the ceiling.</li>
 *   <li>{@code wall}: on a wall (a lamp: a sconce at head height; a dispenser: in the wall facing out, a port).</li>
 * </ul>
 *
 * A ceiling, pendant or wall device is fed DIRECTLY: its feed is the cell beside it, inside the ceiling or the wall,
 * where the engine keeps a redstone block while it is on; caps in the building's own block close that pocket in, so
 * nothing of it shows from inside. Being direct, it cannot be on at rest (that needs a torch to invert), so those
 * mounts are for devices a switch turns ON.
 */
public final class Mounts {

    private Mounts() {
    }

    /** The menu. */
    public enum Mount {
        FLOOR, POST, CEILING, PENDANT, WALL;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** Null for an empty word; else the mount, or an exception naming the menu. */
        public static Mount parse(String s) {
            if (s == null || s.isBlank()) {
                return null;
            }
            try {
                return valueOf(s.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("mount is one of floor, post, ceiling, pendant, wall");
            }
        }

        /** True when the device is fed directly from the cell beside it (no torch column, never on at rest). */
        public boolean direct() {
            return this == CEILING || this == PENDANT || this == WALL;
        }
    }

    /** Where one mounted device goes: its cell, its feed, the caps that hide the feed, and which way it faces. */
    public record Spot(RsPos device, RsPos feed, List<RsCell> caps, String facing) {
    }

    /**
     * Ceiling spots over the building's floor: above an even grid of floor cells, the first solid block overhead is the
     * ceiling. {@code hang}: the device hangs one under it (a pendant; the ceiling must be at least 4 above the floor so
     * a player still walks under it), else it replaces the ceiling block. The feed is the cell above the device, capped
     * above and round its sides in the ceiling's own block.
     */
    public static List<Spot> ceiling(WorldView w, int[] box, int count, Set<RsPos> avoid, int gap, boolean hang) {
        List<RsPos> floor = Devices.floorGrid(w, box, Math.max(count * 4, 24), avoid, gap);
        List<Spot> out = new ArrayList<>();
        for (RsPos p : floor) {
            if (out.size() >= count) {
                break;
            }
            RsPos roof = null;
            for (int y = p.y() + 3; y <= box[4] + 2; y++) {
                RsPos q = new RsPos(p.x(), y, p.z());
                if (!Doorway.passable(w, q)) {
                    roof = q;
                    break;
                }
            }
            if (roof == null || !Doorway.wall(w, roof)) {
                continue;            // open sky, or a glass or slab ceiling: nothing to set a device into
            }
            boolean room = roof.y() - p.y() >= 4;
            if (hang && !room) {
                continue;            // a pendant at head height would block the room
            }
            // a roof one block thick cannot hide a feed above a light set into it (its caps stood on the roof, five
            // blocks a light: measured, t007 and t022): hang the light just under it instead, fed from the roof block
            // itself, which shows one cap on the roof and nothing inside
            boolean thin = Doorway.passable(w, roof.up(1));
            RsPos device = hang || thin && room ? roof.up(-1) : roof;
            RsPos feed = device.up(1);
            if (!feedable(w, feed) || near(feed, avoid, 1) || near(device, avoid, 1)) {
                continue;
            }
            String mat = material(w, roof);
            List<RsCell> caps = new ArrayList<>();
            caps.add(RsCell.of(feed.up(1), mat, RsCell.Role.CASING));
            for (RsDir d : RsDir.values()) {
                caps.add(RsCell.of(feed.step(d), mat, RsCell.Role.CASING));
            }
            out.add(new Spot(device, feed, caps, "down"));
        }
        return out;
    }

    /**
     * Wall spots on the building's outer walls, {@code height} above the floor. {@code port}: the device is set INTO
     * the wall facing out (a dispenser firing out of the building), fed from the wall block under it; else it stands
     * against the wall's inner face (a sconce), fed from the wall block behind it, which is capped outside.
     * {@code side}: only the wall facing that way, or any when null. Spots near a door are left out.
     */
    public static List<Spot> wall(WorldView w, int[] box, int count, int height, RsDir side, boolean port, int gap) {
        return wall(w, box, count, height, side, port, gap, Set.of());
    }

    /** As above, keeping every device and feed a block clear of {@code avoid} (another mechanism's redstone). */
    public static List<Spot> wall(WorldView w, int[] box, int count, int height, RsDir side, boolean port, int gap,
                                  Set<RsPos> avoid) {
        List<RsPos> floor = Devices.floorGrid(w, box, 1, Set.of(), 1);
        if (floor.isEmpty()) {
            return List.of();
        }
        int fy = floor.get(0).y();
        int y = fy + height;
        List<Spot> found = new ArrayList<>();
        for (RsDir out : RsDir.values()) {
            if (side != null && out != side) {
                continue;
            }
            RsDir in = out.opposite();
            RsDir along = out.clockwise();
            // the wall on this side: walking out from the middle of the floor, the first solid block at this height
            int cx = (box[0] + box[3]) / 2, cz = (box[2] + box[5]) / 2;
            int span = Math.max(box[3] - box[0], box[5] - box[2]);
            for (int t = -span; t <= span; t++) {
                RsPos start = new RsPos(cx + along.dx() * t, y, cz + along.dz() * t);
                RsPos wallCell = null;
                for (int k = 0; k <= span; k++) {
                    RsPos q = start.plus(out.dx() * k, 0, out.dz() * k);
                    if (!inBox(q, box, 1)) {
                        break;
                    }
                    if (!Doorway.passable(w, q)) {
                        wallCell = q;
                        break;
                    }
                }
                if (wallCell == null || !Doorway.wall(w, wallCell) || nearDoor(w, wallCell)) {
                    continue;
                }
                RsPos inner = wallCell.step(in), outer = wallCell.step(out);
                if (!Doorway.passable(w, inner)) {
                    continue;
                }
                String mat = material(w, wallCell);
                List<RsCell> caps = new ArrayList<>();
                Spot s;
                if (port) {
                    if (!Doorway.passable(w, outer)) {
                        continue;       // a port must open onto air to fire into
                    }
                    RsPos feed = wallCell.up(-1);
                    if (!feedable(w, feed)) {
                        continue;
                    }
                    caps.add(RsCell.of(feed.step(in), mat, RsCell.Role.CASING));
                    caps.add(RsCell.of(feed.step(out), mat, RsCell.Role.CASING));
                    caps.add(RsCell.of(feed.up(-1), mat, RsCell.Role.CASING));
                    caps.add(RsCell.of(feed.step(along), mat, RsCell.Role.CASING));
                    caps.add(RsCell.of(feed.step(along.opposite()), mat, RsCell.Role.CASING));
                    s = new Spot(wallCell, feed, caps, out.id());
                } else {
                    if (!feedable(w, wallCell)) {
                        continue;
                    }
                    caps.add(RsCell.of(outer, mat, RsCell.Role.CASING));
                    caps.add(RsCell.of(wallCell.up(1), mat, RsCell.Role.CASING));
                    caps.add(RsCell.of(wallCell.up(-1), mat, RsCell.Role.CASING));
                    caps.add(RsCell.of(wallCell.step(along), mat, RsCell.Role.CASING));
                    caps.add(RsCell.of(wallCell.step(along.opposite()), mat, RsCell.Role.CASING));
                    s = new Spot(inner, wallCell, caps, in.id());
                }
                if (near(s.feed(), avoid, 1) || near(s.device(), avoid, 1)) {
                    continue;
                }
                if (found.stream().noneMatch(o -> o.device().equals(s.device()))) {
                    found.add(s);
                }
            }
        }
        List<RsPos> spread = Devices.spread(found.stream().map(Spot::device).toList(), count, gap);
        return found.stream().filter(s -> spread.contains(s.device())).toList();
    }

    /** A feed cell may be air, ground, or a built solid block (it is cleared to a pocket); never anything else. */
    static boolean feedable(WorldView w, RsPos p) {
        WorldView.Kind k = w.kind(p);
        return k == WorldView.Kind.AIR || k == WorldView.Kind.NATURAL || k == WorldView.Kind.SOLID;
    }

    /** The block a cap is made of: the building's own block there, else stone. */
    static String material(WorldView w, RsPos p) {
        if (w.kind(p) == WorldView.Kind.SOLID && w.conductor(p)) {
            String id = w.blockId(p);
            return id.contains(":") ? id : "minecraft:" + id;
        }
        return "minecraft:stone";
    }

    static boolean near(RsPos p, Set<RsPos> avoid, int r) {
        if (avoid.isEmpty()) {
            return false;
        }
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (avoid.contains(p.plus(dx, dy, dz))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    static boolean inBox(RsPos q, int[] box, int margin) {
        return q.x() >= box[0] - margin && q.x() <= box[3] + margin && q.z() >= box[2] - margin
                && q.z() <= box[5] + margin;
    }

    static boolean nearDoor(WorldView w, RsPos p) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    String id = w.blockId(p.plus(dx, dy, dz));
                    if (id.endsWith("_door") || id.contains("piston")) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
