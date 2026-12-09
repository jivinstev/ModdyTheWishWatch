package com.moddingfromamod.wish.reveal;

/**
 * <b>The evolved wish pillar, decided without a game</b>. Pure: no Minecraft, so the timing a child would
 * notice, the budget a server pays and the kill switch are unit-tested rather than eyeballed.
 *
 * <p><b>The colour rule is unchanged</b>: a pillar is drawn in its wisher's {@link PillarPalette} (world wishes
 * crimson), never recoloured by character or kind. What this adds is WHO is wishing, told by shape, motion and pace
 * (phase 1, gathering), and WHAT is coming, told by the shape of the handoff when the kind is known (phase 2, commit):
 * <ul>
 *   <li><b>The Apprentice</b> (and a Builder make, a button or a served wish: anything whose picks are known at once):
 *   a beam with a bright core snaps down and three rings click on, about 0.4 s ({@link #snapRingTick}).</li>
 *   <li><b>The Magician</b>: a column rises slowly while rings of enchanting glyphs stack and turn round it, one ring
 *   per plan step ({@link #magicianRings}), looping for any length of wait.</li>
 *   <li><b>Commit</b>: one white flash for everyone ({@link #COMMIT_TICKS}), then the kind's handoff.</li>
 * </ul>
 *
 * <p><b>The kill switch</b> is the setting {@code reveal.pillar} ({@link #SETTING}): {@code classic} draws the pillar
 * and reveals exactly as before this change; {@code evolved} (the default) draws this one. A dedicated server can also
 * set {@code -Dmoddingfromamod.reveal.pillar=classic}.
 */
public final class PillarLook {

    private PillarLook() {
    }

    /** The setting that picks the pillar ({@code config/SettingsCatalog}). */
    public static final String SETTING = "reveal.pillar";
    /** The system property that wins over the setting, for a server's start line. */
    public static final String PROPERTY = "moddingfromamod.reveal.pillar";
    public static final String EVOLVED = "evolved";
    public static final String CLASSIC = "classic";

    /** Which pillar is drawn. */
    public enum Style { CLASSIC, EVOLVED }

    /** Who is wishing: told by the pillar's shape and pace, never by its colour. */
    public enum Character { APPRENTICE, MAGICIAN }

    /** The style a property and a setting value pick: the property first, then the setting; evolved when unset. */
    public static Style styleOf(String property, String setting) {
        String v = property != null && !property.isBlank() ? property : setting;
        return v != null && CLASSIC.equalsIgnoreCase(v.strip()) ? Style.CLASSIC : Style.EVOLVED;
    }

    /** The style in force now: {@link #PROPERTY}, else the setting. */
    public static Style current() {
        return styleOf(System.getProperty(PROPERTY), com.moddingfromamod.config.ModdySettings.get(SETTING).orElse(EVOLVED));
    }

    /** Is the evolved pillar in force now? */
    public static boolean evolved() {
        return current() == Style.EVOLVED;
    }

    // ---- shape ----------------------------------------------------------------------------------------------------

    /** The column: its height, its width, its bright core's width. */
    public static final float COLUMN_H = 9f;
    public static final float COLUMN_W = 0.36f;
    public static final float CORE_W = 0.14f;
    /** The faint far beam kept above the column, so a pillar can still be found from anywhere (the old 48). */
    public static final float FAR_H = 48f;
    public static final float FAR_W = 0.7f;
    /** Where the top of a pillar is, for the bridge: just over the column. */
    public static final double TOP = COLUMN_H + 0.2;

    /** The Apprentice's rings: three, of eight tiles each, this far out. */
    public static final int APP_RINGS = 3;
    public static final int APP_TILES = 8;
    public static final double APP_RADIUS = 0.85;

    /** The Magician's rings: at most five, of eight glyph pairs each, this far out. */
    public static final int MAG_RINGS = 5;
    public static final int GLYPHS = 8;
    public static final double MAG_RADIUS = 1.5;
    /** Radians per tick a glyph ring turns (one turn in 72 ticks, the prototype's 36 steps of 2). */
    public static final double MAG_SPIN = Math.PI * 2 / 72;
    /** Ticks between two pose updates of a glyph ring; the client eases between them. */
    public static final int MAG_POSE_EVERY = 4;
    /** Ticks the Magician's column takes to rise. */
    public static final int MAG_RISE = 50;
    /** A new glyph ring never comes sooner than this after the last, so they visibly stack. */
    public static final int MAG_RING_GAP = 10;

    /** The stained glass a palette's column, rings and shards are made of (its outline glows in the halo colour). */
    public static String glassOf(PillarPalette p) {
        String name = p == null ? "cyan" : p.name();
        return "minecraft:" + switch (name) {
            case "violet" -> "purple";
            case "gold" -> "yellow";
            case "crimson" -> "red";
            case "cyan" -> "light_blue";
            default -> name;          // lime, pink, orange, blue, white are glass colours already
        } + "_stained_glass";
    }

    /** Height of the Apprentice's ring {@code k} above the foot. */
    public static double appRingY(int k) {
        return 1.0 + k * 1.1;
    }

