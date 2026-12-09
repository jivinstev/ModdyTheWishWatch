package com.moddingfromamod.wish.reveal;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The Go somewhere ring's timing, shape and landing rules</b> (#3072 in the design tracker). Pure: no
 * Minecraft; {@link TravelRing} carries it out.
 *
 * <p>Two ends, each complete by itself, because a trip to another dimension never shares a shot:
 * <ul>
 *   <li><b>departure</b>: the pillar folds into a flat ring ({@link #FOLD}), the ring flies over the wisher
 *   ({@link #FLY}) and drops over him ({@link #DROP}); at {@link #goTick} he is gone and the ring rises and fades;</li>
 *   <li><b>arrival</b>: a ring shows high over the landing spot ({@link #arrivalStart}), drops
 *   ({@link #ARRIVAL_DROP_AFTER} later), and at {@link #goTick} he appears inside it; it spreads and fades.</li>
 * </ul>
 * The two run at the same time in their own places. The teleport happens once, at {@link #goTick}, so whoever stands
 * at either end sees that end whole. The timings follow the filmed data-pack prototype ({@code commit_go}): fold 4
 * ticks, fly 6, drop 4, then gone; the arrival ring drops over 6 ticks.
 *
 * <p><b>A far or unloaded landing</b>: the arrival ring only starts once the landing's chunk is ready, and the teleport
 * waits for its drop. Until then the wisher stands in the closed departure ring, so a slow load never looks like a
 * failure. After {@link #MAX_HOLD} ticks the landing is loaded by force and the trip goes on.
 */
public final class TravelPlan {

    private TravelPlan() {
    }

    /** Segments in each ring (the prototype's hoop). */
    public static final int RING_SEGMENTS = 14;
    /** The ring's radius, in blocks. */
    public static final double RING_RADIUS = 0.95;
    /** How high over the pillar's foot the ring folds, and how high it flies over the wisher. */
    public static final double FOLD_HEIGHT = 3.0;
    /** How high the arrival ring shows before it drops. */
    public static final double ARRIVAL_HEIGHT = 5.0;
    /** How high over the feet a dropped ring lies. */
    public static final double DROPPED_HEIGHT = 0.1;

    /** Tick the column folds into the ring. */
    public static final int FOLD = 1;
    /** Tick the ring flies over the wisher. */
    public static final int FLY = 5;
    /** Tick the ring drops over him. */
    public static final int DROP = 11;
    /** The earliest tick he goes: the departure ring is round his feet. */
    public static final int GO = 15;
    /** The earliest tick the arrival ring shows. */
    public static final int ARRIVAL_SHOW = 4;
    /** Ticks from the arrival ring showing to its drop. */
    public static final int ARRIVAL_DROP_AFTER = 5;
    /** Ticks from the arrival ring showing to him appearing in it (its drop lands). */
    public static final int ARRIVAL_LEAD = GO - ARRIVAL_SHOW;
    /** Ticks either ring lingers after he went, rising or spreading, then fading. */
    public static final int AFTER = 8;
    /** The longest the closed ring holds him for an unloaded landing before it is loaded by force. */
    public static final int MAX_HOLD = 100;
    /** Glide ticks a segment takes between two of the steps above. */
    public static final int GLIDE = 4;

    /** The arrival ring is moved every this many ticks while it drops (and while it follows a moving target). */
    public static final int ARRIVAL_EVERY = 2;

    /**
     * <b>How long a client eases each move of the arrival ring</b>: {@link FxGlide#easeFor} its cadence, so it glides
     * through a late update instead of halting. One value for every move, set when the segments are spawned: a display's
     * new {@code teleport_duration} reaches a client AFTER the move made in the same tick (Minecraft sends an entity's
     * move before its changed data), so a duration changed with a move only applies to the move after it.
     */
    public static final int ARRIVAL_GLIDE = FxGlide.easeFor(ARRIVAL_EVERY);

    /**
     * <b>The height over the landing the arrival ring is sent to, {@code since} ticks after it showed</b>: it holds at
     * {@link #ARRIVAL_HEIGHT}, then drops to {@link #DROPPED_HEIGHT} over the ticks from {@link #ARRIVAL_DROP_AFTER} to
     * {@link #ARRIVAL_LEAD}. Each move aims where the ring is one {@link #ARRIVAL_EVERY} later, as every cadence move does
     * ({@code FxGlideTest}), so the eased ring keeps up with the drop.
     */
    public static double arrivalRingHeight(int since) {
        if (since < ARRIVAL_DROP_AFTER) {
            return ARRIVAL_HEIGHT;
        }
        int span = ARRIVAL_LEAD - ARRIVAL_DROP_AFTER;
        double f = Math.min(1.0, (since - ARRIVAL_DROP_AFTER + ARRIVAL_EVERY) / (double) span);
        return ARRIVAL_HEIGHT + (DROPPED_HEIGHT - ARRIVAL_HEIGHT) * f;
    }

    /** Is {@code since} (ticks after the arrival ring showed) a tick the dropping ring is moved on? */
    public static boolean arrivalDropMove(int since) {
        return since >= ARRIVAL_DROP_AFTER && since <= ARRIVAL_LEAD
                && (since - ARRIVAL_DROP_AFTER) % ARRIVAL_EVERY == 0;
    }

    /** The tick the arrival ring shows, given the tick the landing was first ready ({@code -1}: not yet). */
    public static int arrivalStart(int readyAt) {
        return readyAt < 0 ? -1 : Math.max(ARRIVAL_SHOW, readyAt);
    }

    /** The tick he goes, given the tick the landing was first ready ({@code -1}: not yet, so not decided). */
    public static int goTick(int readyAt) {
        return readyAt < 0 ? -1 : Math.max(GO, arrivalStart(readyAt) + ARRIVAL_LEAD);
    }

    /** Has the wait for an unloaded landing run out, so it is loaded by force now? */
    public static boolean forceLoad(int age, int readyAt) {
        return readyAt < 0 && age >= MAX_HOLD;
    }

    /** The whole trip's last tick: he went at {@code go}, the rings fade after. */
    public static int endTick(int go) {
        return go + AFTER;
    }

    /** Does the folded ring need to fly to him, or is the pillar already over him (within 1.5 blocks)? */
    public static boolean needsFlight(double dx, double dz) {
        return dx * dx + dz * dz > 1.5 * 1.5;
    }

    /** The segments' offsets round the ring's centre, {x, z} each, evenly spaced. */
    public static double[][] hoop(int n, double r) {
        double[][] out = new double[Math.max(0, n)][];
        for (int i = 0; i < out.length; i++) {
            double a = i / (double) n * 2 * Math.PI;
            out[i] = new double[]{r * Math.cos(a), r * Math.sin(a)};
        }
        return out;
    }

    /** Where segment {@code i} of {@code n} stands while the pillar folds: a column, foot to top. */
    public static double columnHeight(int i, int n, double top) {
        return n <= 1 ? top / 2 : top * i / (n - 1);
    }

    // ---- the landing ----------------------------------------------------------------------------------------

    /** What a landing spot is like, read off the world by {@link TravelRing}. */
    public record Spot(boolean feetFree, boolean headFree, boolean feetLava, boolean headWater,
                       boolean floorHazard, boolean anyFloorBelow) {
    }

    /** What to do about a landing spot. */
    public enum Landing {
        /** Land there. */
        SAFE,
        /** Land there, but a long drop is under it: slow his fall. */
        SAFE_SLOW_FALL,
        /** Not there: in a wall, in lava, under water, on fire or magma, or over the void. */
        UNSAFE
    }

    /**
     * Judge a landing: never in a wall, in lava, with his head under water, on a burning or hurting floor, or over the
     * void. A long drop with ground somewhere below is allowed, with a slow fall.
     *
     * @param dropBlocks how far the nearest floor is below his feet (0: standing on it)
     */
    public static Landing judge(Spot s, int dropBlocks) {
        if (!s.feetFree() || !s.headFree() || s.feetLava() || s.headWater() || !s.anyFloorBelow()) {
            return Landing.UNSAFE;
        }
        if (dropBlocks == 0 && s.floorHazard()) {
            return Landing.UNSAFE;
        }
        return dropBlocks > 3 ? Landing.SAFE_SLOW_FALL : Landing.SAFE;
    }

    /** How far the search for a safe spot reaches round an unsafe one, sideways and up or down. */
    public static final int SEARCH_RADIUS = 4;

    /** The second, wider look when nothing within {@link #SEARCH_RADIUS} is safe: this far sideways... */
    public static final int WIDE_RADIUS = 8;
    /** ...and this far up or down (a landing inside rock often has a cave or the open air a little above it). */
    public static final int WIDE_HEIGHT = 16;

    private static final List<int[]> WIDE = wide();

    /**
     * Offsets {dx, dy, dz} for the wider look, outside the first search's cube: nearest first, a step up or down
     * counting half a step sideways (he would rather land a little higher than far away).
     */
    public static List<int[]> wideSearchOrder() {
        return WIDE;
    }

    private static List<int[]> wide() {
        List<int[]> out = new ArrayList<>();
        for (int dx = -WIDE_RADIUS; dx <= WIDE_RADIUS; dx++) {
            for (int dz = -WIDE_RADIUS; dz <= WIDE_RADIUS; dz++) {
                for (int dy = -WIDE_HEIGHT; dy <= WIDE_HEIGHT; dy++) {
                    if (Math.max(Math.max(Math.abs(dx), Math.abs(dz)), Math.abs(dy)) <= SEARCH_RADIUS) {
                        continue;
                    }
                    out.add(new int[]{dx, dy, dz});
                }
            }
        }
        out.sort(java.util.Comparator.comparingDouble((int[] o) -> o[0] * o[0] + o[2] * o[2] + o[1] * o[1] / 4.0)
                .thenComparingInt(o -> -o[1]));
        return java.util.Collections.unmodifiableList(out);
    }

    /**
     * Offsets {dx, dy, dz} to try round an unsafe landing, nearest first (sideways before up and down at the same
     * distance, up before down), never the spot itself.
     */
    public static List<int[]> searchOrder(int radius) {
        List<int[]> out = new ArrayList<>();
        for (int d = 1; d <= radius; d++) {
            for (int dy : new int[]{0, 1, -1, 2, -2, 3, -3, 4, -4}) {
                if (Math.abs(dy) > d) {
                    continue;
                }
                for (int dx = -d; dx <= d; dx++) {
                    for (int dz = -d; dz <= d; dz++) {
                        if (Math.max(Math.max(Math.abs(dx), Math.abs(dz)), Math.abs(dy)) != d) {
                            continue;
                        }
                        out.add(new int[]{dx, dy, dz});
                    }
                }
            }
        }
        return out;
    }
}
