package com.moddingfromamod.wish.reveal;

/**
 * <b>The speed budget the Go somewhere ring, the shatter death and the wish handoffs share</b> (the pillars have their
 * own display allowance, {@link #PILLARS}): how many display entities they may hold
 * alive at once, and how many particles they may send in one server tick. Pure: no Minecraft.
 *
 * <p>Both effects ask before they spend. A ring or a shatter that cannot get its displays still plays (particles and
 * sound only; the trip itself is never held up by the budget), and a shatter that gets fewer displays than it has parts
 * keeps the largest and lets the rest go at once. Particles over the tick's cap are simply not sent that tick.
 *
 * <p>The numbers, which the pull request quotes:
 * <ul>
 *   <li>{@link #MAX_DISPLAYS}: alive at once, both effects together. A ring is {@link TravelPlan#RING_SEGMENTS} at
 *   each end; a shatter at most {@link ShatterPlan#MAX_PARTS_GIANT}.</li>
 *   <li>{@link #MAX_PARTICLES_PER_TICK}: sent per tick, both effects together.</li>
 * </ul>
 */
public final class FxBudget {

    /** Display entities alive at once, rings and shatters together: four trips and two medium shatters. */
    public static final int MAX_DISPLAYS = 160;

    /** Particles sent in one server tick, rings and shatters together. */
    public static final int MAX_PARTICLES_PER_TICK = 240;

    /** The one budget the game uses. Tests make their own. */
    public static final FxBudget SHARED = new FxBudget(MAX_DISPLAYS, MAX_PARTICLES_PER_TICK);

    /**
     * Display entities the wish pillars themselves may hold at once, on top of {@link #MAX_DISPLAYS}: two Magicians'
     * full glyph columns ({@link PillarLook#MAX_PILLAR_DISPLAYS} each) and an Apprentice's pillar beside them. Pillars
     * have their own allowance so a busy column never takes the displays a ring or a shatter needs, and a crowd of
     * pillars can never starve them; the handoffs and bridges still spend from {@link #SHARED}.
     */
    public static final int MAX_PILLAR_DISPLAYS = 2 * PillarLook.MAX_PILLAR_DISPLAYS + 3 + PillarLook.APP_RINGS * PillarLook.APP_TILES;

    /** The pillars' own allowance (displays only; a pillar's particles still count in {@link #SHARED}). */
    public static final FxBudget PILLARS = new FxBudget(MAX_PILLAR_DISPLAYS, 0);

    private final int maxDisplays;
    private final int maxParticles;
    private int displays;
    private long tick = Long.MIN_VALUE;
    private int particlesThisTick;

    public FxBudget(int maxDisplays, int maxParticles) {
        this.maxDisplays = Math.max(0, maxDisplays);
        this.maxParticles = Math.max(0, maxParticles);
    }

    /** Take up to {@code want} displays; returns how many were granted (0 when the budget is spent). */
    public synchronized int grantDisplays(int want) {
        int got = Math.max(0, Math.min(want, maxDisplays - displays));
        displays += got;
        return got;
    }

    /** All {@code want} displays or none: a ring is either whole or not drawn. */
    public synchronized boolean takeDisplays(int want) {
        if (want < 0 || displays + want > maxDisplays) {
            return false;
        }
        displays += want;
        return true;
    }

    /** Give back {@code n} displays (removed). Never below zero. */
    public synchronized void giveBack(int n) {
        displays = Math.max(0, displays - Math.max(0, n));
    }

    /** How many displays are held now. */
    public synchronized int displays() {
        return displays;
    }

    /**
     * Ask to send {@code want} particles during server tick {@code now}; returns how many may be sent. The count
     * starts again at every new tick.
     */
    public synchronized int particles(long now, int want) {
        if (now != tick) {
            tick = now;
            particlesThisTick = 0;
        }
        int got = Math.max(0, Math.min(want, maxParticles - particlesThisTick));
        particlesThisTick += got;
        return got;
    }

    /** Everything back (server stop). */
    public synchronized void reset() {
        displays = 0;
        particlesThisTick = 0;
        tick = Long.MIN_VALUE;
    }
}
