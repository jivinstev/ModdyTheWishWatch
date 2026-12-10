package com.moddingfromamod.wish.reveal;

import com.moddingfromamod.event.EventOrigin;

/**
 * <b>The event build-up, decided without a game</b> (owner, 2026-12-10): ONE parametric shape, drawn from the envelope
 * every event reports ({@link EventOrigin}: its foot, heading, width, depth, height and top), with nothing typed per
 * event or per kind of event. Pure: no Minecraft, so its shapes, its clock and its budget are unit-tested.
 *
 * <p>Rings of panes in the wisher's colour (alternately his glass and white with his glow) are stacked from the
 * envelope's foot to its top: one level for a flat thing (two rings, one just inside the other), more the taller it
 * stands ({@link #rings}). Each ring is an ellipse as wide and as deep as the envelope, turned to its heading, and
 * widened toward the top by its {@code topScale}. So a crack's is a flat ring on the ground, a tornado's a funnel as tall
 * as the tornado flaring to its top, a wave's a wall as wide and tall as the wave, a whirlpool's a cone dipping into it.
 * <ul>
 *   <li><b>Gather</b> (0 to {@link #GATHER}): every pane starts outside its ring at the foot and closes in onto it,
 *   turning a little and rising to its ring's height, the rings a step behind each other;</li>
 *   <li><b>Hold</b> ({@link #GATHER} to {@link #PULSE}): the outline stands complete, and a core of his glass swells in
 *   its middle;</li>
 *   <li><b>Pulse</b> ({@link #PULSE}): a white flash, sparks, his colour, and the event is let out; the panes fly out
 *   and fade by {@link #END}.</li>
 * </ul>
 * The clock is the sky ripple's it replaces ({@link PillarLook#RIPPLE_CONV}, {@link PillarLook#RIPPLE_PULSE},
 * {@link PillarLook#RIPPLE_END}), so the event is let out exactly when it was. Sizes are the event's own; the one cap,
 * for every event alike, is {@link #MAX_SPAN} across and {@link #MAX_TALL} up or down.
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

    /** Panes for a flat envelope, and for one that stands up (or dips); shared out among its rings. */
    public static final int FLAT_PANES = 24;
    public static final int TALL_PANES = 48;
    /** The fewest panes a ring is drawn with. */
    public static final int MIN_RING = 6;
    /** A standing envelope gets one more ring for every this many blocks of height, between three and six. */
    public static final double RING_EVERY = 6;
    public static final int MIN_TALL_RINGS = 3;
    public static final int MAX_RINGS = 6;
    /** The one cap, for every event alike: no wider than this, no taller (or deeper) than that. */
    public static final double MAX_SPAN = 96;
    public static final double MAX_TALL = 64;
    /** A pane is sized to fill its share of its ring, within these. */
    public static final double PANE_MIN = 0.5;
    public static final double PANE_MAX = 2.5;
    /** How far a ring turns while it gathers (rings alternate direction). */
    public static final double SPIN = 0.8;
    /** Each ring starts this much of the gather after the one below it. */
    public static final double LAG = 0.08;
    /** At the feet of whoever is near, for an event with no one place: at most this many players, this far. */
    public static final int MAX_PLAYERS = 4;
    public static final double FEET_REACH = 48;

    /**
     * An envelope made drawable: capped, with its rings and panes counted. {@code ax, az} is across its heading (its
     * width), {@code lx, lz} along it (its depth); with no heading, east and south.
     */
    public record Shape(double width, double depth, double height, double topScale, int rings, int perRing,
                        double ax, double az, double lx, double lz) {
        /** Does it stand up (or dip), rather than lie flat? */
        public boolean tall() {
            return Math.abs(height) >= 1;
        }

        public int panes() {
            return rings * perRing;
        }
    }

    /** How many rings an envelope {@code height} tall is drawn with: two for a flat one, three to six standing. */
    public static int rings(double height) {
        double h = Math.min(MAX_TALL, Math.abs(height));
        if (h < 1) {
            return 2;
        }
        return (int) Math.max(MIN_TALL_RINGS, Math.min(MAX_RINGS, 1 + Math.ceil(h / RING_EVERY)));
    }

    /** {@code o} made drawable, its panes shared with {@code share - 1} others (one per player at the feet). */
    public static Shape shape(EventOrigin o, int share) {
        double h = Math.max(-MAX_TALL, Math.min(MAX_TALL, o.height()));
        int rings = rings(h);
        int total = (Math.abs(h) >= 1 ? TALL_PANES : FLAT_PANES) / Math.max(1, share);
        int per = Math.max(MIN_RING, total / rings);
        double lx = o.headed() ? o.hx() : 0, lz = o.headed() ? o.hz() : 1;
        double ax = -lz, az = lx;
        return new Shape(Math.min(MAX_SPAN, o.width()), Math.min(MAX_SPAN, o.depth()), h, o.topScale(), rings, per,
                ax, az, lx, lz);
    }

    /** The displays one envelope holds: its panes, and a core unless it plays at the feet. */
    public static int displays(EventOrigin o, int players) {
        if (o.atFeet()) {
            int n = feetRings(players);
            return n * shape(o, n).panes();
        }
        return shape(o, 1).panes() + 1;
    }

    /** How many feet rings for {@code players} near: one each, at most {@link #MAX_PLAYERS}, at least one. */
    public static int feetRings(int players) {
        return Math.max(1, Math.min(MAX_PLAYERS, players));
    }

    /** Smoothstep, clamped to [0, 1]. */
    static double ease(double t) {
        double u = Math.max(0, Math.min(1, t));
        return u * u * (3 - 2 * u);
    }

    /** Ring {@code k}'s level, 0 at the foot to 1 at the top; a flat envelope's rings are all at the foot. */
    public static double level(Shape s, int k) {
        return s.tall() && s.rings() > 1 ? k / (double) (s.rings() - 1) : 0;
    }

    /** Ring {@code k}'s half-width and half-depth on its outline: the foot's, widened toward the top by topScale. */
    static double[] axes(Shape s, int k) {
        double grow = 1 + (s.topScale() - 1) * level(s, k);
        double inner = s.tall() ? 1 : 1 - 0.15 * k;           // a flat one's second ring just inside the first
        return new double[] {s.width() / 2 * grow * inner, s.depth() / 2 * grow * inner};
    }

    /** How far outside its outline a ring starts: half as wide again, and a few blocks more. */
    static double margin(double a) {
        return a * 0.5 + Math.min(4, 1 + a);
    }

    /** How far ring {@code k} has gathered {@code tick} ticks in: 0 outside, 1 on its outline (by {@link #GATHER}). */
    public static double gathered(Shape s, int k, int tick) {
        double t = tick / (double) GATHER;
        return ease(t * (1 + LAG * (s.rings() - 1)) - LAG * k);
    }

    private static double[] place(Shape s, int i, int k, double a, double b, double y, double turn) {
        double th = 2 * Math.PI * i / s.perRing() + k * 0.26 + turn;
        double across = a * Math.cos(th), along = b * Math.sin(th);
        return new double[] {s.ax() * across + s.lx() * along, y, s.az() * across + s.lz() * along};
    }

    /**
     * Where pane {@code i} of ring {@code k} is {@code tick} ticks into the gather, from the foot: {x, y, z}. It closes
     * in from outside onto its ring's outline, turning a little and rising from the foot to its ring's height. From
     * the hold on it is on the outline.
     */
    public static double[] pane(Shape s, int k, int i, int tick) {
        double e = gathered(s, k, tick);
        double[] ab = axes(s, k);
        double m = margin(Math.max(ab[0], ab[1]));
        double a = ab[0] + m * (1 - e), b = ab[1] + m * (1 - e);
        double y = s.tall() ? s.height() * level(s, k) * e : 0.05 + 0.1 * k;
        double dir = k % 2 == 0 ? 1 : -1;
        return place(s, i, k, a, b, y, SPIN * dir * e);
    }

    /** Where pane {@code i} of ring {@code k} flies to at the pulse: out past where it started, at its ring's height. */
    public static double[] out(Shape s, int k, int i) {
        double[] ab = axes(s, k);
        double m = margin(Math.max(ab[0], ab[1])) + 2;
        double y = s.tall() ? s.height() * level(s, k) : 0.05 + 0.1 * k;
        double dir = k % 2 == 0 ? 1 : -1;
        return place(s, i, k, ab[0] + m, ab[1] + m, y, SPIN * dir);
    }

    /** How big ring {@code k}'s panes are: filling their share of the ring, within {@link #PANE_MIN}..{@link #PANE_MAX}. */
    public static double paneSize(Shape s, int k) {
        double[] ab = axes(s, k);
        double around = 2 * Math.PI * Math.sqrt((ab[0] * ab[0] + ab[1] * ab[1]) / 2);
        return Math.max(PANE_MIN, Math.min(PANE_MAX, around / s.perRing() * 0.55));
    }

    /** The core's height above the foot: the middle of the envelope (below it, for one that dips). */
    public static double coreY(Shape s) {
        return s.tall() ? s.height() / 2 : 0.6;
    }

    /** The core's size at full swell: a quarter of the envelope's narrower span, 1 to 4 blocks. */
    public static double coreSize(Shape s) {
        return Math.max(1, Math.min(4, Math.min(s.width(), s.depth()) * 0.25));
    }

    /** The hum's pitch {@code tick} ticks into the gather: rising. */
    public static float humPitch(int tick) {
        return (float) (0.6 + Math.min(tick, GATHER) / (double) GATHER);
    }
}
