package com.moddingfromamod.wish.reveal;

import com.moddingfromamod.event.EventOrigin.Family;

/**
 * <b>The event build-up, decided without a game</b> (owner, 2026-12-10): what plays where an event begins before it is
 * let out. Pure: no Minecraft, so its shapes, its clock and its budget are unit-tested.
 *
 * <p>One template, one clock, shaped by the event's {@link Family} (chosen from its motion, never per event):
 * <ul>
 *   <li><b>Gather</b> (0 to {@link #GATHER}): panes in the wisher's colour (one ring his glass, one white with his
 *   glow) close in on where the event begins, a hum rising in pitch, one particle following each pane;</li>
 *   <li><b>Hold</b> ({@link #GATHER} to {@link #PULSE}): the gathering is complete; a core of his glass swells at the
 *   point (sky, ground, vortex), the wall stands at full height (sea), the rings sit tight at each player's feet
 *   (everywhere);</li>
 *   <li><b>Pulse</b> ({@link #PULSE}): a white flash, sparks, a burst of his colour, and the event is let out; the panes
 *   fly out and fade by {@link #END}.</li>
 * </ul>
 * The clock is the sky ripple's it replaces ({@link PillarLook#RIPPLE_CONV}, {@link PillarLook#RIPPLE_PULSE},
 * {@link PillarLook#RIPPLE_END}), so the event is let out exactly when it was. Every family is as big as its event
 * ({@link #scale}, the ripple's size factor); the sea's wall is as wide and as tall as its wave.
 */
public final class BuildUp {

    private BuildUp() {
    }

    /** The gather ends, the hold begins. */
    public static final int GATHER = PillarLook.RIPPLE_CONV;
    /** The pulse: the event is let out. */
    public static final int PULSE = PillarLook.RIPPLE_PULSE;
    /** The panes start to fade, after flying out. */
    public static final int FADE = PULSE + 6;
    /** Everything is gone. */
    public static final int END = PillarLook.RIPPLE_END;

    /** The rings (sky, ground, vortex): two of this many panes, this big at 1x. */
    public static final int RINGS = 2;
    public static final int RING_PANES = 12;
    public static final double PANE = 0.7;
    /** The sea's wall: two rows of this many posts, this thick at 1x, the back row this far behind at 1x. */
    public static final int SEA_ROWS = 2;
    public static final int SEA_POSTS = 12;
    public static final double POST = 0.25;
    public static final double ROW_GAP = 1.5;
    /** Everywhere: a ring of this many panes at the feet of each of at most this many players within this reach. */
    public static final int FEET_PANES = 8;
    public static final int MAX_PLAYERS = 4;
    public static final double FEET_REACH = 48;
    public static final double FEET_PANE = 0.5;

    /** How big a build-up is for an event of {@code radius}: the sky ripple's factor, 1x to 2.6x. */
    public static double scale(double radius) {
        return PillarLook.rippleScale(radius);
    }

    /** The display entities a family holds, all taken at once or none ({@link FxBudget#takeDisplays}). */
    public static int displays(Family f, int players) {
        return switch (f) {
            case SKY, GROUND, VORTEX -> RINGS * RING_PANES + 1;          // the rings and the core
            case SEA -> SEA_ROWS * SEA_POSTS;
            case EVERYWHERE -> FEET_PANES * feetRings(players);
        };
    }

    /** How many rings "everywhere" draws for {@code players} near: one each, at most {@link #MAX_PLAYERS}, at least one. */
    public static int feetRings(int players) {
        return Math.max(1, Math.min(MAX_PLAYERS, players));
    }

    /** Smoothstep, clamped to [0, 1]. */
    static double ease(double t) {
        double u = Math.max(0, Math.min(1, t));
        return u * u * (3 - 2 * u);
    }

    /** How far out the rings start, at 1x: wider in the sky. */
    static double ringStart(Family f) {
        return switch (f) {
            case SKY -> 9.0;
            case GROUND, VORTEX -> 7.0;
            case SEA, EVERYWHERE -> 0;
        };
    }