    /** Height of the Magician's ring {@code k} above the foot. */
    public static double magRingY(int k) {
        return 1.2 + k * 1.6;
    }

    /** Ticks from the Apprentice's snap until its ring {@code k} clicks on: 3, 5, 7 (the last at 0.35 s). */
    public static int snapRingTick(int k) {
        return 3 + 2 * k;
    }

    /** Ticks the Apprentice's beam takes to snap down to its full height. */
    public static final int SNAP_TICKS = 3;

    /** How many of the Apprentice's rings are on {@code age} ticks after the snap. */
    public static int appRingsOn(long age) {
        int n = 0;
        for (int k = 0; k < APP_RINGS; k++) {
            if (age >= snapRingTick(k)) {
                n++;
            }
        }
        return n;
    }

    /**
     * How many glyph rings the Magician's pillar shows for a plan of {@code steps} at {@code fraction} done: one for the
     * step he is on (so a fresh wish already shows one), one more for each step done, at most {@link #MAG_RINGS}. A
     * plan still being thought about shows one.
     */
    public static int magicianRings(int steps, float fraction) {
        if (steps <= 0) {
            return 1;
        }
        float f = Math.max(0f, Math.min(1f, fraction));
        int done = (int) Math.floor(f * steps + 1e-4);
        return Math.max(1, Math.min(MAG_RINGS, done + 1));
    }

    /**
     * The angle of glyph {@code i} of ring {@code k} at tick {@code now}: rings alternate direction, and the turn never
     * ends (periodic in {@code now}), so the column loops gracefully however long the plan takes.
     */
    public static double glyphAngle(int k, int i, long now) {
        double dir = k % 2 == 0 ? 1 : -1;
        double a = Math.PI * 2 * i / GLYPHS + k * 0.35 + dir * MAG_SPIN * now;
        a %= Math.PI * 2;
        return a < 0 ? a + Math.PI * 2 : a;
    }

    /** Two enchanting glyphs (letters drawn in the alt font) for glyph {@code i} of ring {@code k}, fixed per wish. */
    public static String glyphs(long seed, int k, int i) {
        java.util.Random r = new java.util.Random(seed * 31 + k * 101L + i);
        return "" + (char) ('a' + r.nextInt(26)) + (char) ('a' + r.nextInt(26));
    }

    // ---- commit and handoffs --------------------------------------------------------------------------------------

    /** The commit: one white flash and flare, the same for everyone, before the kind's handoff. */
    public static final int COMMIT_TICKS = 8;

    /** Creature: shards fly out, orbit, lock; the creature is shown at {@link #CREATURE_LOCK}. */
    public static final int CREATURE_ORBIT = COMMIT_TICKS + 8;
    public static final int CREATURE_CLOSE = 40;
    public static final int CREATURE_LOCK = 50;
    public static final int CREATURE_TICKS = 54;
    public static final int SHARDS = 5;
    /** At most this many of a wish's real mobs are built from their own parts; the rest just appear at the lock. */
    public static final int MAX_ASSEMBLED = 4;

    /** Item: the column shrinks to a point, the item pops, spins once, and is given at {@link #ITEM_TICKS}. */
    public static final int ITEM_POP = COMMIT_TICKS + 6;
    public static final int ITEM_SPIN = ITEM_POP + 6;
    public static final int ITEM_SPIN_END = ITEM_SPIN + 16;
    public static final int ITEM_TICKS = 40;

    /** Event: the bolt fires up, then the sky ripple closes in and pulses. */
    public static final int EVENT_FIRE = COMMIT_TICKS + 7;
    public static final int EVENT_PULSE = 36;
    public static final int EVENT_TICKS = 44;
    public static final double SKY_POINT = 13;

    /** Build: the column sinks, a ring spreads to the build's edge, then the blueprint grid holds for the wave. */
    public static final int BUILD_SINK = COMMIT_TICKS + 6;
    public static final int BUILD_GRID = BUILD_SINK + 7;
    /** Ticks from the blueprint starting until the first block of the wave goes down. */
    public static final int BLUEPRINT_LEAD = BUILD_GRID + 10;
    /** A blueprint that never hears its build finish is taken down after this long anyway. */
    public static final int BLUEPRINT_MAX = 20 * 30;
    /** The grid fades this many ticks after the build is up. */
    public static final int BLUEPRINT_FADE = 8;
    /** A build this size or smaller rises as a wave over its blueprint; a bigger one keeps the whirlwind. */
    public static final int SMALL_BUILD = 1500;
    /** How long the rising wave takes, whatever the build's size. */
    public static final int WAVE_TICKS = 40;
    /** The blueprint's lines: at most this many, so a wide build's grid stays inside the budget. */
    public static final int GRID_LINES = 24;
    /** A footprint of this many cells or fewer gets a glowing tile per cell (it reads from a low angle); a wider one lines. */
    public static final int GRID_TILES = 40;

    /** Fizzle: no flash; it wavers twice, its rings drift up, it sinks softly, one mote rises. */
    public static final int FIZZLE_TICKS = 36;

