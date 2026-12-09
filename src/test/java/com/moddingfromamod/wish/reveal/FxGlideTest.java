package com.moddingfromamod.wish.reveal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * The stutter of 2026-12-09, replayed without a game: a display reposed every N ticks and eased over exactly N stands
 * still whenever an update is late; eased over {@link FxGlide#easeFor} it never does, and still moves at the true speed.
 */
class FxGlideTest {

    /** Updates every {@code every} ticks of a piece moving 1 unit a tick, each reaching the client {@code late[i]} late. */
    private static double[] run(int every, int ease, int[] late) {
        int n = late.length;
        int[] at = new int[n];
        double[] to = new double[n];
        for (int i = 0; i < n; i++) {
            at[i] = i * every + late[i];
            to[i] = (i + 1) * every;        // each update aims where the piece is one gap later
        }
        return FxGlide.simulate(n * every, at, to, ease);
    }

    /** Ticks (after warm-up) on which the shown piece did not move. */
    private static int halts(double[] shown, int from) {
        int h = 0;
        for (int t = Math.max(1, from); t < shown.length; t++) {
            if (Math.abs(shown[t] - shown[t - 1]) < 1e-9) {
                h++;
            }
        }
        return h;
    }

    @Test
    void theEaseIsAlwaysLongerThanTheGap() {
        for (int every = 1; every <= 8; every++) {
            assertTrue(FxGlide.easeFor(every) > every, "every " + every);
        }
        assertEquals(3, FxGlide.easeFor(1));
        assertEquals(5, FxGlide.easeFor(2));
        assertEquals(3, FxGlide.easeFor(0), "never below one tick's gap");
    }

    @Test
    void anEaseAsLongAsTheGapHaltsOnEveryLateUpdateAndTheLongerOneNever() {
        // the server ran a little late on every third update (a long tick, or the two clocks drifting)
        int[] late = new int[60];
        for (int i = 0; i < late.length; i++) {
            late[i] = i % 3 == 2 ? 1 : 0;
        }
        double[] tight = run(2, 2, late), loose = run(2, FxGlide.easeFor(2), late);
        assertTrue(halts(tight, 10) >= 15, "the old ease: halts " + halts(tight, 10));
        assertEquals(0, halts(loose, 10), "the new ease never halts");
    }

    @Test
    void itStillMovesAtTheTrueSpeedAndThroughAServerDip() {
        int[] onTime = new int[80];
        double[] shown = run(2, FxGlide.easeFor(2), onTime);
        // steady state: one unit a tick, the true speed
        for (int t = 40; t < shown.length; t++) {
            assertEquals(1.0, shown[t] - shown[t - 1], 1e-3, "tick " + t);
        }
        // a dip to ~8 TPS: every update a growing 1.5 ticks later than the one before, for a while
        int[] dip = new int[80];
        for (int i = 20; i < 40; i++) {
            dip[i] = (int) Math.round((i - 19) * 0.5);
        }
        for (int i = 40; i < 80; i++) {
            dip[i] = 10;
        }
        assertEquals(0, halts(run(2, FxGlide.easeFor(2), dip), 10), "slower, but never standing still");
    }
}
