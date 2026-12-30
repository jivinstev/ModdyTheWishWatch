package com.moddingfromamod.species.mesh.client;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;

/**
 * <b>The detailed creatures' packs, handed to the host's own client</b> (docs/MESH_CREATURES.md). In single-player and
 * on a LAN host the server runs inside the player's game, so its shader pack and mesh bundles reach that client as
 * LOCAL packs, by file, the way a world's own resource pack does: no HTTP, and no "this server needs a resource pack"
 * prompt on his own world. They are applied with the world's other packs as he joins. Client only: called behind a
 * {@code Dist.CLIENT} check.
 */
public final class HostPacks {

    private HostPacks() {
    }

    /** Push each pack (its id, its zip) to this game's client, on the client's thread. */
    public static void push(List<Map.Entry<UUID, Path>> packs) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            // his own world, and packs his own game wrote: taken as a world's own pack is, with no prompt (a prompt left
            // open pauses the world)
            mc.getDownloadedPackSource().allowServerPacks();
            for (Map.Entry<UUID, Path> p : packs) {
                mc.getDownloadedPackSource().pushLocalPack(p.getKey(), p.getValue());
            }
        });
    }
}
