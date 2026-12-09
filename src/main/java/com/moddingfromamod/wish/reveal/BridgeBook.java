package com.moddingfromamod.wish.reveal;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * <b>Which pillars a bridge of light joins, tick by tick</b>. Pure: no Minecraft.
 *
 * <p>Built as theatre with fixed triggers (the owner's decision of 2026-12-09, a real mechanic is a later decision):
 * two DIFFERENT wishers' pillars standing at the same time, in one world, within {@link PillarLook#BRIDGE_RANGE}
 * blocks of each other (horizontally), are joined top to top. Each wish still lands on its own.
 *
 * <p><b>A bridge belongs to the two wishers, not to two wishes</b>, so it survives one side committing and re-forming:
 * in the climax the Apprentice's pillar commits and a new one rises beside the Magician's long one. An end whose
 * pillar was taken by a reveal ({@link #committed}) holds where it was for {@link PillarLook#BRIDGE_GRACE} ticks; a
 * new pillar of the same wisher in range in that time takes the end over (the bridge "re-forms"). An end whose pillar
 * simply went (a stop, a cancel, the wisher left) goes at once, and so does its bridge. At most
 * {@link PillarLook#MAX_BRIDGES} stand in a world, nearest pairs first.
 */
final class BridgeBook {

    /** One pillar's top: whose, which wish, where, and its colour. */
    record Top(UUID owner, UUID wish, String world, double x, double y, double z, int rgb) {
    }

    /** One bridge: its two ends (owner {@code a} sorts before {@code b}), when it formed and when each end was lost. */
    static final class Bridge {
        final String key;
        final UUID a, b;
        Top endA, endB;
        final long born;
        long lostA = -1, lostB = -1;

        Bridge(String key, Top endA, Top endB, long born) {
            this.key = key;
            this.a = endA.owner();
            this.b = endB.owner();
            this.endA = endA;
            this.endB = endB;
            this.born = born;
        }

        boolean holding() {
            return lostA >= 0 || lostB >= 0;
        }
    }

    /** What one update changed. */
    record Change(List<Bridge> formed, List<Bridge> moved, List<String> gone) {
    }

    private final Map<String, Bridge> bridges = new LinkedHashMap<>();
    private final Map<UUID, Long> committedAt = new HashMap<>();
    private long now;

    static String key(UUID a, UUID b) {
        return a.compareTo(b) <= 0 ? a + "|" + b : b + "|" + a;
    }

    /** {@code owner}'s pillar was just taken by a reveal: its bridge end may hold while it re-forms. */
    void committed(UUID owner) {
        if (owner != null) {
            committedAt.put(owner, now);
        }
    }

    /** {@code owner} is gone (left, changed worlds): every bridge of theirs goes. */
    List<String> dropOwner(UUID owner) {
        List<String> gone = new ArrayList<>();
        bridges.values().removeIf(br -> {
            if (br.a.equals(owner) || br.b.equals(owner)) {
                gone.add(br.key);
                return true;
            }
            return false;
        });
        committedAt.remove(owner);
        return gone;
    }

    void clear() {
        bridges.clear();
        committedAt.clear();
    }

    Map<String, Bridge> bridges() {
        return bridges;
    }

    private static double flat(Top p, Top q) {
        double dx = p.x() - q.x(), dz = p.z() - q.z();
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static boolean near(Top p, Top q) {
        return p.world().equals(q.world()) && flat(p, q) <= PillarLook.BRIDGE_RANGE;
    }

    /** The newest top of {@code owner} near {@code other}, or null. */
    private static Top topOf(UUID owner, Top other, List<Top> tops) {
        Top best = null;
        for (Top t : tops) {
            if (t.owner().equals(owner) && near(t, other) && (best == null || flat(t, other) < flat(best, other))) {
                best = t;
            }
        }
        return best;
    }

    private boolean mayHold(UUID owner, long lostAt) {
        Long c = committedAt.get(owner);
        return c != null && lostAt >= 0 && c >= lostAt - 2 && now - lostAt <= PillarLook.BRIDGE_GRACE;
    }

    /** One pass at tick {@code tick} with the pillars standing now (only those whose wisher is here). */
    Change update(List<Top> tops, long tick) {
        now = tick;
        List<Bridge> formed = new ArrayList<>();
        List<Bridge> moved = new ArrayList<>();
        List<String> gone = new ArrayList<>();
        // 1. the bridges that stand: follow, hold, or go
        for (var it = bridges.values().iterator(); it.hasNext(); ) {
            Bridge br = it.next();
            Top na = topOf(br.a, br.endB, tops);
            Top nb = topOf(br.b, br.endA, tops);
            boolean changed = false;
            if (na != null) {
                changed |= !na.equals(br.endA);
                br.endA = na;
                br.lostA = -1;
            } else if (br.lostA < 0) {
                br.lostA = now;
            }
            if (nb != null) {
                changed |= !nb.equals(br.endB);
                br.endB = nb;
                br.lostB = -1;
            } else if (br.lostB < 0) {
                br.lostB = now;
            }
            boolean keepA = na != null || mayHold(br.a, br.lostA);
            boolean keepB = nb != null || mayHold(br.b, br.lostB);
            if ((na == null && nb == null) || !keepA || !keepB) {
                it.remove();
                gone.add(br.key);
            } else if (changed) {
                moved.add(br);
            }
        }
        // 2. new pairs, nearest first, up to the cap
        List<Top[]> pairs = new ArrayList<>();
        for (int i = 0; i < tops.size(); i++) {
            for (int j = i + 1; j < tops.size(); j++) {
                Top p = tops.get(i), q = tops.get(j);
                if (!p.owner().equals(q.owner()) && near(p, q) && !bridges.containsKey(key(p.owner(), q.owner()))) {
                    pairs.add(new Top[]{p, q});
                }
            }
        }
        pairs.sort((u, v) -> Double.compare(flat(u[0], u[1]), flat(v[0], v[1])));
        for (Top[] pq : pairs) {
            if (bridges.size() >= PillarLook.MAX_BRIDGES) {
                break;
            }
            String k = key(pq[0].owner(), pq[1].owner());
            if (bridges.containsKey(k)) {
                continue;
            }
            Top first = pq[0].owner().compareTo(pq[1].owner()) <= 0 ? pq[0] : pq[1];
            Top second = first == pq[0] ? pq[1] : pq[0];
            Bridge br = new Bridge(k, first, second, now);
            bridges.put(k, br);
            formed.add(br);
        }
        return new Change(formed, moved, gone);
    }
}
