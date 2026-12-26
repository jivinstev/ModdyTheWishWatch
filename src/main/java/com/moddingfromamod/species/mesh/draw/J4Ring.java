package com.moddingfromamod.species.mesh.draw;

/**
 * <b>J4's pose ring, as pure arithmetic</b> (no Minecraft; {@link J4MapFrames} sends what it computes). Gate A:
 * {@code J4RingTest}.
 *
 * <p>Every J4 map carries the creature's last {@link #RING} poses in rows 4-6, three entries a row, {@link #ENTRY}
 * values an entry, six bits a value (each value is later written as the map colour {@code ids[value]}). The shader
 * reads the two entries either side of the frame's game time and blends them. An entry is:
 * <pre>
 *   0-2   game time mod 24000            (18 bits)
 *   3-5   x relative to the frame, 1/4096 block, + 2^17
 *   6-8   y, the same
 *   9-11  z, the same
 *   12-13 heading, a full turn in 4096 steps
 *   14-15 roll, -pi..pi in 0..4095 (clamped)
 *   16    hurt, 0..15 (clamped)
 *   17+3j swing of part j (two values, -pi..pi in 0..4095, clamped), then 19+3j its axis selector
 * </pre>
 * Two sets of frames leapfrog (an item frame's position reaches a client once): when the creature is more than
 * {@link #MOVE_AT} blocks from the shown set's frame, the other set is placed beside it ({@link #reanchor}).
 */
public final class J4Ring {
    /** Poses kept in every map. */
    public static final int RING = 8;
    /** Values an entry. */
    public static final int ENTRY = 42;
    /** Parts whose swing an entry carries. */
    public static final int PARTS = 8;
    /** Re-anchor when the creature's middle is this far from its frame (blocks). */
    public static final double MOVE_AT = 1.5;
    /** The map row the ring starts at, and the rows it takes. */
    public static final int FIRST_ROW = 4, ROWS = 3;

    private J4Ring() {
    }

    /** {@code x} as {@code n} six-bit values, lowest first, from {@code v[at]}. */
    static void put(int[] v, int at, long x, int n) {
        for (int k = 0; k < n; k++) {
            v[at + k] = (int) ((x >> (6 * k)) & 63);    // six bits a pixel (j4pack's format)
        }
    }

    /**
     * One ring entry ({@link #ENTRY} values), its position relative to the frame at {@code (ax, ay, az)}. {@code pose}
     * = x, y, z (the creature's feet, world), heading (radians), roll, hurt (0..15), then one swing per part;
     * {@code sel} the axis selector per part (null: none). A null pose is all zeros.
     */
    public static int[] entry(long stamp, double[] pose, int[] sel, double ax, double ay, double az) {
        int[] v = new int[ENTRY];
        double[] p = pose;
        if (p == null) {
            return v;
        }
        put(v, 0, Math.floorMod(stamp, 24000L), 3);
        put(v, 3, Math.round((p[0] - ax) * 4096) + (1 << 17), 3);
        put(v, 6, Math.round((p[1] - ay) * 4096) + (1 << 17), 3);
        put(v, 9, Math.round((p[2] - az) * 4096) + (1 << 17), 3);
        put(v, 12, Math.floorMod(Math.round(p[3] / (2 * Math.PI) * 4096), 4096L), 2);
        put(v, 14, Math.max(0, Math.min(4095, Math.round(p[4] / Math.PI * 2048) + 2048)), 2);
        v[16] = (int) Math.max(0, Math.min(15, Math.round(p[5])));
        for (int j = 0; j < PARTS && 6 + j < p.length; j++) {
            put(v, 17 + 3 * j, Math.max(0, Math.min(4095, Math.round(p[6 + j] / Math.PI * 2048) + 2048)), 2);
            v[19 + 3 * j] = sel != null && j < sel.length ? sel[j] : 0;
        }
        return v;
    }

    /** The ring slot a pose at game time {@code now} goes in. */
    public static int slot(long now) {
        return (int) Math.floorMod(now, (long) RING);
    }

    /** Where entry {@code k} starts in the ring's rows (row-major, 128 values a row, row 0 = map row {@link #FIRST_ROW}). */
    public static int offsetInRows(int k) {
        return (k / ROWS) * 128 + ENTRY * (k % ROWS);
    }

    /** The column of entry {@code k} in its map row. */
    public static int column(int k) {
        return ENTRY * (k % ROWS);
    }

    /** The map row entry {@code k} is in. */
    public static int row(int k) {
        return FIRST_ROW + k / ROWS;
    }

    /**
     * The set to show next: {@code active} (-1 when no set is shown yet) stays while the creature's middle is within
     * {@link #MOVE_AT} of its frame; else the other set (set 0 first). Returns -1 to stay.
     */
    public static int reanchor(int active, double distanceFromFrame) {
        if (active < 0) {
            return 0;
        }
        return distanceFromFrame > MOVE_AT ? 1 - active : -1;
    }
}
