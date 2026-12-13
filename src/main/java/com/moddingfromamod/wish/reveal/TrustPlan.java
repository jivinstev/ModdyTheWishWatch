package com.moddingfromamod.wish.reveal;

/**
 * <b>A creature comes to you with hearts</b>, decided without a game.
 * Pure: no Minecraft, so who it plays for, how a creature of each size comes, where it stops and when the hearts and the
 * words come are unit-tested ({@code TrustPlanTest}); {@link TrustCue} only carries the result out.
 *
 * <p>When a wish turns <b>friendly</b> or <b>follow</b> on for a creature, the creature turns to the wisher and comes to
 * him: a small or medium one in leaps, a large or giant one in heavy steps (sized from its own hitbox, the union of its
 * parts for a creature made of several). It stops {@link #stopDistance two blocks plus its own radius} in front of him,
 * faces him, five hearts rise at eye height, and his action bar says "<i>name</i> trusts you" with the name in his
 * pillar colour. The prototype is the trust v2 data pack (hearts flavour, no ring), with the review's patches: lower
 * hops ({@link #LEAP_UP} 0.34, at most {@link #MAX_HOP} blocks a hop) and Resistance during the cue, so a landing never
 * flashes it red.
 */
public final class TrustPlan {

    private TrustPlan() {
    }

    // ---- when it plays ----------------------------------------------------------------------------------------------

    /**
     * Does a change play the cue? Only when friendly or follow went from not-on to on for this creature. Never when it
     * was already on, when it was turned off, for "stay" (a creature told to stay is not coming to him), and the callers
     * never ask for an undo, a refused boss or a rule for a whole kind.
     */
    public static boolean plays(Boolean wasFriendly, Boolean wasFollow, Boolean nowFriendly, Boolean nowFollow,
                                boolean asksToStay) {
        if (asksToStay) {
            return false;
        }
        boolean friendlyOn = !on(wasFriendly) && on(nowFriendly);
        boolean followOn = !on(wasFollow) && on(nowFollow);
        return friendlyOn || followOn;
    }

    private static boolean on(Boolean b) {
        return Boolean.TRUE.equals(b);
    }

    /** At most this many creatures of one wish come to him; the rest are befriended without a cue. */
    public static final int MAX_CREATURES = 6;
    /** Several creatures start one after another, this many ticks apart, so they come in a run, not a clump. */
    public static final int QUEUE_GAP = 8;
    /** Only the first this many of a run get hearts (six wolves with five hearts each is a fountain). */
    public static final int HEARTED = 2;

    /**
     * The cue tick a creature added to a run starts on: {@link #QUEUE_GAP} after the one before ({@code lastStart}), and
     * never on a tick the cue has already stepped ({@code stepped}, the last tick it stepped; -1 before its first), so
     * the creature's first step, the one that sizes it, is one the cue still takes.
     */
    public static int startAt(int stepped, int lastStart) {
        return Math.max(stepped + 1, lastStart + QUEUE_GAP);
    }

    /** Does the {@code index}th creature of a run (0 the first) get hearts? */
    public static boolean hearts(int index) {
        return index >= 0 && index < HEARTED;
    }

    // ---- size -------------------------------------------------------------------------------------------------------

    /** How a creature comes to him: the prototype's five classes, read from its own box. */
    public enum Size {
        SMALL(1.2f), MEDIUM(1.0f), LARGE(0.8f), BIG(0.6f), GIANT(0.5f);

        /** The pitch of its leap or stomp: lower for a bigger creature. */
        public final float pitch;

        Size(float pitch) {
            this.pitch = pitch;
        }

        /** Small and medium ones leap; large and giant ones take heavy steps. */
        public boolean leaps() {
            return this == SMALL || this == MEDIUM;
        }
    }

    /**
     * The class of a creature {@code width} across and {@code height} tall (its box, or the union of its parts): taller
     * than 1.4 is medium, than 3 (or wider than 2) large, than 6 (or wider than 5) big, than 12 (or wider than 11) giant.
     */
    public static Size size(double width, double height) {
        double half = Math.max(0, width) / 2;
        if (height > 12 || half > 5.5) {
            return Size.GIANT;
        }
        if (height > 6 || half > 2.5) {
            return Size.BIG;
        }
        if (height > 3 || half > 1.0) {
            return Size.LARGE;
        }
        if (height > 1.4) {
            return Size.MEDIUM;
        }
        return Size.SMALL;
    }

