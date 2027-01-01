package com.moddingfromamod.world;

import java.util.UUID;
import net.minecraft.server.MinecraftServer;

/**
 * <b>Whose base never rests</b>: a world whose door is open may put a player's base (an island, a plot) away after they
 * have not been seen for a while. A server that wants to keep some players' bases, its members' for example, says so here;
 * a world module asks {@link #anyone} before it rests one, beside the server's own list and operators, which it keeps
 * anyway.
 *
 * <p><b>A documented extension point</b>: {@code docs/EXTENDING.md} → "BaseKeeper". With none registered, nothing changes.
 */
public interface BaseKeeper {

    /** Keep this player's base however long they are away? Asked for players who are offline; answer from memory. */
    boolean keeps(MinecraftServer server, UUID owner);

    /** Does any registered plug-in keep this player's base? */
    static boolean anyone(MinecraftServer server, UUID owner) {
        for (BaseKeeper k : com.moddingfromamod.plugin.Plugins.shared().all(BaseKeeper.class)) {
            if (k.keeps(server, owner)) {
                return true;
            }
        }
        return false;
    }
}