    /** Is a build of {@code blocks} small enough for the blueprint and wave? */
    public static boolean smallBuild(int blocks) {
        return blocks > 0 && blocks <= SMALL_BUILD;
    }

    /** Blocks per tick for the rising wave, so it takes {@link #WAVE_TICKS} whatever the size. */
    public static int wavePerTick(int blocks) {
        return Math.max(1, (int) Math.ceil(blocks / (double) WAVE_TICKS));
    }

    /**
     * The order the wave puts blocks down: bottom layer first, and across each layer from the corner nearest
     * {@code (fromX, fromZ)} outward, so it reads as a wave rising across the blueprint. Smaller sorts first.
     */
    public static long waveKey(int x, int y, int z, int fromX, int fromZ) {
        long across = Math.abs(x - fromX) + (long) Math.abs(z - fromZ);
        return ((long) (y + 2048) << 20) | Math.min(across, (1 << 20) - 1);
    }

    /**
     * The ticks from the start of a served wish's reveal at which its commands run, in the evolved look: its climax,
     * the commit flash later than the classic one. A null look (a building) runs at once.
     */
    public static int climax(Reveals.Look look) {
        if (look == null) {
            return 0;
        }
        return switch (look) {
            case CREATURE -> CREATURE_CLOSE;        // the mob appears hidden and is shown at the lock
            case EVENT -> EVENT_PULSE;
            case PICTURE -> COMMIT_TICKS + 18;
            case ITEM -> 0;
            case BUILD, BURST -> COMMIT_TICKS + 2;
        };
    }

    /**
     * The mob types a list of commands summons, in order, one entry per summon ({@code summon snow_golem ~ ~ ~} gives
     * {@code minecraft:snow_golem}). Moddy's own creatures are not here: they stand as rigs, revealed by
     * {@code WishEarlyReveal}. Pure.
     */
    public static java.util.List<String> summoned(java.util.List<String> commands) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String raw : commands == null ? java.util.List.<String>of() : commands) {
            String c = raw == null ? "" : raw.strip();
            if (c.startsWith("/")) {
                c = c.substring(1);
            }
            // "execute ... run summon x": the summon is the part after the last " run "
            int run = c.lastIndexOf(" run ");
            if (run >= 0) {
                c = c.substring(run + 5).strip();
            }
            String[] w = c.split("\\s+");
            if (w.length < 2 || !"summon".equals(w[0])) {
                continue;
            }
            String id = w[1].toLowerCase(java.util.Locale.ROOT);
            if (!id.contains(":")) {
                id = "minecraft:" + id;
            }
            if (id.startsWith(com.moddingfromamod.ModdingFromAModMod.MODID + ":")) {
                continue;
            }
            out.add(id);
        }
        return out;
    }

    // ---- two pillars at once --------------------------------------------------------------------------------------

    /** Two wishers' pillars this close (horizontally, in one world) are joined by a bridge. */
    public static final double BRIDGE_RANGE = 24;
    /** One side of a bridge that committed may re-form within this long and keep its bridge. */
    public static final int BRIDGE_GRACE = 200;
    /** Ticks a new bridge takes to draw itself from one top to the other. */
    public static final int BRIDGE_DRAW = 10;
    /** At most this many bridges stand at once in a world (a crowd joins the nearest pairs). */
    public static final int MAX_BRIDGES = 4;

    // ---- the speed budget -----------------------------------------------------------------------------------------

    /**
     * The most display entities one pillar holds while gathering: the column, its core and the far beam, plus the
     * Magician's five rings of eight glyphs (the Apprentice's is 3 + 24 = 27).
     */
    public static final int MAX_PILLAR_DISPLAYS = 3 + MAG_RINGS * GLYPHS;
    /** The most display entities one handoff holds at its peak (a blueprint's ring and grid, or a creature's shards and parts). */
    public static final int MAX_HANDOFF_DISPLAYS = 48;
    /** The most display entities one bridge holds: one strip per colour, each two crossed bands. */
    public static final int BRIDGE_DISPLAYS = 4;
    /** The most particles one pillar, handoff or bridge sends in one tick. */
    public static final int MAX_PARTICLES_PER_TICK = 48;

    /**
     * One pillar's, handoff's or bridge's particles, through {@link FxBudget}: its own ceiling of
     * {@link #MAX_PARTICLES_PER_TICK} a tick (an {@code FxBudget} of its own), then the server-wide
     * {@link FxBudget#SHARED} that the Go somewhere ring and the shatter death spend from too. A burst over either is
     * trimmed rather than a frame dropped. {@code now} is the SERVER tick: the shared count starts again on it.
     */
    public static final class Budget {
        private final FxBudget own = new FxBudget(0, MAX_PARTICLES_PER_TICK);
        private final FxBudget shared;

        public Budget() {
            this(FxBudget.SHARED);
        }

        public Budget(FxBudget shared) {
            this.shared = shared;
        }

        /** Up to {@code want} particles at server tick {@code now}: what both allowances still have. */
        public int take(long now, int want) {
            return shared.particles(now, own.particles(now, want));
        }
    }
}