    /** It stops this far from him: two blocks plus its own radius (a wolf about 2.3, a 30-block giant about 11). */
    public static double stopDistance(double width) {
        return 2 + Math.max(0, width) / 2;
    }

    // ---- the bound --------------------------------------------------------------------------------------------------

    /** Ticks from the start until its first move (it turns to him first). */
    public static final int FIRST_MOVE = 6;
    /** Ticks between two moves. */
    public static final int MOVE_EVERY = 12;
    /** At most this many moves; then it stops where it is and the arrival plays there. */
    public static final int MAX_MOVES = 8;
    /** At most this far a move (the review's patch: it was 3). */
    public static final double MAX_HOP = 2;
    /** Within this of its stop point it has arrived. */
    public static final double CLOSE_ENOUGH = 1;
    /** A leap's upward speed (the review's patch: it was 0.42). */
    public static final double LEAP_UP = 0.34;
    /** A heavy step's upward speed: a lurch, not a jump. */
    public static final double STEP_UP = 0.12;
    /** Start speed per block of a leap: air drag carries it about 7.4 times the start speed. */
    public static final double LEAP_PER_BLOCK = 0.135;
    /** Start speed per block of a heavy step: ground friction carries it about 2.2 times. */
    public static final double STEP_PER_BLOCK = 0.45;

    /** Has a creature {@code dist} from him, which stops at {@code stop}, arrived? */
    public static boolean arrived(double dist, double stop) {
        return dist - stop <= CLOSE_ENOUGH;
    }

    /** How far its next move carries it: what is left to its stop point, at most {@link #MAX_HOP}. */
    public static double hop(double dist, double stop) {
        return Math.max(0, Math.min(MAX_HOP, dist - stop));
    }

    /** Its push for a move of {@code blocks}: {horizontal speed, upward speed}. */
    public static double[] push(Size size, double blocks) {
        double b = Math.max(0, blocks);
        return size.leaps() ? new double[] {b * LEAP_PER_BLOCK, LEAP_UP} : new double[] {b * STEP_PER_BLOCK, STEP_UP};
    }

    // ---- the arrival ------------------------------------------------------------------------------------------------

    /** Ticks after arriving that each heart rises: five, one every three ticks. */
    public static final int[] HEART_TICKS = {2, 5, 8, 11, 14};
    /** The warm bell and the amethyst, with the first heart. */
    public static final int OPEN_TICK = 2;
    /** His action bar says it trusts him. */
    public static final int WORDS_TICK = 4;
    /** The cue is over this long after arriving. */
    public static final int ARRIVAL_TICKS = 40;
    /** It holds still in front of him (a hidden Slowness) this long. */
    public static final int HOLD_TICKS = 60;
    /** The longest a cue can last, from its start: every move, then the arrival. */
    public static final int MAX_TICKS = FIRST_MOVE + MAX_MOVES * MOVE_EVERY + ARRIVAL_TICKS;

    /** Is a heart sent {@code sinceArrived} ticks after arriving? */
    public static boolean heartAt(int sinceArrived) {
        for (int t : HEART_TICKS) {
            if (t == sinceArrived) {
                return true;
            }
        }
        return false;
    }

    /**
     * Where the hearts rise. A small or medium creature: just over its head ({@code height + 0.3} up from its feet). A
     * bigger one: on its near side at HIS eye height, so they are in his view rather than ten blocks over him: this far
     * from his eyes toward it ({@code dist} between them, its {@code width}), never nearer than 1.5.
     */
    public static boolean heartsAtHead(Size size) {
        return size.leaps();
    }

    public static double headHeight(double height) {
        return Math.max(0, height) + 0.3;
    }

    public static double heartsAhead(double dist, double width) {
        return Math.max(1.5, dist - Math.max(0, width) / 2 - 0.5);
    }
}
