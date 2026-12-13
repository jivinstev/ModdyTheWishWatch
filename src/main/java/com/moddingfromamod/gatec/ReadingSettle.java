package com.moddingfromamod.gatec;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * <b>Has the quantity a film measures settled?</b> Two consecutive readings agree, within an absolute or a relative
 * tolerance, whichever is wider. A film reads its own oracle quantity again until it has, rather than photographing
 * after a fixed wait: on a CI runner the integrated server and the client's draw can each lag behind the client tick a
 * fixed wait was tuned on, and the frame then shows a state still on its way (#171).
 *
 * <p>A CONTROL ({@link #control}) is a reading that must be non-zero for the frame to say anything (a vanilla cow's
 * shadow): zero is never settled, so the film reads again, and a control that is still zero at {@link #max} readings
 * is {@link #unmeasurable} — the film then says it could not measure, and never judges the rig on it.
 *
 * <p>Pure: no Minecraft, unit-tested; the films feed it.
 */
final class ReadingSettle {

    private final int max;
    private final double absTol;
    private final double relTol;
    private final boolean control;
    private final List<Double> readings = new ArrayList<>();

    private ReadingSettle(int max, double absTol, double relTol, boolean control) {
        if (max < 2) {
            throw new IllegalArgumentException("two readings at least: " + max);
        }
        this.max = max;
        this.absTol = absTol;
        this.relTol = relTol;
        this.control = control;
    }

    /** A measurement: settled when two consecutive readings agree; zero is a legitimate value. */
    static ReadingSettle measure(int max, double absTol, double relTol) {
        return new ReadingSettle(max, absTol, relTol, false);
    }

    /** A control: as {@link #measure}, and a zero (or negative) reading is never settled. */
    static ReadingSettle control(int max, double absTol, double relTol) {
        return new ReadingSettle(max, absTol, relTol, true);
    }

    /** Add a reading. True when the film should stop reading: settled, or out of readings. */
    boolean offer(double value) {
        readings.add(value);
        return settled() || readings.size() >= max;
    }

    /** The last two readings agree (and, for a control, the last is above zero). */
    boolean settled() {
        int n = readings.size();
        if (n < 2) {
            return false;
        }
        double a = readings.get(n - 2);
        double b = readings.get(n - 1);
        if (control && (a <= 0 || b <= 0)) {
            return false;
        }
        return Math.abs(a - b) <= Math.max(absTol, relTol * Math.max(Math.abs(a), Math.abs(b)));
    }

    /** A control that never read above zero: the frame says nothing, and the film must not judge on it. */
    boolean unmeasurable() {
        return control && readings.size() >= max && readings.stream().allMatch(v -> v <= 0);
    }

    /** The reading to judge on: the last. NaN before any. */
    double last() {
        return readings.isEmpty() ? Double.NaN : readings.get(readings.size() - 1);
    }

    int count() {
        return readings.size();
    }

    /** "12, 340, 352 (settled)" — for the film's notes and its diagnosis. */
    String describe() {
        StringBuilder b = new StringBuilder();
        for (double v : readings) {
            if (b.length() > 0) {
                b.append(", ");
            }
            b.append(v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.3f", v));
        }
        return b + (settled() ? " (settled)" : unmeasurable() ? " (a control that never read above zero)"
                : " (did not settle in " + max + " readings)");
    }
}
