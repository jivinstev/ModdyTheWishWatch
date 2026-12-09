package com.moddingfromamod.wish.reveal;

import java.util.Iterator;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;

import com.moddingfromamod.event.EventOrigin;
import com.moddingfromamod.event.StagedEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * <b>An event, met by its wish's event handoff where it begins</b> (owner, 2026-12-09).
 *
 * <p>Every event reports where its effect begins ({@link EventOrigin}, {@code EventBuild.origin}). When one is staged
 * for a wisher whose evolved pillar is up, or whose event handoff is already waiting, it is noted here and HELD at its
 * first tick ({@link StagedEvent#holdForReveal}, at most {@link #HOLD_MS}); the handoff ({@link Handoffs.Bolt}) claims
 * it, fires its bolt to that point, plays the sky ripple there, and lets the event out at the ripple's pulse, so the
 * weather pours, the meteor comes, the wave rolls from where the ripple was. Nothing is special-cased per wish: the
 * origin is the event's own, and an event that reports none leaves the handoff over the pillar. With the kill switch
 * nothing is held. Server thread.
 */
public final class EventCue {

    /** The longest an event waits for its ripple, whatever happens to the reveal. */
    static final long HOLD_MS = 8_000;
    /** A staged event is matched to a handoff for this long. */
    static final long FRESH_MS = 15_000;
    /** A handoff takes an event of someone else (or nobody's) only this close to its pillar. */
    static final double NEAR = 64;

    record Cue(ServerLevel level, UUID viewer, StagedEvent event, long atMs, boolean held) {
    }

    private static final ConcurrentLinkedDeque<Cue> RECENT = new ConcurrentLinkedDeque<>();

    private EventCue() {
    }

    /** An event was just staged (by a wish's tool or command, or a served wish's command), with its origin. */
    public static void staged(ServerLevel level, ServerPlayer viewer, StagedEvent e) {
        if (level == null || e == null || e.origin() == null || !PillarLook.evolved()) {
            return;
        }
        UUID who = viewer == null ? null : viewer.getUUID();
        boolean waiting = who != null && (WishOrbs.evolvedPillarFor(who) || Reveals.boltWaitingFor(who));
        long now = System.currentTimeMillis();
        if (waiting && e.notStarted()) {
            e.holdForReveal(now + HOLD_MS);
        }
        prune(now);
        RECENT.addFirst(new Cue(level, who, e, now, waiting));
    }

    /**
     * The event a handoff for {@code owner} at ({@code x}, {@code z}) plays at: his own newest, else the newest near the
     * pillar in this world; taken, so no two handoffs claim one. Null when there is none (yet).
     */
    static Cue claim(ServerLevel level, UUID owner, double x, double y, double z) {
        long now = System.currentTimeMillis();
        prune(now);
        Cue near = null;
        for (Cue c : RECENT) {
            if (c.level() != level) {
                continue;
            }
            if (owner != null && owner.equals(c.viewer())) {
                RECENT.remove(c);
                return c;
            }
            if (near == null && c.event().origin().distanceTo(x, c.event().origin().y(), z) <= NEAR) {
                near = c;
            }
        }
        if (near != null) {
            RECENT.remove(near);
        }
        return near;
    }

    private static void prune(long now) {
        for (Iterator<Cue> it = RECENT.iterator(); it.hasNext(); ) {
            if (now - it.next().atMs() > FRESH_MS) {
                it.remove();
            }
        }
    }

    /** Everything forgotten (a restart). */
    static void clear() {
        for (Cue c : RECENT) {
            c.event().releaseForReveal();
        }
        RECENT.clear();
    }
}
