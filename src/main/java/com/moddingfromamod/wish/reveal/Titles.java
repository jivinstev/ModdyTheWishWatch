package com.moddingfromamod.wish.reveal;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * <b>A wish's name as a title, the one rule for creatures and items</b>: every player within {@link #REACH} of where it
 * appears sees it, fitted by {@link CreatureTitle}, subtitle first. A vanilla title replaces whatever title is up, so a
 * player always gets his own wish's title, and someone else's only when no title of his own was sent in the last
 * {@link ItemGlint#OWN_TITLE_MS} ({@link ItemGlint#sends}). Plain text in title packets: a stock client draws it.
 */
final class Titles {

    private Titles() {
    }

    /** How far a title is seen. */
    static final double REACH = 48;

    /** When each player was last sent a title of his own wish's. */
    private static final Map<UUID, Long> OWN = new ConcurrentHashMap<>();

    /**
     * Send {@code lines} to everyone within {@link #REACH} of (x, y, z) who may see it now, in {@code rgb} (negative:
     * white). {@code owner} is whose wish it is (null: nobody's). Returns how many players were sent it.
     */
    static int send(ServerLevel level, double x, double y, double z, CreatureTitle.Lines lines, int rgb, UUID owner) {
        if (level == null || lines == null) {
            return 0;
        }
        long now = System.currentTimeMillis();
        int sent = 0;
        for (ServerPlayer pl : level.players()) {
            if (pl.distanceToSqr(x, y, z) > REACH * REACH) {
                continue;
            }
            boolean own = pl.getUUID().equals(owner);
            if (!ItemGlint.sends(own, now, OWN.getOrDefault(pl.getUUID(), -1L))) {
                continue;
            }
            if (own) {
                OWN.put(pl.getUUID(), now);
            }
            Fx.title(pl, lines.title(), lines.subtitle(), rgb);
            if (own) {
                LAST.put(pl.getUUID(), lines.title());
            }
            sent++;
        }
        return sent;
    }

    /** The last title of his own wish's sent to each player (tests). */
    private static final Map<UUID, String> LAST = new ConcurrentHashMap<>();

    /** The last title of his own wish's {@code player} was sent, or null (tests). */
    static String lastSent(UUID player) {
        return player == null ? null : LAST.get(player);
    }

    /** A player left: forget him. */
    static void forget(UUID player) {
        if (player != null) {
            OWN.remove(player);
            LAST.remove(player);
        }
    }

    /** World stop. */
    static void clear() {
        OWN.clear();
        LAST.clear();
    }
}
