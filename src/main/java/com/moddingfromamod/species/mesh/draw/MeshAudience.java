package com.moddingfromamod.species.mesh.draw;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * WHICH FORM of a mesh creature (docs/MESH_CREATURES.md) each player is shown (J3 at join, J4 for new wishes, per player).
 *
 * <p>A player's resource pack, pushed at join, carries the J3 models of every mesh that exists then; such a mesh is drawn
 * for them as J3 (real triangles, the cheapest to draw). A mesh made after they joined is not in their pack, and they are
 * shown it as J4 (map pixels, no reload) until their next join. The same creature can be J3 for one player and J4 for
 * another: J3's part displays carry the tag {@code j3m:<mesh>} and J4's item frames {@code j4m:<mesh>}, and the server's
 * broadcast hook ({@code UnsentDisplayMixin}) sends each only to its audience; J4's map packets are filtered here too.
 * A second creature of a species is the same mesh, so a player whose pack has it sees it as J3 at once.
 *
 * <p>{@code -Dmoddingfromamod.j3players=NameA,NameB} (the test's switch): only those players have J3 packs; everyone else
 * is shown J4. Unset: every player is taken to hold the meshes that existed when they joined.
 */
@EventBusSubscriber
public final class MeshAudience {
    private static final String FORCED = System.getProperty("moddingfromamod.j3players", "");
    private static final Map<UUID, Set<String>> PACKS = new HashMap<>();
    /** The published mesh pack: url, sha1, and the meshes it carries (A2: pushed to every player at join). */
    private static volatile String[] pack;
    private static volatile Set<String> packMeshes = Set.of();

    /**
     * One server pack the server pushes at join: its own UUID (stable per bundle, so a client keeps a full bundle cached
     * and replaces an open one when it grows), url and sha1, and the meshes it carries (none for the shader pack).
     */
    public record Push(UUID id, String url, String sha1, Set<String> meshes, java.nio.file.Path dir) {
        public Push {
            meshes = Set.copyOf(meshes);
        }

        public Push(UUID id, String url, String sha1, Set<String> meshes) {
            this(id, url, sha1, meshes, null);
        }
    }

    /** The store's packs (species/mesh/MeshLive): the constant shader pack first, then each bundle. Empty: none. */
    private static volatile List<Push> pushes = List.of();
    private static final Map<UUID, Set<String>> TEST_HELD = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Publish the store's join packs (docs/MESH_CREATURES.md, A2 and "Join": stable bundles). Replaces what a player
     * is sent at their NEXT join; nobody online is pushed anything (no reload mid-session).
     */
    public static void publishBundles(List<Push> all) {
        pushes = List.copyOf(all);
        Set<String> m = new java.util.TreeSet<>();
        all.forEach(p -> m.addAll(p.meshes()));
        MeshFollow.note("mesh packs: " + all.size() + " carrying " + m);
    }

    /** What is pushed at join now (a test and the log). */
    public static List<Push> pushes() {
        return pushes;
    }

    /** Test seam: this player holds exactly {@code meshes} (as if their join packs carried them). Null: forget them. */
    public static void holdForTest(ServerPlayer p, Set<String> meshes) {
        if (meshes == null) {
            TEST_HELD.remove(p.getUUID());
        } else {
            TEST_HELD.put(p.getUUID(), Set.copyOf(meshes));
        }
    }

    /**
     * Dev catalogues (docs/MESH_CREATURES.md): publish the server's MESH PACK, a second server pack beside the core's item pack (its
     * own UUID, so the two stack): the J3 models of every mesh in the catalogue and the J3/J4 shaders in every client
     * dialect. The folder is {@code meshpack/} beside the catalogue (a dev catalogue's; a server's store
     * publishes through {@code MeshLive}). Served by the core's pack host, keyed by content.
     */
    public static void publish(net.minecraft.server.MinecraftServer server, java.nio.file.Path catalogueDir) {
        java.nio.file.Path dir = catalogueDir.resolve("meshpack");
        if (!java.nio.file.Files.isDirectory(dir)) {
            MeshFollow.note("mesh pack: none at " + dir);
            return;
        }
        try {
            String url = com.moddingfromamod.vanilla.PackHost.publish(dir,
                    com.moddingfromamod.vanilla.PackHostConfig.advertiseHost(server));
            pack = new String[]{url, com.moddingfromamod.vanilla.PackHost.sha1Of(url)};
            packMeshes = MeshFollow.catalogueIds();
            MeshFollow.note("mesh pack: " + url + " carries " + packMeshes);
        } catch (Exception e) {
            MeshFollow.note("mesh pack: publish failed " + e);
        }
    }

    private MeshAudience() {
    }

    /** The meshes this player's join pack carries. */
    public static Set<String> packOf(ServerPlayer p) {
        return PACKS.getOrDefault(p.getUUID(), Set.of());
    }

    /** True if this player is shown mesh {@code id} as J3 (its model is in their pack). */
    public static boolean j3(ServerPlayer p, String id) {
        // the rules are MeshForms' (Gate A); a dev client or a film with no mesh pack pushed: J4 if it is on, else J3
        return MeshForms.j3(com.moddingfromamod.net.PlayerClient.isBedrock(p), TEST_HELD.get(p.getUUID()),
                pack != null || !pushes.isEmpty(), !FORCED.isBlank(), J4MapFrames.ON && J4MapFrames.has(id),
                packOf(p), id);
    }

    /**
     * True if this player is shown mesh {@code id} as J4. A Bedrock player is shown neither form: Bedrock has no shaders
     * and drew J4's item frames as brown frames on the ground (2026-12-23); he gets a skin (BedrockCreatureSkins).
     */
    public static boolean j4(ServerPlayer p, String id) {
        return MeshForms.j4(com.moddingfromamod.net.PlayerClient.isBedrock(p), j3(p, id));
    }

    @SubscribeEvent
    public static void onJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) {
            return;
        }
        String name = p.getGameProfile().getName();
        List<Push> now = pushes;
        String[] single = pack;
        if (!now.isEmpty() && integratedHost(p)) {
            // the player whose game this server runs in (single-player, a LAN host): his client is in this process, so
            // the packs are handed to it as local packs, by file. No HTTP, and no "this server needs a resource pack"
            // prompt on his own world (a prompt left open pauses the world and nothing is ever drawn).
            hostPacks(now);
        } else if (!now.isEmpty()) {
            // the store's packs: the shader pack and every bundle, each its own UUID; exactly their meshes are J3. Pushed
            // under the switch too: it chooses who is SHOWN J3, and a J4 player needs the shader pack as much as anyone
            // (found 2026-12-22: a forced-J4 client got no shaders and drew the raw map pixels)
            for (Push u : now) {
                p.connection.send(new net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket(
                        u.id(), u.url(), u.sha1(), com.moddingfromamod.vanilla.PackDelivery.REQUIRED,
                        java.util.Optional.empty()));
            }
        } else if (single != null) {
            // the mesh pack, pushed now: exactly the meshes it carries are J3 for this player until they rejoin
            p.connection.send(new net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket(
                    UUID.nameUUIDFromBytes(("moddy-mesh-pack " + single[1]).getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                    single[0], single[1], com.moddingfromamod.vanilla.PackDelivery.REQUIRED, java.util.Optional.empty()));
        }
        // the switch (-Dmoddingfromamod.j3players) shows only the named players J3: MeshForms.heldAtJoin
        Set<String> held = MeshForms.heldAtJoin(FORCED, name, now.stream().map(Push::meshes).toList(),
                single == null ? null : packMeshes, FORCED.isBlank() ? Set.of() : MeshFollow.catalogueIds());
        PACKS.put(p.getUUID(), held);
        MeshFollow.note("audience: " + name + " holds J3 for " + held);
    }

    /**
     * <b>An internal seam</b> (docs/EXTENDING.md): push this player, now, the published packs whose meshes he does not
     * hold. Joining is when a player gets packs, because taking one reloads his game's resources (a loading screen);
     * a client nobody is playing (a camera) can take that. The shader pack went to him at his join. He stays J4 for a
     * new mesh until {@link #holds} says his client has loaded it. Server thread.
     *
     * @param tried packs not to push: his client was sent them already and did not load them
     * @return what was pushed; empty when he holds every published mesh, or joined before the shader pack was there
     */
    public static List<Push> pushNow(ServerPlayer p, Set<UUID> tried) {
        if (!FORCED.isBlank() || !PACKS.containsKey(p.getUUID())) {
            return List.of();
        }
        Set<String> has = packOf(p);
        List<Push> now = pushes.stream().filter(u -> !tried.contains(u.id()) && !has.containsAll(u.meshes())).toList();
        for (Push u : now) {
            p.connection.send(new net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket(
                    u.id(), u.url(), u.sha1(), com.moddingfromamod.vanilla.PackDelivery.REQUIRED, java.util.Optional.empty()));
        }
        return now;
    }

    /** {@code p}'s client has loaded a pushed pack ({@link #pushNow}): he is shown its meshes as J3 from now on. */
    public static void holds(ServerPlayer p, Set<String> meshes) {
        Set<String> all = new HashSet<>(packOf(p));
        all.addAll(meshes);
        PACKS.put(p.getUUID(), Set.copyOf(all));
        MeshFollow.note("audience: " + p.getGameProfile().getName() + " now holds J3 for " + meshes);
    }

    /** Is this player the host of an integrated server (his game runs this server)? A LAN guest is not. */
    static boolean integratedHost(ServerPlayer p) {
        var server = p.getServer();
        return server != null && !server.isDedicatedServer() && server.isSingleplayerOwner(p.getGameProfile());
    }

    /** The packs as zips beside their folders, handed to the client in this process ({@code client/HostPacks}). */
    private static void hostPacks(List<Push> now) {
        List<java.util.Map.Entry<UUID, java.nio.file.Path>> zips = new java.util.ArrayList<>();
        for (Push u : now) {
            if (u.dir() == null) {
                continue;
            }
            try {
                java.nio.file.Path zip = u.dir().resolveSibling(u.dir().getFileName() + ".zip");
                java.nio.file.Files.write(zip, com.moddingfromamod.vanilla.PackHost.zipOf(u.dir()));
                zips.add(java.util.Map.entry(u.id(), zip));
            } catch (java.io.IOException e) {
                MeshFollow.note("host pack " + u.dir() + " not written: " + e);
            }
        }
        if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT) {
            com.moddingfromamod.species.mesh.client.HostPacks.push(zips);
            MeshFollow.note("host packs: " + zips.size() + " handed to this game's client");
        }
    }

    @SubscribeEvent
    public static void onLeave(PlayerEvent.PlayerLoggedOutEvent event) {
        PACKS.remove(event.getEntity().getUUID());
    }

    /**
     * A mesh creature's part displays (J3) and item frames (J4) are rebuilt from the creature whenever it is attached, so
     * one that comes back from a save is stale: it would stand frozen where the creature was (seen 2026-12-22, a second
     * two characters' meshes for the J3 player). Such an entity is dropped as it loads.
     */
    @SubscribeEvent
    public static void onLoad(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() && !event.getLevel().isClientSide()) {
            if (MeshForms.staleFromSave(event.getEntity().getTags())) {   // J3 displays, J4 frames, held items
                event.setCanceled(true);
            }
        }
    }

    /** Broadcast filter for the server hook: false if {@code tags} mark an entity this player must not be sent. */
    public static boolean allowed(ServerPlayer p, Set<String> tags) {
        MeshForms.Tagged t = MeshForms.tagged(tags);
        return t == null || (t.j3() ? j3(p, t.mesh()) : j4(p, t.mesh()));
    }
}
