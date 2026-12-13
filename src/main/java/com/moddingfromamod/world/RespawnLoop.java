package com.moddingfromamod.world;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * <b>Is he dying in a loop on his own base, and what keeps him safe once Moddy saves him?</b> The owner's island was
 * covered in lava; every respawn put him back in it and he died again before he could open the watch. {@link #died}
 * is told of each death ON HIS OWN BASE, with what killed him, and answers true ONCE when there have been
 * {@link #DEATHS} inside {@link #WINDOW_MS}: the moment Moddy saves him (moves him somewhere safe by his home, no
 * command for him to run). It answers true again only {@link #SAVE_COOLDOWN_MS} after the last save, so a child who
 * walks straight back into the lava is not pulled out of it on every death; the respawn grace still covers him.
 *
 * <p>Minecraft-free, so the counting and the protection are a Gate A test; {@code RespawnGuard} is the game-facing
 * half.
 */
public final class RespawnLoop {

    /** Deaths inside the window that make a loop. */
    public static final int DEATHS = 3;
    /** The window, in milliseconds of real time (a death screen is real time, not ticks). */
    public static final long WINDOW_MS = 120_000L;
    /** After a save, how long before another: two minutes, the window again. */
    public static final long SAVE_COOLDOWN_MS = 120_000L;

    /** What killed him, as far as the save cares. */
    public enum Cause {
        /** Lava, fire, a magma block, a burning effect. */
        FIRE,
        /** A fall, or the void under an island. */
        FALL,
        /** Water over his head. */
        DROWNING,
        /** Anything else (a mob, a wither rose, a cactus). */
        OTHER
    }

    /**
     * What a save gives him, in ticks; 0 is none. Fire resistance always, as the respawn grace does; a short shield
     * (Resistance V: no damage at all) so whatever killed him cannot do it again while he gets his bearings; slow
     * falling after a fall or the void; water breathing after drowning.
     */
    public record Protection(int fireTicks, int shieldTicks, int slowFallTicks, int breathTicks) {
    }

    /** Ten seconds of fire resistance, as the respawn grace. */
    public static final int FIRE_TICKS = 200;
    /** Five seconds of no damage at all. */
    public static final int SHIELD_TICKS = 100;
    /** Ten seconds of slow falling or water breathing. */
    public static final int CAUSE_TICKS = 200;

    /** The protection for a loop of {@code cause}. Pure. */
    public static Protection protectionFor(Cause cause) {
        Cause c = cause == null ? Cause.OTHER : cause;
        return new Protection(FIRE_TICKS, SHIELD_TICKS, c == Cause.FALL ? CAUSE_TICKS : 0,
                c == Cause.DROWNING ? CAUSE_TICKS : 0);
    }

    private record Death(long at, Cause cause) {
    }

    private final Map<UUID, Deque<Death>> deaths = new HashMap<>();
    private final Map<UUID, Long> savedAt = new HashMap<>();

    /** {@link #died(UUID, long, Cause)} with no known cause. */
    public synchronized boolean died(UUID id, long nowMs) {
        return died(id, nowMs, Cause.OTHER);
    }

    /** He died on his own base at {@code nowMs}, of {@code cause}. True when this is the moment to save him. */
    public synchronized boolean died(UUID id, long nowMs, Cause cause) {
        if (id == null) {
            return false;
        }
        Deque<Death> d = deaths.computeIfAbsent(id, k -> new ArrayDeque<>());
        d.addLast(new Death(nowMs, cause == null ? Cause.OTHER : cause));
        while (!d.isEmpty() && nowMs - d.peekFirst().at() >= WINDOW_MS) {
            d.removeFirst();
        }
        if (d.size() < DEATHS) {
            return false;
        }
        Long last = savedAt.get(id);
        if (last != null && nowMs - last < SAVE_COOLDOWN_MS) {
            return false;
        }
        savedAt.put(id, nowMs);
        return true;
    }

    /** What the loop is: the cause most of the window's deaths share; a tie goes to the latest of them. */
    public synchronized Cause loopCause(UUID id) {
        Deque<Death> d = id == null ? null : deaths.get(id);
        if (d == null || d.isEmpty()) {
            return Cause.OTHER;
        }
        Map<Cause, Integer> n = new EnumMap<>(Cause.class);
        for (Death x : d) {
            n.merge(x.cause(), 1, Integer::sum);
        }
        Cause best = null;
        for (var it = d.descendingIterator(); it.hasNext(); ) {   // latest first, so a tie goes to the latest
            Cause c = it.next().cause();
            if (best == null || n.get(c) > n.get(best)) {
                best = c;
            }
        }
        return best;
    }

    /** He left: start counting afresh. */
    public synchronized void forget(UUID id) {
        deaths.remove(id);
        savedAt.remove(id);
    }
}
