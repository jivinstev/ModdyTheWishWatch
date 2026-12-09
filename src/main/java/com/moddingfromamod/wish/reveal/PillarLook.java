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
 *   a beam of light snaps down from the sky and three rings click on, about 0.4 s ({@link #snapRingTick}).</li>
 *   <li><b>The Magician</b>: the beam rises slowly into the sky while ring after ring of enchanting glyphs stacks up
 *   round it ({@link #magicianRings}), a tall, busy, turning column, looping for any length of wait; each plan step he
 *   finishes sends a pulse up through the rings ({@link #pulseScale}).</li>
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

    /**
     * The beam is light, not a post: two flat, camera-facing bands of light in the wisher's colour (a glow and a thin
     * bright core, see-through, drawn at full brightness), running the whole height of the far beam, so there is no
     * end partway up. {@link #COLUMN_H} is only how high the busy part (rings, glyphs, the bridge) reaches.
     */
    public static final float COLUMN_H = 9f;
    /** The glow round the core, and the core itself. */
    public static final float GLOW_W = 0.42f;
    public static final float CORE_W = 0.13f;
    /** The faint far beam, so a pillar can still be found from anywhere (the old 48); the glow and core run as high. */
    public static final float FAR_H = 48f;
    public static final float FAR_W = 0.7f;
    /** The glow and the core: as tall as the far beam, into the sky. */
    public static final float BEAM_H = FAR_H;
    /** Where the top of a pillar is, for the bridge: just over the busy part. */
    public static final double TOP = COLUMN_H + 0.2;

    /** The glow band: the wisher's halo colour, see-through. */
    public static int glowArgb(PillarPalette p) {
        return 0x70000000 | (p.halo() & 0xFFFFFF);
    }

    /**
     * The core: the wisher's colour lifted halfway to white, mostly opaque, so it reads as the bright heart of the
     * light and is still unmistakably his colour (white stays white).
     */
    public static int coreArgb(PillarPalette p) {
        int rgb = p.halo() & 0xFFFFFF;
        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        r += (255 - r) / 2;
        g += (255 - g) / 2;
        b += (255 - b) / 2;
        return 0xD0000000 | (r << 16) | (g << 8) | b;
    }

    /** The Apprentice's rings: three, of eight tiles each, this far out. */
    public static final int APP_RINGS = 3;
    public static final int APP_TILES = 8;
    public static final double APP_RADIUS = 0.85;

    /**
     * The Magician's column of glyphs: ten rings of ten glyph pairs stacked up the beam (the prototype's ten a ring),
     * filling it from the foot while the beam rises, so a Magician's wish is a tall, busy, turning column from the first
     * seconds, whatever his plan says (one ring per plan step, five at most, was easy to miss).
     */
    public static final int MAG_RINGS = 10;
    public static final int GLYPHS = 10;
    /** How far out ring {@code k} turns: a gentle taper toward the top. */
    public static double magRadius(int k) {
        return 1.6 - 0.04 * k;
    }
    /** The radius of the bottom ring (the widest). */
    public static final double MAG_RADIUS = 1.6;
    /** Radians per tick a glyph ring turns (one turn in 72 ticks, the prototype's 36 steps of 2). */
    public static final double MAG_SPIN = Math.PI * 2 / 72;
    /** Ticks between two pose updates of a glyph ring: every pillar tick. */
    public static final int MAG_POSE_EVERY = 2;
    /** The client eases each glyph pose over this long, longer than the gap, so a ring never halts ({@link FxGlide}). */
    public static final int MAG_EASE = FxGlide.easeFor(MAG_POSE_EVERY);
    /** A glyph's size. */
    public static final float GLYPH_SCALE = 2.6f;
    /** Ticks the Magician's beam takes to rise. */
    public static final int MAG_RISE = 50;
    /** Ticks between two rings stacking on, from the foot up: all ten are on as the beam finishes rising. */
    public static final int MAG_RING_GAP = 5;
    /** A plan step done sends a pulse up the rings: this many ticks from one ring to the next. */
    public static final int PULSE_RING_TICKS = 2;
    /** How long the pulse swells one ring. */
    public static final int PULSE_WIDTH = 4;
    /** How much bigger a glyph is at the pulse's peak. */
    public static final double PULSE_SWELL = 0.5;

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

    /** Height of the Magician's ring {@code k} above the foot: ten rings from 0.8 up to about 9.4. */
    public static double magRingY(int k) {
        return 0.8 + k * 0.95;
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
     * How many glyph rings the Magician's column shows {@code age} ticks after it started rising: one at once, then one
     * more every {@link #MAG_RING_GAP} ticks from the foot up, until all {@link #MAG_RINGS} turn round the beam. His plan
     * does not ration them; it shows as pulses ({@link #pulseScale}).
     */
    public static int magicianRings(long age) {
        if (age < 0) {
            return 1;
        }
        return (int) Math.min(MAG_RINGS, 1 + age / MAG_RING_GAP);
    }

    /** How many steps of a plan of {@code steps} are done at {@code fraction}: the count a pulse is sent for. */
    public static int stepsDone(int steps, float fraction) {
        if (steps <= 0) {
            return 0;
        }
        float f = Math.max(0f, Math.min(1f, fraction));
        return (int) Math.floor(f * steps + 1e-4);
    }

    /**
     * A glyph's size factor in ring {@code k}, {@code since} ticks after a plan-step pulse started at the foot: 1, but
     * swelling by up to {@link #PULSE_SWELL} as the pulse passes that ring on its way up. {@code since} below zero (no
     * pulse) is 1.
     */
    public static double pulseScale(int k, long since) {
        if (since < 0) {
            return 1;
        }
        double d = Math.abs(since - (double) k * PULSE_RING_TICKS);
        return 1 + PULSE_SWELL * Math.max(0, 1 - d / PULSE_WIDTH);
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
    /**
     * The flight to his hands: long enough to follow by eye (0.8 s; it was 4 ticks, and the display was taken away
     * before the client's glide had carried it a block), then held at his hands while that glide lands.
     */
    public static final int ITEM_FLY = 16;
    public static final int ITEM_LAND = 4;
    /** The item is in his inventory (a served wish's is given) this many ticks after the commit starts. */
    public static final int ITEM_TICKS = ITEM_SPIN_END + ITEM_FLY + ITEM_LAND;

    /** How far along its flight the item is at handoff tick {@code age}: 0 at the end of the spin, 1 at his hands. */
    public static double itemFlight(int age) {
        return Math.max(0, Math.min(1, (age - ITEM_SPIN_END) / (double) ITEM_FLY));
    }

    /** How high above the straight line the item flies at {@code t} of a flight of {@code dist} blocks: a low arc. */
    public static double itemArc(double t, double dist) {
        double u = Math.max(0, Math.min(1, t));
        return Math.sin(Math.PI * u) * Math.min(1.5, 0.4 + 0.25 * Math.max(0, dist));
    }

    /** The item's size at {@code t} of its flight, as a share of its full size: whole, then shrinking into his hands. */
    public static double itemShrink(double t) {
        double u = Math.max(0, Math.min(1, t));
        return u < 0.7 ? 1 : 1 - (u - 0.7) / 0.3;
    }

    /**
     * Event (jivinstev/moddy-private#3059, the prototype's {@code spike:reveal/ripple}): after the commit the beam draws
     * up to a point; it waits for the event to say where it begins ({@link #ORIGIN_WAIT} at most, else over the pillar,
     * {@link #SKY_POINT} up); a bolt fires from the top of the pillar to that point ({@link #BOLT_TICKS}); there three
     * rings of glowing panes ripple inward ({@link #RIPPLE_CONV}), a core swells ({@link #RIPPLE_HOLD}), one pulse ring
     * flies outward and the event pours out of the point ({@link #RIPPLE_PULSE}); the panes fade ({@link #RIPPLE_END}).
     */
    public static final int EVENT_FIRE = COMMIT_TICKS + 7;
    public static final int ORIGIN_WAIT = 40;
    public static final int BOLT_TICKS = 6;
    public static final int RIPPLE_CONV = 36;
    public static final int RIPPLE_HOLD = 14;
    public static final int RIPPLE_PULSE = RIPPLE_CONV + RIPPLE_HOLD;
    public static final int RIPPLE_END = RIPPLE_PULSE + 14;
    /** The ripple's rings: three of this many panes, starting this far out; its pulse flies out this far. */
    public static final int RIPPLE_RINGS = 3;
    public static final int RIPPLE_PANES = 16;
    public static final double RIPPLE_R0 = 9;
    public static final double RIPPLE_OUT = 14;
    /** The pulse when the event's origin is known at once (a served wish: its event is staged right after the commit). */
    public static final int EVENT_PULSE = EVENT_FIRE + BOLT_TICKS + RIPPLE_PULSE;
    /** The longest an event handoff can last: the longest wait for its origin, then the bolt and the whole ripple. */
    public static final int EVENT_TICKS = EVENT_FIRE + ORIGIN_WAIT + BOLT_TICKS + RIPPLE_END;
    public static final double SKY_POINT = 13;

    /**
     * How far out ripple ring {@code k} (of {@link #RIPPLE_RINGS}) is {@code t} ticks into the ripple: each travels in
     * from the rim to the point and round again, a third of a pass behind the one before, and on the last pass every
     * ring ends at the point (the prototype's {@code (1 - ph)^1.3}). Pure.
     */
    public static double rippleRadius(int k, int t) {
        double ph = (t / (double) RIPPLE_CONV + k / (double) RIPPLE_RINGS) % 1.0;
        if (t > RIPPLE_CONV - (RIPPLE_RINGS - 1 - k) * 6 && ph < 0.5) {
            ph = 1.0;
        }
        if (t >= RIPPLE_CONV) {
            ph = 1.0;
        }
        return RIPPLE_R0 * Math.pow(1 - ph, 1.3) + 0.2;
    }

    /**
     * How big an event's ripple is, as a share of the prototype's ({@link #RIPPLE_R0}): an event of radius
     * {@code radius} gets rings about as wide as itself, never smaller than the prototype's and at most 2.6 times it (a big
     * wave's, 50 blocks off, read as a speck at the prototype's size). Pure.
     */
    public static double rippleScale(double radius) {
        return Math.max(1, Math.min(2.6, radius / RIPPLE_R0));
    }

    /** How high ripple ring {@code k} bobs over the point {@code t} ticks in (a wave passing through it). */
    public static double rippleLift(int k, int t) {
        double ph = (t / (double) RIPPLE_CONV + k / (double) RIPPLE_RINGS) % 1.0;
        return t >= RIPPLE_CONV ? 0 : 0.4 * Math.sin(ph * Math.PI);
    }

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
    /** An Apprentice's "no match": his beam snaps down where the pillar would have stood and holds this long, then fizzles. */
    public static final int NO_MATCH_LEAD = 10;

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
            case EVENT -> COMMIT_TICKS + 2;          // staged at once, held, and let out at the ripple's pulse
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
    /**
     * A bridge's motes (for a client that cannot see its bands): every {@code BRIDGE_MOTE_EVERY} ticks,
     * {@code BRIDGE_BURSTS} bursts of {@code BRIDGE_MOTES} dust per colour spread along it, and one end rod. Few packets
     * ({@link #bridgePacketsPerSecond}): a Bedrock client is sent one per burst.
     */
    public static final int BRIDGE_MOTE_EVERY = 8;
    public static final int BRIDGE_BURSTS = 2;
    public static final int BRIDGE_MOTES = 8;

    /** Particle packets a standing bridge sends a viewer each second. */
    public static double bridgePacketsPerSecond() {
        return (2.0 * BRIDGE_BURSTS + 1) * 20.0 / BRIDGE_MOTE_EVERY;
    }

    // ---- the speed budget -----------------------------------------------------------------------------------------

    /**
     * The most display entities one pillar holds while gathering: the far beam, the glow and the core, plus the
     * Magician's ten rings of ten glyphs (the Apprentice's is 3 + 24 = 27). Pillars draw these from their own allowance,
     * {@link FxBudget#PILLARS}, not the shared one, so a Magician's full column never starves a ring or a shatter.
     */
    public static final int MAX_PILLAR_DISPLAYS = 3 + MAG_RINGS * GLYPHS;
    /** The most display entities one handoff holds at its peak (a blueprint's ring and grid, or a creature's shards and parts). */
    public static final int MAX_HANDOFF_DISPLAYS = 56;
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
