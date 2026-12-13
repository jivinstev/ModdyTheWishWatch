package com.moddingfromamod.wish.reveal;

/**
 * <b>How long a client eases a display that the server moves or reposes on a cadence</b>. Pure: no Minecraft.
 *
 * <p>A display's ease (its {@code teleport_duration} for a move, its {@code interpolation_duration} for a new pose)
 * runs on the client's own 20 Hz clock and stops when it has run out. With an ease exactly as long as the gap between
 * two updates (an update every 2 ticks eased over 2), every update that reaches the client a moment late, because the
 * server's tick ran long or the two clocks drifted apart, leaves the piece standing still until it comes: it glides a
 * few frames, halts, glides again. That was the stutter in every take filmed on 2026-12-09.
 *
 * <p>An ease that outlasts the gap never runs out between two updates, so the client is always gliding toward the
 * newest target. For a piece moving at a steady speed it glides at exactly that speed (it trails by the ease; the
 * speed is the same for any ease longer than the gap), and it keeps gliding through a server dip down to about 7 TPS.
 * {@link #simulate} replays the client's rule so {@code FxGlideTest} can show both.
 */
public final class FxGlide {

    private FxGlide() {
    }

    /** The ease for an update every {@code every} server ticks: {@code 2 × every + 1}, always longer than the gap. */
    public static int easeFor(int every) {
        return 2 * Math.max(1, every) + 1;
    }

    /**
     * The client's view of a display that eases from where it is SHOWN toward each new target over {@code ease} client
     * ticks, as {@code Display}'s pose interpolation does: one value per client tick. {@code arrivals[i]} is the
     * client tick at which update {@code i} (target {@code targets[i]}) reaches it, in order.
     */
    public static double[] simulate(int ticks, int[] arrivals, double[] targets, int ease) {
        double[] shown = new double[ticks];
        double from = targets.length > 0 ? targets[0] : 0, to = from;
        int start = 0, next = 0;
        double now = from;
        for (int t = 0; t < ticks; t++) {
            while (next < arrivals.length && arrivals[next] <= t) {
                from = now;             // the new ease starts from what is on screen
                to = targets[next];
                start = arrivals[next];
                next++;
            }
            // shown at the END of client tick t: an update taken in at the start of tick t has eased one tick already
            double p = ease <= 0 ? 1 : Math.min(1, (t - start + 1) / (double) ease);
            now = from + (to - from) * p;
            shown[t] = now;
        }
        return shown;
    }
}
