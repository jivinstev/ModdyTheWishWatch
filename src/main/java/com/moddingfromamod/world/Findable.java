package com.moddingfromamod.world;

import net.minecraft.server.level.ServerPlayer;

/**
 * <b>"Moddy can't find me"</b> (#412): a player may turn off every way another player finds or reaches them through
 * Moddy: a visit (a {@code tp} to them from any path, {@code PlayerVisits}), {@code take_me_to}'s {@code player}, the
 * Builder's Players page and "take me to &lt;name&gt;", and the compass's player target. Anyone may turn it on for
 * themselves ({@code /moddy findme off}); it is kept with the player's data in THIS world, so it does not follow them to
 * another world. Someone who tries to reach a hidden player reads that Moddy can't find them, never that they hid.
 */
public final class Findable {

    private Findable() {
    }

    /** The flag in the player's persistent data (saved with the player, per world). */
    static final String KEY = "moddingfromamod_findme_off";

    /** Is this player hidden from other players' finding? */
    public static boolean hidden(ServerPlayer p) {
        return p != null && p.getPersistentData().getBooleanOr(KEY, false);
    }

    /** Turn the setting on (hidden) or off (findable). */
    public static void hide(ServerPlayer p, boolean hidden) {
        if (hidden) {
            p.getPersistentData().putBoolean(KEY, true);
        } else {
            p.getPersistentData().remove(KEY);
        }
    }

    /** What someone who tried to reach a hidden player reads: no word of the setting. */
    public static String cantFind(String name) {
        return "✨ Moddy can't find " + name + " right now.";
    }

    /** What the player reads when they turn it on or off, and when they ask. */
    public static String said(boolean hidden) {
        return hidden
                ? "✨ Moddy won't help anyone find you or come to you on this world. /moddy findme on turns it back."
                : "✨ Other players can find you and come to visit on this world. /moddy findme off stops that.";
    }
}
