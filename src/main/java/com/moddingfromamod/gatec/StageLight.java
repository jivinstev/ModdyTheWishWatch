package com.moddingfromamod.gatec;

/**
 * <b>Has the stage's light reached the client?</b> A film's floor is laid with {@code setBlock} in an empty section high
 * in a superflat sky, and the client draws it with whatever light it has for that section: before the server's light
 * update arrives, that is none. On a CPU-starved CI runner it arrived late enough to be filmed (#171): a 26.3
 * {@code vanillapitch} frame from above had the whole floor behind the creature drawn near-black, which its face
 * classifier counted as 10270 face pixels; and {@code vanillastate} measured no shadow for any subject, the vanilla cow
 * included, because Minecraft draws no shadow where the light at the feet is 3 or less.
 *
 * <p>So a film shoots only once every sampled point on its floor reads lit on the CLIENT, as the open noon sky lights it
 * ({@link #LIT}), in two readings {@link #STILL_TICKS} apart, with at least {@link #MIN_FLOOR} of the points on a floor
 * block the client already has. A stage that is not lit within {@link #MAX_TICKS} is a fault of the setup, never a
 * finding: the film ends as "could not run".
 *
 * <p>Pure: the client's readings are fed in ({@link ClientHarness#stageLit}).
 */
final class StageLight {

    /** Raw brightness every floor point must read: the open sky at noon is 15. */
    static final int LIT = 12;
    static final int STILL_TICKS = 10;
    static final int MAX_TICKS = 400;
    /** Of the sampled points, at least this share must be over a floor block the client already has. */
    static final double MIN_FLOOR = 0.5;

    enum Step { WAIT, LIT, GIVE_UP }

    private int firstLitAt = -1;
    private int startedAt = -1;
    private boolean gaveUp;
    private String last = "no reading yet";

    /**
     * @param ticks      the film's tick counter
     * @param brightness the client's raw brightness at each sampled point (above the floor)
     * @param onFloor    whether the client has a floor block under each point
     */
    Step offer(int ticks, int[] brightness, boolean[] onFloor) {
        if (gaveUp) {
            return Step.WAIT;
        }
        if (startedAt < 0 || ticks < startedAt) {
            startedAt = ticks;
            firstLitAt = -1;
        }
        int floor = 0;
        int min = Integer.MAX_VALUE;
        int dark = 0;
        for (int i = 0; i < brightness.length; i++) {
            if (!onFloor[i]) {
                continue;
            }
            floor++;
            min = Math.min(min, brightness[i]);
            if (brightness[i] < LIT) {
                dark++;
            }
        }
        boolean lit = floor > 0 && floor >= MIN_FLOOR * brightness.length && dark == 0;
        last = floor + " of " + brightness.length + " points on the floor, " + dark + " of them dark"
                + (floor == 0 ? "" : ", the darkest at raw brightness " + min) + " (lit is " + LIT + "+)";
        if (!lit) {
            firstLitAt = -1;
        } else if (firstLitAt < 0) {
            firstLitAt = ticks;
        } else if (ticks - firstLitAt >= STILL_TICKS) {
            return Step.LIT;
        }
        if (ticks - startedAt >= MAX_TICKS) {
            gaveUp = true;
            return Step.GIVE_UP;
        }
        return Step.WAIT;
    }

    /** The last reading, for the film's notes and its "could not run". */
    String last() {
        return last;
    }

    /** Ticks waited from the first reading to the latest. */
    int waited(int ticks) {
        return startedAt < 0 ? 0 : ticks - startedAt;
    }
}
