package com.moddingfromamod.redstone;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * How much of a mechanism a player can see (pure). Two numbers, both measured on the world as it stands:
 * <ul>
 *   <li><b>machinery faces seen</b>: faces of a piston, a redstone torch, wire, a repeater, a comparator, an observer
 *       or a redstone block that touch open space a player can get to. Open space is every open cell (air, a door, a
 *       plant: whatever the caller's {@code open} says) connected to the sky above the mechanism, so a buried wire in
 *       a sealed trench is hidden and a wire in an open ditch is seen. Doors count as open: a player opens them.</li>
 *   <li><b>blocks added in the open</b>: a block the mechanism put where there was open space before (a casing
 *       pillar standing proud of a wall, a post), that is not machinery and not a device the wish asked for, and that
 *       touches that same open space. These are the bumps on a wall.</li>
 * </ul>
 * The region searched is the mechanism's own bounding box, widened by {@link #MARGIN} on every side but the bottom.
 */
public final class Exposure {

    /** How far round the mechanism the open space is searched. */
    public static final int MARGIN = 6;

    private static final int[][] FACES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private Exposure() {
    }

    /** What was measured, with up to eight examples of each. */
    public record Result(int facesSeen, int cellsSeen, List<String> seenWhere, int addedInOpen,
                         List<String> addedWhere, int lumps) {
    }

    /** Machinery a player should not see: the moving and powering parts. Devices and controls are not machinery. */
    public static boolean machinery(String id) {
        String b = base(id);
        return b.endsWith("piston") || b.equals("minecraft:piston_head") || b.equals("minecraft:moving_piston")
                || b.equals("minecraft:redstone_torch") || b.equals("minecraft:redstone_wall_torch")
                || b.equals("minecraft:redstone_wire") || b.equals("minecraft:repeater")
                || b.equals("minecraft:comparator") || b.equals("minecraft:observer")
                || b.equals("minecraft:redstone_block");
    }

    /** A block a wish asks for (a device, a control, a door): seen on purpose, never a bump. */
    public static boolean device(String id) {
        String b = base(id);
        return b.equals("minecraft:redstone_lamp") || b.equals("minecraft:dispenser") || b.equals("minecraft:dropper")
                || b.equals("minecraft:note_block") || b.equals("minecraft:target") || b.equals("minecraft:bell")
                || b.equals("minecraft:jukebox") || b.equals("minecraft:crafter") || b.equals("minecraft:hopper")
                || b.equals("minecraft:daylight_detector") || b.equals("minecraft:tripwire_hook")
                || b.endsWith("_button") || b.endsWith("pressure_plate") || b.equals("minecraft:lever")
                || b.endsWith("door") || b.endsWith("fence_gate") || b.contains("sculk");
    }

    /**
     * @param blockAt   the block id (with or without state) at a position now
     * @param open      whether a block id is open space (light and a player's eye pass it)
     * @param mechanism every position the mechanism set, with the id it held before
     * @param wanted    ids the wish asked for (devices and controls): never counted as added in the open
     */
    public static Result measure(Function<RsPos, String> blockAt, Predicate<String> open,
                                 Map<RsPos, String> mechanism, Predicate<String> wanted) {
        if (mechanism.isEmpty()) {
            return new Result(0, 0, List.of(), 0, List.of(), 0);
        }
        int[] lo = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        int[] hi = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (RsPos p : mechanism.keySet()) {
            lo[0] = Math.min(lo[0], p.x());
            lo[1] = Math.min(lo[1], p.y());
            lo[2] = Math.min(lo[2], p.z());
            hi[0] = Math.max(hi[0], p.x());
            hi[1] = Math.max(hi[1], p.y());
            hi[2] = Math.max(hi[2], p.z());
        }
        int x0 = lo[0] - MARGIN, x1 = hi[0] + MARGIN, y0 = lo[1] - 1, y1 = hi[1] + MARGIN, z0 = lo[2] - MARGIN,
                z1 = hi[2] + MARGIN;
        Set<RsPos> reach = flood(blockAt, open, x0, y0, z0, x1, y1, z1);
        int faces = 0, cells = 0, added = 0;
        Set<RsPos> addedCells = new HashSet<>();
        List<String> seenWhere = new ArrayList<>(), addedWhere = new ArrayList<>();
        for (Map.Entry<RsPos, String> e : mechanism.entrySet()) {
            RsPos p = e.getKey();
            String now = blockAt.apply(p);
            int f = facesOn(p, reach);
            if (machinery(now)) {
                if (f > 0) {
                    faces += f;
                    cells++;
                    if (seenWhere.size() < 8) {
                        seenWhere.add(base(now) + " at " + p + " (" + f + (f == 1 ? " face)" : " faces)"));
                    }
                }
            } else if (f > 0 && open.test(e.getValue()) && !open.test(now) && !wanted.test(base(now))) {
                added++;
                addedCells.add(p);
                if (addedWhere.size() < 8) {
                    addedWhere.add(base(now) + " at " + p);
                }
            }
        }
        return new Result(faces, cells, seenWhere, added, addedWhere, lumps(addedCells));
    }

    /**
     * How many separate lumps the added blocks make (face-connected groups). One surround round a door is one lump; two
     * pillars on each face of a wall are four. Not a judgement of looks, only of how scattered the additions are.
     */
    static int lumps(Set<RsPos> cells) {
        Set<RsPos> left = new HashSet<>(cells);
        int n = 0;
        while (!left.isEmpty()) {
            n++;
            ArrayDeque<RsPos> q = new ArrayDeque<>();
            RsPos first = left.iterator().next();
            left.remove(first);
            q.add(first);
            while (!q.isEmpty()) {
                RsPos p = q.poll();
                for (int[] d : FACES) {
                    RsPos m = p.plus(d[0], d[1], d[2]);
                    if (left.remove(m)) {
                        q.add(m);
                    }
                }
            }
        }
        return n;
    }

    static int facesOn(RsPos p, Collection<RsPos> reach) {
        int n = 0;
        for (int[] d : FACES) {
            if (reach.contains(p.plus(d[0], d[1], d[2]))) {
                n++;
            }
        }
        return n;
    }

    /** Every open cell in the box connected to the open cells of its top layer. */
    static Set<RsPos> flood(Function<RsPos, String> blockAt, Predicate<String> open,
                            int x0, int y0, int z0, int x1, int y1, int z1) {
        Set<RsPos> seen = new HashSet<>();
        ArrayDeque<RsPos> q = new ArrayDeque<>();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                RsPos p = new RsPos(x, y1, z);
                if (open.test(blockAt.apply(p)) && seen.add(p)) {
                    q.add(p);
                }
            }
        }
        while (!q.isEmpty()) {
            RsPos p = q.poll();
            for (int[] d : FACES) {
                RsPos n = p.plus(d[0], d[1], d[2]);
                if (n.x() < x0 || n.x() > x1 || n.y() < y0 || n.y() > y1 || n.z() < z0 || n.z() > z1
                        || seen.contains(n) || !open.test(blockAt.apply(n))) {
                    continue;
                }
                seen.add(n);
                q.add(n);
            }
        }
        return seen;
    }

    static String base(String id) {
        int i = id.indexOf('[');
        return i < 0 ? id : id.substring(0, i);
    }
}
