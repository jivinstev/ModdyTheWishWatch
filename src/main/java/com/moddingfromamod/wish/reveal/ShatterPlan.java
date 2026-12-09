package com.moddingfromamod.wish.reveal;

/**
 * <b>The shatter death's sizes, timing and motion</b> (#3057 in the design tracker): a wished creature built from
 * parts falls apart into them when it dies. The reverse of the parts orbiting and locking at its birth. Pure: no
 * Minecraft; {@link ShatterDeath} carries it out.
 *
 * <p>By size (the creature's largest extent, in blocks):
 * <ul>
 *   <li><b>tiny</b> (under {@link #TINY_BELOW}): pops into at most {@link #MAX_PARTS_TINY} parts with a poof; quick;</li>
 *   <li><b>medium</b>: its parts burst out, tumble, fall, bounce once or twice, settle and fade (the prototype's 40
 *   ticks);</li>
 *   <li><b>giant</b> (from {@link #GIANT_FROM}): breaks in stages, top first, over about a second, with a dust ring.</li>
 * </ul>
 * In water the parts sink slowly; in the air (a flier) they fall to the ground below. The real mob dies normally first
 * (its loot and experience are vanilla's), so a part is only ever a display that was already drawing it.
 */
public final class ShatterPlan {

    private ShatterPlan() {
    }

    public enum Tier { TINY, MEDIUM, GIANT }

    /** Below this largest extent, in blocks, a creature is tiny. */
    public static final double TINY_BELOW = 1.0;
    /** From this largest extent, in blocks, a creature is giant. */
    public static final double GIANT_FROM = 3.0;

    public static final int MAX_PARTS_TINY = 5;
    public static final int MAX_PARTS_MEDIUM = 24;
    public static final int MAX_PARTS_GIANT = 40;

    /** Ticks between two position and spin updates of a part (the client glides between them). */
    public static final int STEP = 2;
    /** Ticks a part takes to shrink away at its end. */
    public static final int FADE = 8;
    /** Ticks between a giant's stages. */
    public static final int STAGE_TICKS = 6;
    /** A giant breaks in this many stages, top first. */
    public static final int STAGES = 4;

    public static Tier classify(double extent) {
        if (extent < TINY_BELOW) {
            return Tier.TINY;
        }
        return extent >= GIANT_FROM ? Tier.GIANT : Tier.MEDIUM;
    }

    /** How many of a creature's {@code parts} fly apart at most; the rest go in the poof at once. */
    public static int keep(Tier t, int parts) {
        int cap = switch (t) {
            case TINY -> MAX_PARTS_TINY;
            case MEDIUM -> MAX_PARTS_MEDIUM;
            case GIANT -> MAX_PARTS_GIANT;
        };
        return Math.max(0, Math.min(parts, cap));
    }

    /** How long a part lives from its release, fade included. */
    public static int life(Tier t) {
        return switch (t) {
            case TINY -> 16;
            case MEDIUM -> 40;
            case GIANT -> 40;
        };
    }

    /**
     * The tick a part is released: at once, but a giant's parts in {@link #STAGES} stages, top first.
     *
     * @param heightFrac where the part sits up the creature, 0 at its feet and 1 at its top
     */
    public static int releaseTick(Tier t, double heightFrac) {
        if (t != Tier.GIANT) {
            return 0;
        }
        double h = Math.max(0, Math.min(1, heightFrac));
        int stage = (int) Math.min(STAGES - 1, Math.floor((1 - h) * STAGES));
        return stage * STAGE_TICKS;
    }

    /** The whole shatter's last tick, from the death. */
    public static int endTick(Tier t) {
        return (t == Tier.GIANT ? (STAGES - 1) * STAGE_TICKS : 0) + life(t);
    }

    /** Is this part shrinking away at {@code age} ticks after its release? */
    public static boolean fading(Tier t, int age) {
        return age >= life(t) - FADE;
    }

    /** Where it falls: in the open air, in water, or (a flier's parts) from high above the ground. */
    public enum Medium { AIR, WATER }

