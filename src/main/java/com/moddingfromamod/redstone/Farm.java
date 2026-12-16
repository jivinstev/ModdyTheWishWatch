package com.moddingfromamod.redstone;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A crop farm, planned without Minecraft. Either his own plantings near the spot (sugar cane he planted by the water,
 * bamboo by his house, a wheat field; or his empty farmland, which is sown) are ADOPTED, or a new field is laid out: a row of farmland each side of a water
 * channel (crops), the same with dirt (sugar cane, bamboo), or stems each side of the water with a row of bare dirt
 * outside each for the fruit (pumpkins, melons). Beside it stands a chest with a hopper on top, and (when he asked for
 * one) a lever on the floor next to the chest.
 *
 * <p>The engine ({@code FarmRun}) keeps it: whatever is ripe (a crop fully grown, a stalk two or more tall, a pumpkin
 * or melon beside its stem) is cut, the crop replanted, and what it gives goes into the chest; with a lever, only when
 * he switches it on. The planner never replaces anything of his: a new field goes on natural ground only, with air over
 * it, and the chest goes where there is air now.
 */
public final class Farm {

    /** How far from the spot he named it looks for his plantings, or for room for a field. */
    static final int REACH = 6;

    /** The most plants one farm keeps. */
    public static final int MAX_PLANTS = 128;

    /** The longest new field (its rows run this many blocks). */
    public static final int MAX_LENGTH = 9;

    /** How a plant is ripe and cut. */
    public enum Way {
        /** Grows in age on farmland; cut when fully grown and replanted. */
        CROP,
        /** Grows upward; everything above the bottom block is cut. */
        STALK,
        /** A stem that grows a fruit block beside it; the fruit is cut. */
        GOURD
    }

    /** What can be farmed: its plant block, the block it is planted on in a new field, and how it is cut. */
    public enum Crop {
        WHEAT("minecraft:wheat", "minecraft:wheat", Way.CROP),
        CARROTS("minecraft:carrots", "minecraft:carrots", Way.CROP),
        POTATOES("minecraft:potatoes", "minecraft:potatoes", Way.CROP),
        BEETROOTS("minecraft:beetroots", "minecraft:beetroots", Way.CROP),
        SUGAR_CANE("minecraft:sugar_cane", "minecraft:sugar_cane", Way.STALK),
        BAMBOO("minecraft:bamboo", "minecraft:bamboo_sapling", Way.STALK),
        PUMPKIN("minecraft:pumpkin_stem", "minecraft:pumpkin_stem", Way.GOURD),
        MELON("minecraft:melon_stem", "minecraft:melon_stem", Way.GOURD);

        /** The block a grown plant is. */
        public final String block;
        /** The block a new field plants. */
        public final String seed;
        public final Way way;

        Crop(String block, String seed, Way way) {
            this.block = block;
            this.seed = seed;
            this.way = way;
        }

        /** What the plant stands on in a new field. */
        public String soil() {
            return way == Way.STALK ? "minecraft:dirt" : "minecraft:farmland";
        }

        /** A plain name ("sugar cane"). */
        public String plain() {
            return name().toLowerCase(Locale.ROOT).replace('_', ' ');
        }
    }

    /** The crop a word names ("carrot", "minecraft:sugar_cane", "melons", "pumpkin_stem"), or null. */
    public static Crop crop(String word) {
        if (word == null) {
            return null;
        }
        String w = word.trim().toLowerCase(Locale.ROOT).replace("minecraft:", "").replace(' ', '_');
        if (w.isEmpty()) {
            return null;
        }
        for (Crop c : Crop.values()) {
            String n = c.name().toLowerCase(Locale.ROOT);
            String b = c.block.replace("minecraft:", "");
            String s = c.seed.replace("minecraft:", "");
            if (w.equals(n) || w.equals(b) || w.equals(s) || (n.endsWith("s") && w.equals(n.substring(0, n.length() - 1)))
                    || (w.endsWith("s") && w.substring(0, w.length() - 1).equals(n))) {
                return c;
            }
        }
        return switch (w) {
            case "cane", "sugarcane", "sugar" -> Crop.SUGAR_CANE;
            case "beetroot", "beet", "beets" -> Crop.BEETROOTS;
            case "potato" -> Crop.POTATOES;
            case "carrot" -> Crop.CARROTS;
            case "attached_pumpkin_stem", "pumpkins" -> Crop.PUMPKIN;
            case "attached_melon_stem", "melons" -> Crop.MELON;
            case "wheat_seeds", "seeds" -> Crop.WHEAT;
            default -> null;
        };
    }

