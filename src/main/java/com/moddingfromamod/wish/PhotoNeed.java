package com.moddingfromamod.wish;

import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>Does this wish have something to look at when it is done?</b> Minecraft-free.
 *
 * <p>A wish that made a creature or a building ends by looking at it ({@code finish_building}'s photograph) before its
 * verdict; one that only changed a rule or gave an item needs no such turn, and {@code finish_wish} ends it alone. This
 * keeps, per wish, a small state machine that says which. A plug-in that takes the photographs ({@link WishCamera})
 * reads it too, to know when one is wanted.
 *
 * <pre>
 *   open ─▶ PENDING ──declared(photo class)──▶ NEEDS ◀──made(photo class) / photograph──┐
 *              │                                 ▲                                          │
 *              └──declared(item, other)──▶ NONE ─┘ (a NONE wish that makes a creature, or
 *                                                   asks for a photograph, needs one after all)
 *   close (settled, cancelled, failed) ─▶ gone, from any state
 * </pre>
 *
 * <ul>
 *   <li><b>PENDING has no clock</b>: a wish whose kind is not known yet may still need one.</li>
 *   <li><b>Only upward moves are automatic.</b> NONE → NEEDS on any sign of a subject; NEEDS never falls back to NONE
 *       unless the wish turns out to have only put something kept back ({@link #reused}).</li>
 * </ul>
 */
public final class PhotoNeed {

    /** Where a wish stands. */
    public enum Phase { PENDING, NEEDS, NONE }

    /** One wish's need: its phase, its camera class ("" while pending), and when it was opened. */
    public record Need(Phase phase, String cls, long openedMs) { }

    private static final PhotoNeed SHARED = new PhotoNeed();

    /** The server's one register. Tests make their own ({@code new PhotoNeed()}). */
    public static PhotoNeed shared() {
        return SHARED;
    }

    private final Map<UUID, Need> needs = new ConcurrentHashMap<>();
    /**
     * Wishes that RE-MADE something already kept, unchanged (skip the camera: no camera time
     * spent and no wait for one), and what they re-made ({@code kind:id}).
     */
    private final Map<UUID, Set<String>> reused = new ConcurrentHashMap<>();
    /** Wishes that made something NEW: a reuse never releases their camera. */
    private final Set<UUID> authored = ConcurrentHashMap.newKeySet();

    /** A wish was submitted: it wants a camera until its kind says otherwise. Idempotent. */
    public void open(UUID wish, long nowMs) {
        if (wish != null) {
            needs.putIfAbsent(wish, new Need(Phase.PENDING, "", nowMs));
        }
    }

    /** {@code plan_wish}'s kind ({@link WishAim.Kind}'s words). Settles a PENDING wish; upgrades a NONE. */
    public void declared(UUID wish, String planKind, long nowMs) {
        if (reuseOnly(wish)) {
            return;          // it is putting back something kept: no plan makes that need a camera
        }
        move(wish, classOfPlan(planKind), nowMs);
    }

    /** A making tool recorded what it made ({@code MadeKind}). Upgrades only — never releases a camera. */
    public void made(UUID wish, String madeKind, long nowMs) {
        made(wish, madeKind, null, nowMs);
    }

    /**
     * The same, naming WHAT was made: a thing this wish already said it re-made unchanged
     * ({@link #reused}) is not new, so it neither marks the wish as authoring nor wants a camera.
     */
    public void made(UUID wish, String madeKind, String id, long nowMs) {
        if (wish == null) {
            return;
        }
        Set<String> again = reused.get(wish);
        if (id != null && again != null && again.contains(key(madeKind, id))) {
            return;
        }
        String cls = classOfMade(madeKind);
        if (cls != null && !cls.isEmpty()) {
            authored.add(wish);
            move(wish, cls, nowMs);
        }
    }

    /**
     * <b>The wish re-made something already kept, unchanged</b> — a replay command, a kept event
     * staged again as it was, a saved machine rebuilt. Nothing new exists to be seen, so unless it
     * also made something new its camera is released at once and its photograph is skipped
     * ({@link #reuseOnly}): the pictures from when the thing was first made stand. {@code kind}
     * and {@code id} name it as {@code WishRun.made} will ({@code MadeKind}); either may be null for
     * a reuse that records nothing (a replay command through {@code run_command}).
     */
    public void reused(UUID wish, String kind, String id, long nowMs) {
        if (wish == null) {
            return;
        }
        reused.computeIfAbsent(wish, k -> ConcurrentHashMap.newKeySet())
                .add(kind == null || id == null ? "" : key(kind, id));
        if (!authored.contains(wish)) {
            needs.compute(wish, (k, n) -> new Need(Phase.NONE, "reuse", n == null ? nowMs : n.openedMs()));
        }
    }

    /** Did this wish only put back things already kept? Then it takes no camera and no photograph. */
    public boolean reuseOnly(UUID wish) {
        return wish != null && reused.containsKey(wish) && !authored.contains(wish);
    }

    private static String key(String kind, String id) {
        return kind.strip().toLowerCase(Locale.ROOT) + ":" + id.strip();
    }

    /** A photograph was asked for: whatever was declared, this wish needs a camera now. */
    public void photographing(UUID wish, long nowMs) {
        if (wish == null || reuseOnly(wish)) {
            return;
        }
        needs.compute(wish, (k, n) -> {
            long opened = n == null ? nowMs : n.openedMs();
            if (n != null && n.phase() == Phase.NEEDS) {
                return n;
            }
            String cls = n != null && !n.cls().isEmpty() && richness(n.cls()) > 0 ? n.cls() : "photo";
            return new Need(Phase.NEEDS, cls, opened);
        });
    }

    /** The wish ended — granted, failed or cancelled. */
    public void close(UUID wish) {
        if (wish != null) {
            needs.remove(wish);
            reused.remove(wish);
            authored.remove(wish);
        }
    }

    /** This wish's phase, or null when nothing was recorded for it (it then counts as PENDING). */
    public Phase phase(UUID wish) {
        Need n = wish == null ? null : needs.get(wish);
        return n == null ? null : n.phase();
    }

    /** Its camera class ("" while pending, null when unknown). */
    public String cls(UUID wish) {
        Need n = wish == null ? null : needs.get(wish);
        return n == null ? null : n.cls();
    }

    /** Is there anything to photograph? False only for a declared NONE. */
    public boolean wantsPhoto(UUID wish) {
        return phase(wish) != Phase.NONE;
    }

    private void move(UUID wish, String cls, long nowMs) {
        if (wish == null || cls == null) {
            return;
        }
        boolean camera = richness(cls) > 0;
        needs.compute(wish, (k, n) -> {
            long opened = n == null ? nowMs : n.openedMs();
            if (n == null || n.phase() == Phase.PENDING) {
                return new Need(camera ? Phase.NEEDS : Phase.NONE, cls, opened);
            }
            if (n.phase() == Phase.NONE) {
                return camera ? new Need(Phase.NEEDS, cls, opened) : n;
            }
            // NEEDS: never released; the dearer class wins (a building that also hangs a picture)
            return camera && richness(cls) > richness(n.cls()) ? new Need(Phase.NEEDS, cls, opened) : n;
        });
    }

    /** Everything recorded now, for a plug-in that plans its photographs ({@link WishCamera}). */
    public Map<UUID, Need> all() {
        return Map.copyOf(needs);
    }

    /** Forget every wish not in {@code live}: one that ended by a path that never called {@link #close}. */
    public void keepOnly(Collection<UUID> live) {
        Set<UUID> l = live == null ? Set.of() : new HashSet<>(live);
        needs.keySet().removeIf(id -> !l.contains(id));
        reused.keySet().removeIf(id -> !l.contains(id));
        authored.removeIf(id -> !l.contains(id));
    }

    /** How much there is to see in a class: 0 for nothing (an item, no subject), and the richer class wins. */
    static int richness(String cls) {
        if (cls == null) {
            return 0;
        }
        return switch (cls) {
            case "building", "event" -> 4;
            case "creature" -> 3;
            case "picture", "photo" -> 1;     // photo: an undeclared wish that asked to be photographed
            default -> 0;                     // "item", "none"
        };
    }

    /** {@code plan_wish}'s kind → a camera class. Unknown or blank words are "none" ({@link WishAim.Kind#OTHER}). */
    public static String classOfPlan(String kind) {
        return switch (WishAim.Kind.parse(kind)) {
            case CREATURE -> "creature";
            case BUILDING -> "building";
            case PICTURE -> "picture";
            case EVENT -> "event";
            case ITEM -> "item";
            case OTHER -> "none";
        };
    }

    /** {@code MadeKind} → a camera class, or "" for what says nothing about the camera (a datapack). */
    public static String classOfMade(String madeKind) {
        if (madeKind == null) {
            return "";
        }
        return switch (madeKind.strip().toLowerCase(Locale.ROOT)) {
            case "creature", "mob" -> "creature";
            case "build" -> "building";
            case "painting" -> "picture";
            case "event" -> "event";
            case "item" -> "item";
            default -> "";
        };
    }
}
