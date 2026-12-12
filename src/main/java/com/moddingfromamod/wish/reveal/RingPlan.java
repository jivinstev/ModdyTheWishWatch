package com.moddingfromamod.wish.reveal;

/**
 * <b>The shared dust shockwave ring</b> (private #3065), decided without a game. Pure: no Minecraft, so its sizes, its
 * clock and its budget are unit-tested ({@code RingPlanTest}); {@link ShockRing} draws it.
 *
 * <p>One ring for every heavy moment (a stomp, a landing, a strike, a boss's landing): a thud and a puff of the ground
 * at the spot, pieces of the ground thrown up and out that drop onto the rim and sink away, and a circle of dust
 * running out from 30% to all of its radius, fast then slowing. Only the radius decides it: from it the class (small
 * 2-4, medium 5-9, large 10-20), the number of pieces and of points on the wave. Nothing is destroyed.
 */
public final class RingPlan {

    private RingPlan() {
    }

    /** The smallest and largest radius, in blocks (past 20 it leaves the shot and the screen). */
    public static final double MIN_RADIUS = 2;
    public static final double MAX_RADIUS = 20;

    /** The three sizes; each has its own count of pieces and wave points. */
    public enum Size {
        SMALL(8, 16, 2, 0), MEDIUM(12, 24, 2, 1), LARGE(16, 32, 4, 3);

        /** Pieces of the ground thrown up. */
        public final int pieces;
        /** Points round the wave, each a puff thrown outward. */
        public final int points;
        /** A dust pillar on every this-many-th point. */
        public final int pillarEvery;
        /** Explosion puffs at the impact. */
        public final int blasts;

        Size(int pieces, int points, int pillarEvery, int blasts) {
            this.pieces = pieces;
            this.points = points;
            this.pillarEvery = pillarEvery;
            this.blasts = blasts;
        }
    }

    /** {@code r} kept between {@link #MIN_RADIUS} and {@link #MAX_RADIUS}. */
    public static double radius(double r) {
        if (Double.isNaN(r)) {
            return MIN_RADIUS;
        }
        return Math.max(MIN_RADIUS, Math.min(MAX_RADIUS, r));
    }

    /** The class of a ring of radius {@code r} (kept in range first). */
    public static Size size(double r) {
        double k = radius(r);
        return k < 5 ? Size.SMALL : k < 10 ? Size.MEDIUM : Size.LARGE;
    }

    // ---- the clock --------------------------------------------------------------------------------------------------

    /** The wave runs from tick 1 to this tick. */
    public static final int WAVE_END = 8;
    /** The pieces fly up and out until this tick, drop onto the rim until {@link #DROP_END}, sink until {@link #END}. */
    public static final int RISE_END = 5;
    public static final int DROP_END = RISE_END + 7;
    public static final int END = DROP_END + 7;

    /** Where the wave is at tick {@code t} (1..{@link #WAVE_END}): from 30% to all of {@code r}, fast then slowing. */
    public static double waveRadius(double r, int t) {
        double u = Math.max(0, Math.min(1, (t - 1) / (double) (WAVE_END - 1)));
        double eased = 1 - Math.pow(1 - u, 3);
        return radius(r) * (0.3 + 0.7 * eased);
    }

    /** How big each piece is: a small ring's are pebbles, a large one's slabs of ground. */
    public static float pieceSize(Size s) {
        return switch (s) {
            case SMALL -> 0.35f;
            case MEDIUM -> 0.5f;
            case LARGE -> 0.75f;
        };
    }

    /** How far out a piece is at its top, as a share of the radius, and how high. */
    public static double apexOut(double r) {
        return radius(r) * 0.6;
    }

    public static double apexUp(double r) {
        return 0.6 + 0.12 * radius(r);
    }

    /** Piece {@code i} of {@code n}'s angle round the ring (evenly spread, a little turned per piece so it reads loose). */
    public static double pieceAngle(int i, int n) {
        return Math.PI * 2 * i / Math.max(1, n) + 0.37 * ((i * 7) % 3 - 1) / Math.max(1, n);
    }

    // ---- the budget -------------------------------------------------------------------------------------------------

    /** The particles a wave tick sends: a puff at every point, a pillar on every n-th, and the wisher's seam. */
    public static int waveParticles(Size s, boolean seam) {
        return s.points + s.points / s.pillarEvery + (seam ? seamPoints(s) : 0);
    }

    /** The wisher's seam: this many dust motes on the wave (none for a ring nobody wished). */
    public static int seamPoints(Size s) {
        return s.points / 4;
    }

    /** The impact's particles: the ground's crumbs and dust, and the blasts. */
    public static int impactParticles(Size s) {
        return 16 + s.pieces + s.blasts * 3;
    }

    /** The loudness and pitch of the thud: louder and lower when bigger. */
    public static float thudVolume(double r) {
        return (float) (1.5 + radius(r) / 8);
    }

    public static float thudPitch(double r) {
        return (float) Math.max(0.5, 1.1 - radius(r) / 30);
    }

    // ---- who calls it -----------------------------------------------------------------------------------------------

    /** A wished creature's landing rings only from this high... */
    public static final double LANDING_FALL = 3;
    /** ...and only when it is this wide (a wolf's landing is not a shockwave). */
    public static final double LANDING_WIDTH = 1.5;
    /** The same creature rings at most once in this many ticks. */
    public static final int LANDING_GAP = 20;

    /** Does a wished creature {@code width} wide that fell {@code fall} blocks land with a ring? */
    public static boolean lands(double width, double fall) {
        return width >= LANDING_WIDTH && fall >= LANDING_FALL;
    }

    /** A landing's radius: from its size and how far it fell (a fall past 20 blocks rings no wider). */
    public static double landingRadius(double width, double fall) {
        return radius(1.2 * width + 0.3 * Math.min(20, Math.max(0, fall)) + 1);
    }

    /** A meteor's impact: the ring runs out past its crater's rim. */
    public static double impactRadius(double crater) {
        return radius(2 * crater + 2);
    }

    /** A creature's slam: out to where the slam reaches ({@code reach} from its middle). */
    public static double slamRadius(double reach) {
        return radius(reach);
    }

    /** A creature at least this tall finishing its assembly lands with a ring. */
    public static final double ASSEMBLY_TALL = 4;

    /** The ring of a creature {@code extent} across that has just been put together. */
    public static double assemblyRadius(double extent) {
        return radius(0.6 * extent + 2);
    }

    // ---- many at once -----------------------------------------------------------------------------------------------

    /** Two rings closer than this... */
    public static final double MERGE_DISTANCE = 3;
    /** ...and started within this many ticks of each other are one ring (the bigger radius). */
    public static final int MERGE_TICKS = 10;

    /** Does a new ring {@code dist} from one started {@code ticksAgo} ticks ago join it? */
    public static boolean merges(double dist, long ticksAgo) {
        return dist < MERGE_DISTANCE && ticksAgo >= 0 && ticksAgo < MERGE_TICKS;
    }
}