    /** How far a ring turns over the gather: a little (sky, ground), a whole turn (vortex). */
    static double spin(Family f) {
        return switch (f) {
            case SKY -> 0.8;
            case GROUND -> 0.3;
            case VORTEX -> 2 * Math.PI;
            case SEA, EVERYWHERE -> 0;
        };
    }

    /**
     * Where pane {@code i} of ring {@code j} is, {@code tick} ticks into the gather, from the point, at 1x: {x, y, z}.
     * Both rings close in (the second a little behind); in the sky they turn against each other and bob, on the ground
     * they lie flat, and a vortex's turn a whole turn the same way while the second climbs into a funnel. From the
     * hold on, every pane is at the point.
     */
    public static double[] ring(Family f, int j, int i, int tick) {
        double t = tick / (double) GATHER;
        double e = ease(t - 0.12 * j);
        double dir = j == 0 || f == Family.VORTEX ? 1 : -1;
        double a = i / (double) RING_PANES * 2 * Math.PI + j * 0.26 + spin(f) * dir * e;
        double r = (ringStart(f) * Math.pow(1 - e, 1.3) + 0.3) * (j == 0 ? 1 : 0.85);
        double y = switch (f) {
            case SKY -> (j == 0 ? 0.5 : -0.3) * Math.sin(Math.PI * e);
            case GROUND -> 0.05;
            case VORTEX -> 0.05 + (j == 1 ? 2.2 * e : 0);
            case SEA, EVERYWHERE -> 0;
        };
        return new double[] {r * Math.cos(a), y, r * Math.sin(a)};
    }

    /** Where pane {@code i} of ring {@code j} flies to at the pulse, at 1x: out past where it started. */
    public static double[] ringOut(Family f, int j, int i) {
        double out = ringStart(f) + 5;
        double a = i / (double) RING_PANES * 2 * Math.PI + j * 0.26;
        return new double[] {out * Math.cos(a), f == Family.SKY ? 0 : 0.05, out * Math.sin(a)};
    }

    /**
     * Post {@code i} of row {@code j} of the sea's wall, {@code tick} ticks in, for a wave {@code width} wide and
     * {@code height} tall: {across, along, height}. {@code across} runs from one end of the wave to the other (drawing
     * in a quarter as it rises), {@code along} is toward him (the back row stands behind), and the posts stand up to
     * the wave's height (the white back row a quarter taller), waving. Lengths at 1x but for the wave's own.
     */
    public static double[] post(int j, int i, int tick, double width, double height, double scale) {
        double half = width / 2;
        double x0 = -half + i * (2 * half / (SEA_POSTS - 1));
        double e = ease(Math.min(1.0, tick / (double) GATHER));
        double across = x0 * (1 - 0.25 * e);
        double along = -ROW_GAP * scale * j;
        double wave = 0.75 + 0.25 * Math.sin((x0 / Math.max(1e-9, half)) * 6 * 0.9 + tick * 0.35);
        double h = (j == 0 ? height : height * 1.25) * e * wave + 0.05;
        return new double[] {across, along, h};
    }

    /**
     * Pane {@code i} of a ring at a player's feet, {@code tick} ticks in: {x, y, z} from his feet, closing from 3.7
     * blocks to 0.7 while it turns a little; {@code out} (the pulse) flies it out to 6.
     */
    public static double[] feet(int i, int tick, boolean out) {
        double e = ease(tick / (double) GATHER);
        double a = i / (double) FEET_PANES * 2 * Math.PI + 0.5 * e;
        double r = out ? 6.0 : 3.0 * (1 - e) + 0.7;
        return new double[] {r * Math.cos(a), 0.1, r * Math.sin(a)};
    }

    /** The hum's pitch {@code tick} ticks into the gather: rising. */
    public static float humPitch(int tick) {
        return (float) (0.6 + Math.min(tick, GATHER) / (double) GATHER);
    }
}
