package com.moddingfromamod.wish.reveal;

import java.util.Iterator;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;

import com.moddingfromamod.event.EventOrigin;
import com.moddingfromamod.event.StagedEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * <b>An event, met by its build-up where it begins</b> (owner, 2026-12-09 and 2026-12-10).
 *
 * <p>Every event reports where its effect begins and the shape of its build-up ({@link EventOrigin},
 * {@code EventBuild.origin}). When one is staged for a wisher whose evolved pillar is up, or whose event handoff is
 * already waiting, it is noted here and HELD at its first tick ({@link StagedEvent#holdForReveal}, at most
 * {@link #HOLD_MS}); the handoff ({@link Handoffs.Bolt}) claims it, fires its bolt to that point, plays the event's
 * {@link BuildUp} there, and lets the event out at its pulse, so the weather pours, the meteor comes, the wave rolls
 * from where the build-up was. With no pillar up (a schedule, a grown-up's {@code /moddyevent stage}) the same
 * build-up plays there alone, without the bolt ({@link Handoffs.Alone}), and lets it out the same way. Nothing is
 * special-cased per wish: the origin is the event's own. An event that reports none (a countdown, a build-up itself)
 * is never held. With the kill switch nothing is held. Server thread.
 */
public final class EventCue {

    /** The longest an event waits for its build-up, whatever happens to the reveal. */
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
        } else if (e.notStarted() && !Reveals.boltWaitingNear(level, e.origin().x(), e.origin().z(), NEAR)) {
            // no pillar to meet it: its build-up plays where it begins by itself, and lets it out at the pulse
            e.holdForReveal(now + HOLD_MS);
            Reveals.buildUpAlone(level, viewer, e, now);
            return;
        }
        // a handoff may claim it: his own (held for it), or someone else's waiting near (unheld, as ever; no second build-up)
        prune(now);
        RECENT.addFirst(new Cue(level, who, e, now, waiting));
    }

    /**
     * The other events of {@code first}'s viewer staged within {@link Handoffs.Alone#SHARE_MS} of it, taken: a
     * handoff lets them out at the same pulse (one build-up for a wish that stages two events at once).
     */
    static java.util.List<Cue> claimSiblings(Cue first) {
        java.util.List<Cue> out = new java.util.ArrayList<>();
        if (first.viewer() == null) {
            return out;
        }
        for (Cue c : RECENT) {
            if (c.level() == first.level() && first.viewer().equals(c.viewer())
                    && Math.abs(c.atMs() - first.atMs()) <= Handoffs.Alone.SHARE_MS) {
                RECENT.remove(c);
                out.add(c);
            }
        }
        return out;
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