    /** The crop a planted block is, or null ({@code attached_*_stem} included). */
    static Crop planted(String blockId) {
        if (blockId == null) {
            return null;
        }
        for (Crop c : Crop.values()) {
            if (blockId.equals(c.block) || blockId.equals(c.seed)
                    || (c.way == Way.GOURD && blockId.equals(c.block.replace("minecraft:", "minecraft:attached_")))) {
                return c;
            }
        }
        return null;
    }

    /**
     * A farm in the world.
     *
     * @param crop    what it farms
     * @param plants  each plant's lowest block (the cell above its soil)
     * @param chest   where the harvest goes (a hopper stands on it)
     * @param lever   the lever he works it with, or null when it farms by itself
     * @param adopted true when the plants are his own, already planted
     * @param cells   what to place, in order
     */
    public record Plan(Crop crop, List<RsPos> plants, RsPos chest, RsPos lever, boolean adopted, List<RsCell> cells,
                       String why) {
        public boolean ok() {
            return why == null;
        }

        static Plan fail(String why) {
            return new Plan(null, List.of(), null, null, false, List.of(), why);
        }
    }

    /**
     * His own plantings near {@code ground} (the floor block at the spot he named): the crop with the most plants there
     * (or {@code want}, when he named one), and a chest beside them. Null when he has none there.
     */
    public static Plan adopt(WorldView w, RsPos ground, Crop want, boolean lever) {
        Map<Crop, List<RsPos>> found = new LinkedHashMap<>();
        for (int dx = -REACH; dx <= REACH; dx++) {
            for (int dz = -REACH; dz <= REACH; dz++) {
                for (int dy = -2; dy <= 3; dy++) {
                    RsPos p = ground.plus(dx, dy, dz);
                    Crop c = planted(w.blockId(p));
                    if (c == null || (want != null && c != want)) {
                        continue;
                    }
                    // a stalk counts once, by its bottom block
                    if (c.way == Way.STALK && planted(w.blockId(p.up(-1))) == c) {
                        continue;
                    }
                    found.computeIfAbsent(c, k -> new ArrayList<>()).add(p);
                }
            }
        }
        List<RsCell> sow = new ArrayList<>();
        if (found.isEmpty()) {
            // nothing growing: his own empty farmland there ("a wheat farm in this field") is sown
            if (want != null && want.way != Way.CROP) {
                return null;
            }
            Crop seed = want != null ? want : Crop.WHEAT;
            List<RsPos> plots = new ArrayList<>();
            for (int dx = -REACH; dx <= REACH; dx++) {
                for (int dz = -REACH; dz <= REACH; dz++) {
                    for (int dy = -2; dy <= 2; dy++) {
                        RsPos g = ground.plus(dx, dy, dz);
                        if ("minecraft:farmland".equals(w.blockId(g)) && w.kind(g.up(1)) == WorldView.Kind.AIR) {
                            plots.add(g.up(1));
                        }
                    }
                }
            }
            if (plots.isEmpty()) {
                return null;
            }
            // and the rest of his field, however far it runs: an empty plot left unsown dries back to dirt
            java.util.ArrayDeque<RsPos> todo = new java.util.ArrayDeque<>(plots);
            java.util.Set<RsPos> seen = new java.util.HashSet<>(plots);
            while (!todo.isEmpty() && plots.size() < MAX_PLANTS) {
                RsPos at = todo.poll();
                for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    for (int dy = -1; dy <= 1; dy++) {
                        RsPos n = at.plus(d[0], dy, d[1]);
                        if (seen.add(n) && "minecraft:farmland".equals(w.blockId(n.up(-1)))
                                && w.kind(n) == WorldView.Kind.AIR && plots.size() < MAX_PLANTS) {
                            plots.add(n);
                            todo.add(n);
                        }
                    }
                }
            }
            plots.forEach(p -> sow.add(RsCell.of(p, seed.seed, RsCell.Role.PART, "age", "0")));
            found.put(seed, plots);
        }
        Crop crop = found.entrySet().stream().max(Comparator.comparingInt(e -> e.getValue().size())).get().getKey();
        List<RsPos> plants = new ArrayList<>(found.get(crop));
        plants.sort(Comparator.comparingInt(p -> dist2(p, ground.up(1))));
        if (plants.size() > MAX_PLANTS) {
            plants = new ArrayList<>(plants.subList(0, MAX_PLANTS));
        }
        // the chest: the nearest open floor beside the plants (never on one, never in water)
        RsPos best = null, bestLever = null;
        int bestScore = Integer.MAX_VALUE;
        for (RsPos p : plants) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        RsPos q = p.plus(dx, dy, dz);
                        if (!standsOn(w, q) || plants.contains(q)) {
                            continue;
                        }
                        RsPos lv = null;
                        if (lever) {
                            lv = leverBeside(w, q, plants, java.util.Set.of());
                            if (lv == null) {
                                continue;
                            }
                        }
                        int score = dist2(q, ground.up(1)) + Math.abs(dy) * 4;
                        if (score < bestScore) {
                            bestScore = score;
                            best = q;
                            bestLever = lv;
                        }
                    }
                }
            }
        }
        if (best == null) {
            return Plan.fail("there is no open floor beside his " + crop.plain() + " for the chest the harvest goes in "
                    + "(a block of floor with two blocks of air over it)");
        }
        List<RsPos> kept = plants;
        List<RsCell> cells = new ArrayList<>(sow.stream().filter(c -> kept.contains(c.pos())).toList());
        cells.addAll(chestCells(best, bestLever));
        return new Plan(crop, plants, best, bestLever, true, cells, null);
    }

    /**
     * A new field of {@code crop}, {@code length} plants a row, near {@code ground}; its rows run across {@code in} (the
     * way into the building, or the way he looks) first, then any way round.
     */
    public static Plan field(WorldView w, RsPos ground, RsDir in, Crop crop, int length, boolean lever) {
        if (crop == null) {
            return Plan.fail("say what to farm (crop: wheat, carrots, potatoes, beetroots, sugar_cane, bamboo, pumpkin, "
                    + "melon)");
        }
        int len = Math.max(3, Math.min(MAX_LENGTH, length));
        int depth = crop.way == Way.GOURD ? 5 : 3;
        List<RsDir> ways = new ArrayList<>(List.of(in.clockwise(), in.clockwise().opposite()));
        for (RsDir d : RsDir.values()) {
            if (!ways.contains(d)) {
                ways.add(d);
            }
        }
        for (int r = 0; r <= REACH; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    for (int dy : new int[] {0, 1, -1}) {
                        RsPos g0 = ground.plus(dx, dy, dz);
                        for (RsDir a : ways) {
                            RsDir b = a.clockwise();
                            // centred on the spot: the middle (water) row runs through it
                            RsPos start = g0.plus(-a.dx() * (len / 2) - b.dx() * (depth / 2), 0,
                                    -a.dz() * (len / 2) - b.dz() * (depth / 2));
                            Plan p = layField(w, start, a, b, crop, len, depth, lever);
                            if (p != null) {
                                return p;
                            }
                        }
                    }
                }
            }
        }
        return Plan.fail("no flat patch of open ground " + len + " by " + (depth + 0) + " near there with air over it "
                + "(a field goes on grass or dirt, never on his floor)");
    }

    /** The field at {@code start} (its corner at ground level), or null when it does not fit. */
    static Plan layField(WorldView w, RsPos start, RsDir a, RsDir b, Crop crop, int len, int depth, boolean lever) {
        int mid = depth / 2;
        List<RsCell> cells = new ArrayList<>();
        List<RsPos> plants = new ArrayList<>();
        java.util.Set<RsPos> footprint = new java.util.HashSet<>();
        for (int i = 0; i < len; i++) {
            for (int j = 0; j < depth; j++) {
                RsPos g = start.plus(a.dx() * i + b.dx() * j, 0, a.dz() * i + b.dz() * j);
                footprint.add(g);
                if (w.kind(g) != WorldView.Kind.NATURAL || w.kind(g.up(1)) != WorldView.Kind.AIR
                        || w.kind(g.up(2)) != WorldView.Kind.AIR) {
                    return null;
                }
                if (j == mid) {
                    WorldView.Kind under = w.kind(g.up(-1));
                    if (under != WorldView.Kind.NATURAL && under != WorldView.Kind.SOLID) {
                        return null;
                    }
                    cells.add(RsCell.of(g, "minecraft:water", RsCell.Role.PART));
                } else if (crop.way == Way.GOURD && (j == 0 || j == depth - 1)) {
                    cells.add(RsCell.of(g, "minecraft:dirt", RsCell.Role.PART));
                } else {
                    cells.add(crop.soil().equals("minecraft:farmland")
                            ? RsCell.of(g, "minecraft:farmland", RsCell.Role.PART, "moisture", "7")
                            : RsCell.of(g, crop.soil(), RsCell.Role.PART));
                    plants.add(g.up(1));
                }
            }
        }
        // the water stays in its channel: ground at both ends of it
        RsPos endA = start.plus(-a.dx() + b.dx() * mid, 0, -a.dz() + b.dz() * mid);
        RsPos endB = start.plus(a.dx() * len + b.dx() * mid, 0, a.dz() * len + b.dz() * mid);
        for (RsPos e : List.of(endA, endB)) {
            WorldView.Kind k = w.kind(e);
            if (k != WorldView.Kind.NATURAL && k != WorldView.Kind.SOLID) {
                return null;
            }
        }
        // the chest stands on the channel's near end
        RsPos chest = endA.up(1);
        if (!standsOn(w, chest)) {
            return null;
        }
        RsPos lv = null;
        if (lever) {
            lv = leverBeside(w, chest, plants, footprint);
            if (lv == null) {
                return null;
            }
        }
        for (RsPos p : plants) {
            cells.add(crop.way == Way.CROP || crop.way == Way.GOURD
                    ? RsCell.of(p, crop.seed, RsCell.Role.PART, "age", "0")
                    : RsCell.of(p, crop.seed, RsCell.Role.PART));
        }
        cells.addAll(chestCells(chest, lv));
        return new Plan(crop, plants, chest, lv, false, cells, null);
    }

    /** True when a chest can stand at {@code q}: open floor under it, two blocks of air. */
    static boolean standsOn(WorldView w, RsPos q) {
        WorldView.Kind f = w.kind(q.up(-1));
        return (f == WorldView.Kind.NATURAL || f == WorldView.Kind.SOLID) && w.kind(q) == WorldView.Kind.AIR
                && w.kind(q.up(1)) == WorldView.Kind.AIR;
    }

    /** A floor cell beside the chest for his lever (open floor, air, not the field's own ground), or null. */
    static RsPos leverBeside(WorldView w, RsPos chest, List<RsPos> plants, java.util.Set<RsPos> footprint) {
        for (RsDir d : RsDir.values()) {
            RsPos l = chest.step(d);
            WorldView.Kind f = w.kind(l.up(-1));
            if ((f == WorldView.Kind.NATURAL || f == WorldView.Kind.SOLID) && w.kind(l) == WorldView.Kind.AIR
                    && !plants.contains(l) && !footprint.contains(l.up(-1))) {
                return l;
            }
        }
        return null;
    }

    static List<RsCell> chestCells(RsPos chest, RsPos lever) {
        List<RsCell> cells = new ArrayList<>();
        cells.add(RsCell.of(chest, "minecraft:chest", RsCell.Role.PART, "facing", "north", "type", "single"));
        cells.add(RsCell.of(chest.up(1), "minecraft:hopper", RsCell.Role.PART, "facing", "down"));
        if (lever != null) {
            cells.add(RsCell.of(lever, "minecraft:lever", RsCell.Role.CONTROL, "face", "floor", "facing", "north",
                    "powered", "false"));
        }
        return cells;
    }

    static int dist2(RsPos a, RsPos b) {
        int dx = a.x() - b.x(), dy = a.y() - b.y(), dz = a.z() - b.z();
        return dx * dx + dy * dy + dz * dz;
    }
}
