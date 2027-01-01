package com.moddingfromamod.wish.reveal;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/**
 * <b>After the arrival, the effect</b> (owner's rule, 2026-12-10): when a wish makes a creature and also gives it
 * something with an animation of its own ("a wolf pet that follows me": made, then befriended), the creature's arrival
 * plays first, and the effect's animation when the arrival is over. This is where any effect queues its cue for a
 * creature that may still be arriving.
 *
 * <p>The API, for any effect (the hearts of a creature that comes to you, a fight's charge):
 * <pre>{@code
 * ArrivalCues.after(creature, c -> startMyCue(c));   // server thread
 * }</pre>
 * The cue runs at once when the creature is not arriving, or the moment its arrival is over: a summoned mob shown at its
 * handoff's lock or its entrance's landing ({@link SummonWatch#show}, {@code Handoffs.Entrance}), a Moddy creature
 * whose parts have locked on ({@link RigAssembly}). It is dropped when the creature is gone by then, and on a world
 * stop. A cue never waits longer than its arrival can last: a hidden mob is shown after {@link SummonWatch#MAX_HIDDEN}
 * whatever happens, and a waiting creature after {@link RigAssembly#WAIT_TICKS}, and each of those ends its arrival.
 *
 * <p>An arrival in progress is: a mob hidden for its handoff ({@link SummonWatch#hidden}), a Moddy creature waiting
 * for or being built by its handoff ({@link RigAssembly}), one that stood up under a pillar in this very tick and will
 * be ({@link RigAssembly#due}), or a creature an entrance holds ({@link #holding}).
 */
public final class ArrivalCues {

    private ArrivalCues() {
    }

    /** What an effect does once a creature has arrived (server thread). */
    @FunctionalInterface
    public interface Cue {
        void play(Entity creature);
    }

    private static final Map<UUID, List<Cue>> WAITING = new ConcurrentHashMap<>();
    /** Creatures an entrance holds without hiding them (one that plays its own entrance). */
    private static final Set<UUID> HELD = ConcurrentHashMap.newKeySet();
    /**
     * Creatures whose own arrival cue is playing (the hearts of one that comes to him), and the game time by which it is
     * over whatever happens. The cue is part of the arrival: what waits for it plays when the cue ends ({@link #cueDone}).
     */
    private static final Map<UUID, Long> CUEING = new ConcurrentHashMap<>();

    /**
     * Play {@code cue} for {@code creature} once its arrival is over: now, when it is not arriving. Server thread.
     * Returns true when the cue waits for the arrival.
     */
    public static boolean after(Entity creature, Cue cue) {
        if (creature == null || cue == null) {
            return false;
        }
        if (!busy(creature)) {
            run(creature, cue);
            return false;
        }
        WAITING.computeIfAbsent(creature.getUUID(), k -> new java.util.concurrent.CopyOnWriteArrayList<>()).add(cue);
        RigAssembly.promise(creature);
        return true;
    }

    /** Is this creature's arrival still playing? */
    public static boolean arriving(Entity creature) {
        if (creature == null) {
            return false;
        }
        UUID id = creature.getUUID();
        return Fx.has(creature, SummonWatch.HIDDEN_TAG) || HELD.contains(id) || RigAssembly.waiting(id)
                || RigAssembly.building(id) || RigAssembly.due(creature);
    }

    /**
     * Is it arriving, or playing its own arrival cue (the hearts of one that comes to him)? What {@link #after} waits
     * for: an effect queued for a creature plays when both are over.
     */
    public static boolean busy(Entity creature) {
        return creature != null && (arriving(creature) || cueing(creature));
    }

    /** Is this creature's own arrival cue playing? One past its time is let go, and what waited for it plays. */
    // (not part of arriving(): an arrival is hidden or held; its cue plays in the open, after it)
    private static boolean cueing(Entity creature) {
        Long until = CUEING.get(creature.getUUID());
        if (until == null) {
            return false;
        }
        if (creature.level().getGameTime() <= until) {
            return true;
        }
        cueDone(creature);
        return false;
    }

