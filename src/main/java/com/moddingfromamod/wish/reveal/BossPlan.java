package com.moddingfromamod.wish.reveal;

/**
 * <b>The boss entrance</b> (private #3063), decided without a game. Pure: no Minecraft, so which creatures get it, how
 * big its ring is, how far it rises and its clock are unit-tested ({@code BossPlanTest}); {@code Handoffs.Entrance}
 * carries it out.
 *
 * <p>When a wish brings in a big creature, the ground rumbles, a ring of dark tiles outlined in the wisher's colour
 * slides out, and the creature rises out of the dust (a flier comes down instead), landing with the shared
 * {@link ShockRing} and its name as a title. Serious: no comedy sounds, no bounce.
 *
 * <p><b>Who is big</b> is read from the game, never from a list of names: the type is a boss by the game's own signal
 * (the common {@code c:bosses} tag, or a default max health of at least 150, {@code mob/GameBosses}), or the creature as
 * it stands is at least {@link #BIG_HEIGHT} tall or {@link #BIG_WIDTH} wide (a giant iron golem counts; a plain one,
 * a ravager or an elder guardian does not).
 */
public final class BossPlan {

    private BossPlan() {
    }

    /** A creature this tall (its box, or the union of its parts) is big whatever its kind. */
    public static final double BIG_HEIGHT = 4;
    /** A creature this wide is big whatever its kind. */
    public static final double BIG_WIDTH = 3;

    /** Does a creature get the entrance? {@code gameBoss}: its type is a boss by the game's own signal. */
    public static boolean big(boolean gameBoss, double width, double height) {
        return gameBoss || height >= BIG_HEIGHT || width >= BIG_WIDTH;
    }

    /** How it comes in: rises out of the ground, comes down from the sky, or rises out of the water. */
    public enum Mode { GROUND, AIR, WATER }

    /** The mode, from what the creature is: a flier (it flies, or has no gravity) comes down; in water it rises out of it. */
    public static Mode mode(boolean flies, boolean swims, boolean inWater) {
        if (flies) {
            return Mode.AIR;
        }
        return swims || inWater ? Mode.WATER : Mode.GROUND;
    }

    /** The ring's radius: {@code 1.5 × width + 0.6 × height + 3}, between 5 and 20 (a warden 6, an ender dragon 20). */
    public static double radius(double width, double height) {
        return Math.max(5, Math.min(20, 1.5 * width + 0.6 * height + 3));
    }

    /** With several creatures, the ring also covers how far the farthest stands from the middle. */
    public static double radius(double width, double height, double spread) {
        return Math.max(radius(width, height), Math.min(20, spread + 3));
    }

    /** How far it rises (or comes down): its height rounded up, 2 to 8; a flier comes 4 further, up to 12. */
    public static double depth(double height, Mode mode) {
        double d = Math.max(2, Math.min(8, Math.ceil(height)));
        return mode == Mode.AIR ? Math.min(12, d + 4) : d;
    }

    // ---- the clock, in ticks after the commit -----------------------------------------------------------------------

    /** Beat 1: the ground rumbles (or the downdraft, or the water churns). */
    public static final int RUMBLE = 0;
    /** Beat 2: the dark ring slides out. */
    public static final int RING = 30;
    /** Beat 3: it is shown and rises. */
    public static final int RISE = 50;
    /** It lands: the shockwave ring, its name, its AI back; the tiles sink away. */
    public static final int LAND = 74;
    /** The tiles have sunk. */
    public static final int SINK = 10;
    /** The entrance is over: the ring has run its course. */
    public static final int END = LAND + RingPlan.END + 2;

    /** Pebbles of the ground that hop during the rumble. */
    public static final int PEBBLES = 8;

    /** The dark tiles: 16, or 24 from a radius of 6. */
    public static int tiles(double r) {
        return r >= 6 ? 24 : 16;
    }

    /** How big a tile is: a little under its share of the ring, at least a block. */
    public static float tileSize(double r) {
        int n = tiles(r);
        return (float) Math.max(1.0, Math.min(3.0, 2 * Math.PI * r / n * 0.8));
    }

    /** How far out the tiles are at tick {@code t} after the commit: sliding from the middle to the radius in beat 2. */
    public static double tileOut(double r, int t) {
        double u = Math.max(0, Math.min(1, (t - RING) / (double) (RISE - RING)));
        return r * ease(u);
    }

    /**
     * Where the creature is against where it will stand, at tick {@code t}: {@code -depth} (under the ground) until it
     * rises, then easing up to 0 at {@link #LAND}; a flier the same from above ({@code +depth}).
     */
    public static double offset(double depth, Mode mode, int t) {
        double u = Math.max(0, Math.min(1, (t - RISE) / (double) (LAND - RISE)));
        double left = depth * (1 - ease(u));
        return mode == Mode.AIR ? left : -left;
    }

    /** The displays an entrance holds at its peak: its tiles and the ring's pieces (the pebbles are gone by then). */
    public static int peakDisplays(double r) {
        return tiles(r) + RingPlan.size(r).pieces;
    }

    /** Smooth in and out, 0 to 1. */
    static double ease(double t) {
        double u = Math.max(0, Math.min(1, t));
        return u * u * (3 - 2 * u);
    }
}
