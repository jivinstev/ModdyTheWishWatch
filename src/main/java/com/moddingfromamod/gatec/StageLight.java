package com.moddingfromamod.gatec;

/**
 * <b>Does the client have the light the server gave the stage?</b> A film lays its floor with {@code setBlock} in an
 * empty section high in a superflat sky. On a CPU-starved CI runner the client then kept that section's light at zero
 * while the integrated server held 15 (measured, #171: "client 0 (sky 0), server 15 (sky 15)", for 400 ticks): the
 * server's light update went out before its light engine had published the new light, and none followed. Filmed so:
 * <ul>
 *   <li>{@code vanillapitch} drew the floor behind the creature black, and its face classifier counted the floor as
 *       10270 face pixels ("from ABOVE the face sits -0.500");</li>
 *   <li>{@code vanillahair}'s face box grew over the hair the same way ("827 hair px and 1551 skin px");</li>
 *   <li>{@code vanillastate} read no shadow for anyone, the cow included: no shadow is drawn at a raw light of 3 or
 *       less.</li>
 * </ul>
 * The mod does not touch light or its packets; the floor is the film's own setup. So a film shoots only once the
 * client's light AGREES with the server's at every sampled floor point, in two readings {@link #STILL_TICKS} apart, with
 * at least {@link #MIN_FLOOR} of the points on a floor block the client already has; while they disagree for
 * {@link #RESEND_AFTER} ticks, the harness asks for the floor's light to be sent again ({@link Step#RESEND}). Not agreed
 * within {@link #MAX_TICKS}: the film could not run, never a verdict.
 *
 * <p>Pure: the readings are fed in ({@link ClientHarness#stageLit}).
 */
final class StageLight {

    static final int STILL_TICKS = 10;
    static final int MAX_TICKS = 400;
    /** Ticks of disagreement before the light is sent again, and between two re-sends. */
    static final int RESEND_AFTER = 20;
    /** Of the sampled points, at least this share must be over a floor block the client already has. */
    static final double MIN_FLOOR = 0.5;

    enum Step { WAIT, RESEND, LIT, GIVE_UP }

    private int firstAgreedAt = -1;
    private int startedAt = -1;
    private int disagreeSince = -1;
    private int lastResend = Integer.MIN_VALUE / 2;
    private int resends;
    private boolean gaveUp;
    private String last = "no reading yet";

    /**
     * @param ticks   the film's tick counter
     * @param client  the client's raw brightness just above each sampled point
     * @param server  the integrated server's raw brightness at the same points
     * @param onFloor whether the client has a floor block under each point
     */
    Step offer(int ticks, int[] client, int[] server, boolean[] onFloor) {
        if (gaveUp) {
            return Step.WAIT;
        }
        if (startedAt < 0 || ticks < startedAt) {
            startedAt = ticks;
            firstAgreedAt = -1;
            disagreeSince = -1;
        }
        int floor = 0;
        int differ = 0;
        int worst = -1;
        for (int i = 0; i < client.length; i++) {
            if (!onFloor[i]) {
                continue;
            }
            floor++;
            if (client[i] != server[i]) {
                differ++;
                if (worst < 0 || Math.abs(client[i] - server[i]) > Math.abs(client[worst] - server[worst])) {
                    worst = i;
                }
            }
        }
        boolean enoughFloor = floor > 0 && floor >= MIN_FLOOR * client.length;
        boolean agreed = enoughFloor && differ == 0;
        last = floor + " of " + client.length + " points on the floor, " + differ + " lit differently on the client"
                + (worst < 0 ? "" : " (worst: client " + client[worst] + ", server " + server[worst] + ")")
                + (resends == 0 ? "" : "; light sent again " + resends + "x");
        if (!agreed) {
            firstAgreedAt = -1;
        } else if (firstAgreedAt < 0) {
            firstAgreedAt = ticks;
        } else if (ticks - firstAgreedAt >= STILL_TICKS) {
            return Step.LIT;
        }
        if (ticks - startedAt >= MAX_TICKS) {
            gaveUp = true;
            return Step.GIVE_UP;
        }
        if (enoughFloor && differ > 0) {
            if (disagreeSince < 0) {
                disagreeSince = ticks;
            }
            if (ticks - disagreeSince >= RESEND_AFTER && ticks - lastResend >= RESEND_AFTER) {
                lastResend = ticks;
                resends++;
                return Step.RESEND;
            }
        } else {
            disagreeSince = -1;
        }
        return Step.WAIT;
    }

    /** The last reading, for the film's notes and its "could not run". */
    String last() {
        return last;
    }

    int resends() {
        return resends;
    }

    /** Ticks waited from the first reading to the latest. */
    int waited(int ticks) {
        return startedAt < 0 ? 0 : ticks - startedAt;
    }
}