    /**
     * {@code creature}'s own arrival cue starts (the hearts): until {@link #cueDone}, or {@code most} ticks whatever
     * happens, it counts as still arriving, so an effect queued with {@link #after} plays when the cue is over.
     */
    static void cueStarts(Entity creature, int most) {
        if (creature != null) {
            CUEING.put(creature.getUUID(), creature.level().getGameTime() + Math.max(1, most));
        }
    }

    /** {@code creature}'s own arrival cue is over: what waited for it plays now (no second cue). */
    static void cueDone(Entity creature) {
        if (creature == null || CUEING.remove(creature.getUUID()) == null) {
            return;
        }
        List<Cue> cues = WAITING.remove(creature.getUUID());
        if (cues == null || creature.isRemoved() || !(creature.level() instanceof ServerLevel level)
                || !level.getServer().isRunning()) {
            return;
        }
        for (Cue c : new ArrayList<>(cues)) {
            run(creature, c);
        }
    }

    /** How many cues wait for this creature (tests). */
    public static int waiting(Entity creature) {
        List<Cue> l = creature == null ? null : WAITING.get(creature.getUUID());
        return l == null ? 0 : l.size();
    }

    /** An entrance holds this creature (shown, playing its own entrance) until {@link #arrived}. */
    static void holding(Entity creature) {
        if (creature != null) {
            HELD.add(creature.getUUID());
        }
    }

    /** This creature's arrival is over: what waited for it plays now. */
    static void arrived(Entity creature) {
        arrived(creature, null);
    }

    /**
     * As {@link #arrived(Entity)}, for {@code wisher}'s wish (null: read off the creature). And the result rule of
     * #3060: a creature that arrives friendly or following him (its species' temper, a pick's "Follows you", whatever
     * set it) comes to him with hearts now, once ({@link TrustCue#ask} plays a creature's cue at most once).
     */
    static void arrived(Entity creature, UUID wisher) {
        if (creature == null) {
            return;
        }
        HELD.remove(creature.getUUID());
        List<Cue> cues = WAITING.remove(creature.getUUID());
        if (creature.isRemoved() || !(creature.level() instanceof ServerLevel level) || !level.getServer().isRunning()) {
            return;          // gone, or the world is stopping: nothing to play it on
        }
        // the arrival's own cue first (the hearts of one that comes to him), then what waited for the arrival: each goes
        // through after(), so an effect that waits for the hearts too (a fight's charge) plays when they are over
        if (creature instanceof net.minecraft.world.entity.Mob mob && creature.isAlive()) {
            var pet = com.moddingfromamod.mob.PetBehaviours.of(mob);
            if (Boolean.TRUE.equals(pet.friendly()) || Boolean.TRUE.equals(pet.follow())) {
                // the wish's own child (or its pet owner); never the nearest player, never a spectator
                UUID who = wisher != null ? wisher : petOwnerOrWisher(creature);
                if (who != null) {
                    TrustCue.ask(null, who, mob);
                }
            }
        }
        if (cues != null) {
            for (Cue c : new ArrayList<>(cues)) {
                after(creature, c);
            }
        }
    }

    /** Its pet owner, else the child whose live wish brought it in; null when neither is known. */
    private static UUID petOwnerOrWisher(Entity e) {
        String pet = com.moddingfromamod.mob.PetBehaviours.ownerStored(e);
        if (!pet.isEmpty()) {
            try {
                return UUID.fromString(pet);
            } catch (IllegalArgumentException ignored) {
                // fall through
            }
        }
        String wish = com.moddingfromamod.mob.WishMobLimit.wishOf(e.getUUID());
        if (wish != null) {
            for (var run : com.moddingfromamod.marshal.Marshal.global().all()) {
                if (run.wishId().toString().equals(wish)) {
                    return run.playerId();
                }
            }
        }
        return null;
    }

    private static void run(Entity creature, Cue cue) {
        try {
            cue.play(creature);
        } catch (RuntimeException e) {
            Reveals.LOGGER.warn("[reveal] an arrival cue threw", e);
        }
    }

    /** World stop. */
    static void clear() {
        WAITING.clear();
        HELD.clear();
        CUEING.clear();
    }
}