    /** Per-tick pull down, in blocks per tick per tick. */
    public static double gravity(Medium m) {
        return m == Medium.WATER ? 0.012 : 0.06;
    }

    /** Per-tick drag on speed. */
    public static double drag(Medium m) {
        return m == Medium.WATER ? 0.88 : 0.98;
    }

    /** How much of its fall a part keeps when it hits the floor. */
    public static final double BOUNCE = 0.35;
    /** How much of its sideways speed a part keeps on each bounce. */
    public static final double FRICTION = 0.6;

    /**
     * A part's first velocity {x, y, z}, blocks per tick: outward from the creature's middle along {@code (ox, oz)}
     * (its offset from the middle; a part straight above or below is sent a way of its own), with a small kick up.
     * {@code seed} varies it a little per part, the same every time.
     */
    public static double[] launch(Tier t, double ox, double oy, double oz, int seed) {
        double speed = switch (t) {
            case TINY -> 0.22;
            case MEDIUM -> 0.16;
            case GIANT -> 0.20;
        };
        double len = Math.sqrt(ox * ox + oz * oz);
        double dx, dz;
        if (len < 1e-3) {
            double a = (seed * 2.399963) % (2 * Math.PI);   // the golden angle: parts on the axis spread evenly
            dx = Math.cos(a);
            dz = Math.sin(a);
        } else {
            dx = ox / len;
            dz = oz / len;
        }
        double jitter = 0.8 + 0.4 * frac(seed * 0.618034);
        double up = (t == Tier.TINY ? 0.18 : 0.12) + 0.08 * frac(seed * 0.414214) + (oy > 0 ? 0.02 : 0);
        return new double[]{dx * speed * jitter, up, dz * speed * jitter};
    }

    /** Radians a part turns per tick as it tumbles. */
    public static double spin(Tier t, int seed) {
        double base = t == Tier.TINY ? 0.45 : t == Tier.MEDIUM ? 0.3 : 0.18;
        return base * (0.7 + 0.6 * frac(seed * 0.732051));
    }

    /** A part's tumble axis {x, y, z}, unit length, the same every time for one seed. */
    public static double[] axis(int seed) {
        double a = frac(seed * 0.381966) * 2 * Math.PI;
        double y = frac(seed * 0.236068) * 2 - 1;
        double r = Math.sqrt(Math.max(0, 1 - y * y));
        return new double[]{r * Math.cos(a), y, r * Math.sin(a)};
    }

    /** A part in flight: where it is, how it moves, how often it has bounced. Mutable; stepped by {@link #step}. */
    public static final class Part {
        public double x, y, z, vx, vy, vz;
        public int bounces;

        public Part(double x, double y, double z, double[] v) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.vx = v[0];
            this.vy = v[1];
            this.vz = v[2];
        }

        /** Resting: on the floor and barely moving. */
        public boolean settled(double floorY) {
            return y <= floorY + 1e-6 && Math.abs(vy) < 0.02 && Math.abs(vx) + Math.abs(vz) < 0.01;
        }
    }

    /**
     * Move a part on by {@code ticks}: drag, gravity, and a bounce off the floor at {@code floorY} (it never goes
     * below it). Returns true when it hit the floor this step (for a bounce sound, once).
     */
    public static boolean step(Part p, Medium m, double floorY, int ticks) {
        boolean hit = false;
        double g = gravity(m);
        double k = drag(m);
        for (int i = 0; i < ticks; i++) {
            p.vx *= k;
            p.vz *= k;
            p.vy = p.vy * k - g;
            p.x += p.vx;
            p.y += p.vy;
            p.z += p.vz;
            if (p.y < floorY) {
                p.y = floorY;
                if (p.vy < -0.05) {
                    hit = true;
                    p.bounces++;
                    p.vy = -p.vy * BOUNCE;
                } else {
                    p.vy = 0;
                }
                p.vx *= FRICTION;
                p.vz *= FRICTION;
            }
        }
        return hit;
    }

    private static double frac(double v) {
        return v - Math.floor(v);
    }
}
