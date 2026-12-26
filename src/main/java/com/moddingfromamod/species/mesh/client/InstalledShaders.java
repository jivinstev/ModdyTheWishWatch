package com.moddingfromamod.species.mesh.client;

import com.moddingfromamod.species.mesh.MeshShaderPack;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.IoSupplier;

/**
 * <b>The installed client's own vanilla shaders</b>, for the detailed creatures' shader pack (docs/MESH_CREATURES.md).
 * In single-player and on a LAN host the server runs inside the player's game, so the two shaders the pack adds to are
 * read from that game's built-in resources (never a resource pack, which could be ours from a last session): the very
 * shaders this client compiles, with no network. Client only: called behind a {@code Dist.CLIENT} check.
 */
public final class InstalledShaders {

    private InstalledShaders() {
    }

    /** This client's item and text shaders, as dialect {@code d} names them; null when any cannot be read. */
    public static MeshShaderPack.Vanilla read(MeshShaderPack.Dialect d) {
        try {
            return new MeshShaderPack.Vanilla(one(d.item() + ".vsh"), one(d.item() + ".fsh"), one(d.text() + ".vsh"),
                    one(d.text() + ".fsh"));
        } catch (IOException | RuntimeException ex) {
            return null;
        }
    }

    private static String one(String file) throws IOException {
        IoSupplier<InputStream> s = Minecraft.getInstance().getVanillaPackResources().getResource(
                PackType.CLIENT_RESOURCES, ResourceLocation.withDefaultNamespace("shaders/core/" + file));
        if (s == null) {
            throw new IOException("the game has no shaders/core/" + file);
        }
        try (InputStream in = s.get()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
