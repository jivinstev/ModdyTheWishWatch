package com.moddingfromamod.wish;

import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * <b>A server's own policy on who may use the Magician</b> (the tier that calls an AI model). A server that runs an age
 * policy, a membership or a grown-up's say-so answers it here, and the core holds every wish to the answer: the wish box,
 * {@code /wish}, the Apprentice's hand-off, detailed creatures, and a wish going back in line.
 *
 * <p><b>A documented extension point</b>: {@code docs/EXTENDING.md} → "MagicianPolicy". With none registered the core
 * decides as it always has: everybody, or the world's own list where its door is open ({@link CrafterService#role}).
 * The safety layer is the same whatever a policy answers.
 */
public interface MagicianPolicy {

    /** What a policy says about one player. */
    enum Access {
        /** This player's wishes may go to the Magician. */
        ALLOWED,
        /** They may not (not yet, or not at all): the Apprentice answers, and no model is called for them. */
        NOT_ALLOWED,
        /** This policy does not cover this player or this world: the core decides. */
        NO_OPINION
    }

    /**
     * May this player's wishes go to the Magician? Asked many times a second and for players who are offline, so it
     * answers from memory and is safe on any thread. A changed answer takes effect at the next wish; call
     * {@link CrafterService#accessChanged} to bring the watch and the pause menu in step at once.
     */
    Access access(MinecraftServer server, UUID player);

    /**
     * The player opened their wish watch. Return true when the policy opened a screen of its own instead (a question
     * to answer first); the watch then stays shut, and the policy opens it with {@link WatchHome#open} when it is done.
     */
    default boolean opensBeforeWatch(ServerPlayer player) {
        return false;
    }

    /**
     * A player this policy does not allow submitted {@code words} with a choice that may use AI. Return true when the
     * policy took the words over (it asked something, or refused); it sends them on with {@link WishCompose#submitAs}.
     * Return false and the Apprentice answers them now.
     */
    default boolean choseAi(ServerPlayer player, WishMagic chosen, String words) {
        return false;
    }

    // ── what the core asks ───────────────────────────────────────────────────────────────────────

    /** The first registered policy's opinion on this player, or {@link Access#NO_OPINION}. */
    static Access of(MinecraftServer server, UUID player) {
        for (MagicianPolicy m : com.moddingfromamod.plugin.Plugins.shared().all(MagicianPolicy.class)) {
            Access a = m.access(server, player);
            if (a != null && a != Access.NO_OPINION) {
                return a;
            }
        }
        return Access.NO_OPINION;
    }

    /** Does a policy say who may use the Magician here, for this player? */
    static boolean covers(ServerPlayer p) {
        return p != null && p.getServer() != null && of(p.getServer(), p.getUUID()) != Access.NO_OPINION;
    }

    /** Did a policy open a screen of its own in the watch's place? */
    static boolean beforeWatch(ServerPlayer p) {
        for (MagicianPolicy m : com.moddingfromamod.plugin.Plugins.shared().all(MagicianPolicy.class)) {
            if (m.opensBeforeWatch(p)) {
                return true;
            }
        }
        return false;
    }

    /** Did a policy take over the words of a player it does not allow? */
    static boolean tookOver(ServerPlayer p, WishMagic chosen, String words) {
        for (MagicianPolicy m : com.moddingfromamod.plugin.Plugins.shared().all(MagicianPolicy.class)) {
            if (m.access(p.getServer(), p.getUUID()) == Access.NOT_ALLOWED && m.choseAi(p, chosen, words)) {
                return true;
            }
        }
        return false;
    }
}
