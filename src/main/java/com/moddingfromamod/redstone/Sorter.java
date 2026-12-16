package com.moddingfromamod.redstone;

import java.util.ArrayList;
import java.util.List;

/**
 * An item sorter, planned without Minecraft: a row of chests he can see, the first one the way in (with a hopper on top
 * he can throw things onto), one chest for each kind of thing he named, and a last one for everything else. Each sorted
 * chest shows its kind in an item frame on its front; the engine ({@code MechanismLogic}) takes one stack at a time out
 * of the way in and puts it in the chest whose frame shows it, or in the last chest. So nothing of his is held back as a
 * filter, any item sorts (tools too), and he changes what a chest takes by changing its frame.
 *
 * <p>It stands where there is a straight run of floor with two blocks of air over it and room in front to open the
 * chests, against a wall when there is one, and it never replaces anything: every cell it uses is air now.
 */
public final class Sorter {

    /** The most kinds of thing one sorter takes. */
    public static final int MAX = 8;

    /** How far from the spot he named it looks for a run of floor. */
    static final int REACH = 4;

    private Sorter() {
    }

    /**
     * A sorter in the world.
     *
     * @param input  the chest he puts things in (a hopper stands on it)
     * @param chests one chest per kind he named, in order
     * @param rest   the chest for everything else
     * @param front  the way the chests face (where he stands to open them)
     * @param cells  what to place, in order
     */
    public record Plan(RsPos input, List<RsPos> chests, RsPos rest, RsDir front, List<RsCell> cells, String why) {
        public boolean ok() {
            return why == null;
        }

        static Plan fail(String why) {
            return new Plan(null, List.of(), null, null, List.of(), why);
        }

        /** Where the item frame for chest {@code i} hangs (in front of it). */
        public RsPos frame(int i) {
            return chests.get(i).step(front);
        }
    }

    /**
     * Plans a sorter of {@code kinds} chests near {@code ground} (the floor block at the spot he named). {@code in} is the
     * way into the building (or the way he looks): the row prefers to stand across it, facing back towards him.
     */
    public static Plan plan(WorldView w, RsPos ground, RsDir in, int kinds) {
        if (kinds < 1) {
            return Plan.fail("say which things to sort into their own chests (items)");
        }
        if (kinds > MAX) {
            return Plan.fail("one sorter takes at most " + MAX + " kinds of thing (make a second one for more)");
        }
        int cols = kinds + 2;
        Plan best = null;
        int bestScore = Integer.MIN_VALUE;
        // the row runs across the way in first, facing him; then every other way round
        List<RsDir[]> ways = new ArrayList<>();
        ways.add(new RsDir[] {in.clockwise(), in.opposite()});
        ways.add(new RsDir[] {in.clockwise().opposite(), in.opposite()});
        for (RsDir a : RsDir.values()) {
            for (RsDir f : new RsDir[] {a.clockwise(), a.clockwise().opposite()}) {
                if (ways.stream().noneMatch(x -> x[0] == a && x[1] == f)) {
                    ways.add(new RsDir[] {a, f});
                }
            }
        }
        for (int r = 0; r <= REACH; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    for (int dy = 1; dy >= -1; dy--) {
                        RsPos g0 = ground.plus(dx, dy, dz);
                        for (int wi = 0; wi < ways.size(); wi++) {
                            RsDir a = ways.get(wi)[0], f = ways.get(wi)[1];
                            // the row is centred on the spot, so a run of floor through it fits either way
                            RsPos start = g0.plus(-a.dx() * (cols / 2), 0, -a.dz() * (cols / 2));
                            int score = fits(w, start, a, f, cols);
                            if (score < 0) {
                                continue;
                            }
                            // nearer first, against a wall better, the first ways (facing him) better
                            score = score * 10 - r * 20 - Math.abs(dy) * 15 - wi;
                            if (score > bestScore) {
                                bestScore = score;
                                best = build(start, a, f, kinds);
                            }
                        }
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return Plan.fail("no straight run of " + cols + " blocks of floor near there, with two blocks of air over it and "
                + "room in front (a sorter of " + kinds + " needs " + cols + " chests in a row)");
    }

    /** -1 when the row does not fit; else how many of its chests stand against a wall behind. */
    static int fits(WorldView w, RsPos start, RsDir a, RsDir f, int cols) {
        int wall = 0;
        for (int c = 0; c < cols; c++) {
            RsPos g = start.plus(a.dx() * c, 0, a.dz() * c);
            WorldView.Kind floor = w.kind(g);
            if (floor != WorldView.Kind.SOLID && floor != WorldView.Kind.NATURAL) {
                return -1;
            }
            if (w.kind(g.up(1)) != WorldView.Kind.AIR || w.kind(g.up(2)) != WorldView.Kind.AIR) {
                return -1;
            }
            // room in front: the frame hangs there and he stands there to open the chest
            RsPos front = g.up(1).step(f);
            if (w.kind(front) != WorldView.Kind.AIR || w.kind(front.up(1)) != WorldView.Kind.AIR) {
                return -1;
            }
            WorldView.Kind back = w.kind(g.up(1).step(f.opposite()));
            if (back == WorldView.Kind.SOLID || back == WorldView.Kind.NATURAL || back == WorldView.Kind.OTHER) {
                wall++;
            }
        }
        return wall;
    }

    static Plan build(RsPos start, RsDir a, RsDir f, int kinds) {
        List<RsCell> cells = new ArrayList<>();
        List<RsPos> chests = new ArrayList<>();
        RsPos input = null, rest = null;
        for (int c = 0; c < kinds + 2; c++) {
            RsPos at = start.plus(a.dx() * c, 1, a.dz() * c);
            cells.add(RsCell.of(at, "minecraft:chest", RsCell.Role.PART, "facing", f.id(), "type", "single"));
            if (c == 0) {
                input = at;
                cells.add(RsCell.of(at.up(1), "minecraft:hopper", RsCell.Role.PART, "facing", "down"));
            } else if (c == kinds + 1) {
                rest = at;
            } else {
                chests.add(at);
            }
        }
        return new Plan(input, chests, rest, f, cells, null);
    }
}
