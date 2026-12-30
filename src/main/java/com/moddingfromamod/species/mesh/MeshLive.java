package com.moddingfromamod.species.mesh;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.moddingfromamod.species.mesh.draw.MeshFollow;
import com.moddingfromamod.species.mesh.draw.J4MapFrames;
import com.moddingfromamod.species.mesh.draw.MeshAudience;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * <b>The mesh store, live on a server</b> (docs/MESH_CREATURES.md steps 5, 6 and 9): at start every stored mesh is
 * learned (MeshFollow attaches it BY SPECIES to any rig of that creature; J4MapFrames holds its maps) and the join packs are
 * published: the ONE constant shader pack and the stable bundles of the meshes this world uses ({@link MeshBundles},
 * {@link com.moddingfromamod.pack.BundlePolicy}). A mesh made while the server runs is learned at once and joins the
 * recent bundle, republished for the next joins; nobody online is pushed anything. A mesh worn by a creature is
 * recorded as used ({@link #used}), which keeps it in the join packs.
 *
 * <p>The shader pack is a folder the tools assemble (J3 and J4 shaders in every client dialect, base plus overlays
 * {@code v26_2}/{@code v26_3}): {@code -Dmoddingfromamod.meshShaders=DIR}, else {@code <world>/moddy-meshes/shaders/}.
 * Without it no mesh pack is pushed (a mesh drawn with Minecraft's own shaders is noise), and the log says so.
 */
@EventBusSubscriber
public final class MeshLive {

    private static final Logger LOGGER = LoggerFactory.getLogger("moddy-meshes");
    private static volatile MeshStore store;

    private MeshLive() {
    }

    /** This server's store, {@code <world>/moddy-meshes/}. */
    public static MeshStore store(MinecraftServer server) {
        Path root = server.getWorldPath(LevelResource.ROOT).resolve(MeshStore.DIR).toAbsolutePath().normalize();
        MeshStore s = store;
        if (s == null || !s.root().equals(root)) {
            s = new MeshStore(root);
            store = s;
        }
        return s;
    }

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        MeshStore s = store(server);
        if (MeshJob.enabled()) {
            int gone = MeshJob.sweep(MeshMaker.jobsDir(s), MeshMaker.sessionsDir(),
                    System.currentTimeMillis());
            if (gone > 0) {
                LOGGER.info("removed {} old detailed-creature job files", gone);
            }
        }
        int n = 0;
        for (MeshStore.Entry e : s.entries()) {
            try {
                learn(s, e);
                n++;
            } catch (Exception ex) {
                LOGGER.warn("mesh {} ({}) could not be read: {}", e.mesh(), e.species(), ex.toString());
            }
        }
        if (n > 0) {
            LOGGER.info("{} detailed-creature meshes learned from {}", n, s.root());
        }
        if (n == 0 && !MeshJob.enabled()) {
            return;                                  // detailed creatures are off here: no pack to push
        }
        // the shader pack, from the FIRST boot and before any creature exists, so a player who joins sees the next
        // detailed creature in 3D (a pack is pushed only at join). Built in milliseconds from the installed client's
        // own shaders; a dedicated server fetches its clients' shaders once (off the server thread) and caches them.
        if (System.getProperty("moddingfromamod.meshShaders", "").isBlank() && !vanillaCached(server)) {
            Thread t = new Thread(() -> {
                ensureShaders(server, true);
                server.execute(() -> publish(server));
            }, "moddy-mesh-shaders");
            t.setDaemon(true);
            t.start();
        } else {
            ensureShaders(server, false);
            publish(server);
        }
    }

    /** Learn one stored mesh: its J4 maps and its J3 attachment by species. Server thread. */
    static void learn(MeshStore s, MeshStore.Entry e) throws IOException {
        Path d = s.dir(e.mesh());
        J4MapFrames.load(e.mesh(), d.resolve("j4.json"));
        MeshFollow.learn(e.mesh(), e.species(), json(d.resolve("skeleton.json")), json(d.resolve("info.json")));
        for (Learned l : LEARNED) {
            try {
                l.learned(e.mesh(), d.resolve("info.json"), d.resolve("j3").resolve("assets").resolve("j3"));
            } catch (RuntimeException ex) {
                LOGGER.warn("mesh {}: a listener failed: {}", e.mesh(), ex.toString());
            }
        }
    }

    /**
     * A mesh just stored (by the maker, off the server thread): learned and the packs republished on the server
     * thread, waited for (at most 10 s) so a rig spawned from the answer finds it.
     */
    static void added(MinecraftServer server, MeshStore.Entry e) {
        MeshStore s = store(server);
        var done = server.submit(() -> {
            try {
                learn(s, e);
            } catch (IOException ex) {
                LOGGER.warn("mesh {} stored but not learned: {}", e.mesh(), ex.toString());
            }
            publish(server);
        });
        try {
            done.get(10, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception ex) {
            LOGGER.warn("mesh {}: learning it took too long ({}); it attaches from the next start", e.mesh(), ex);
        }
    }

    /** Where the shader pack is (or will be built): {@code -Dmoddingfromamod.meshShaders}, else the store's. */
    static Path shaderDir(MeshStore s) {
        String p = System.getProperty("moddingfromamod.meshShaders", "");
        return p.isBlank() ? s.shaders() : Path.of(p);
    }

    /** The shader pack folder, if there is one. */
    static Path shaders(MeshStore s) {
        Path d = shaderDir(s);
        return Files.isRegularFile(d.resolve("pack.mcmeta")) ? d : null;
    }

    private static volatile Path built;

    /**
     * <b>An internal seam</b> (docs/EXTENDING.md): told of each stored mesh as it is learned, on the server thread,
     * with its {@code info.json} and its J3 texture folder ({@code assets/j3}). A server that draws detailed creatures
     * for another kind of client registers one (at plug-in registration); the public mod has none.
     */
    @FunctionalInterface
    public interface Learned {
        void learned(String mesh, Path info, Path j3);
    }

    private static final List<Learned> LEARNED = new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Add a {@link Learned} listener. */
    public static void onLearned(Learned l) {
        LEARNED.add(l);
    }

    /**
     * Where a dedicated server caches each client version's vanilla shaders: once per MACHINE
     * ({@code ~/.cache/moddy/vanilla-core/<version>/}, or {@code -Dmoddingfromamod.meshVanillaCore}), so a new or reset
     * world never fetches them again.
     */
    static Path vanillaDir() {
        String p = System.getProperty("moddingfromamod.meshVanillaCore", "");
        return p.isBlank() ? Path.of(System.getProperty("user.home"), ".cache", "moddy", "vanilla-core") : Path.of(p);
    }

    /**
     * The client versions whose shaders come from Mojang (fetched once, cached): a dedicated server's own version and
     * the newer clients it may serve through a version proxy; none on a player's own game, whose installed client
     * is read instead. {@code -Dmoddingfromamod.meshClients=26.2,26.3} names them.
     */
    static List<MeshShaderPack.Dialect> fetched(MinecraftServer server) {
        String p = System.getProperty("moddingfromamod.meshClients", "").strip();
        List<MeshShaderPack.Dialect> out = new ArrayList<>();
        if (!p.isEmpty()) {
            for (String v : p.split(",")) {
                MeshShaderPack.Dialect d = MeshShaderPack.dialect(v.strip());
                if (d != null && !out.contains(d)) {
                    out.add(d);
                }
            }
            return out;
        }
        if (!server.isDedicatedServer()) {
            return out;
        }
        MeshShaderPack.Dialect own = MeshShaderPack.dialect(net.minecraft.SharedConstants.getCurrentVersion().name());
        if (own != null) {
            out.add(own);
        }
        for (MeshShaderPack.Dialect d : MeshShaderPack.NEWER) {
            if (!out.contains(d)) {
                out.add(d);
            }
        }
        return out;
    }

    static boolean vanillaCached(MinecraftServer server) {
        for (MeshShaderPack.Dialect d : fetched(server)) {
            try {
                if (MeshShaderPack.Vanilla.read(vanillaDir().resolve(d.version())) == null) {
                    return false;
                }
            } catch (IOException ex) {
                return false;
            }
        }
        return true;
    }

    /**
     * Each dialect's vanilla shaders: the installed client's own (single-player, a LAN host: the server is inside the
     * player's game), then any cached or fetched from Mojang ({@link #fetched}; fetching needs the network, so only
     * off the server thread).
     */
    static java.util.Map<String, MeshShaderPack.Vanilla> vanilla(MinecraftServer server, boolean mayFetch) {
        java.util.Map<String, MeshShaderPack.Vanilla> found = new java.util.LinkedHashMap<>();
        if (!server.isDedicatedServer()
                && net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT) {
            MeshShaderPack.Dialect own = MeshShaderPack.dialect(net.minecraft.SharedConstants.getCurrentVersion().name());
            MeshShaderPack.Vanilla v = own == null ? null
                    : com.moddingfromamod.species.mesh.client.InstalledShaders.read(own);
            if (v != null) {
                found.put(own.version(), v);
            } else {
                LOGGER.error("the installed client's {} shaders could not be read: detailed creatures draw as flat maps",
                        own == null ? "(unknown version)" : own.version());
            }
        }
        for (MeshShaderPack.Dialect d : fetched(server)) {
            if (found.containsKey(d.version())) {
                continue;
            }
            try {
                if (mayFetch) {
                    MeshShaderPack.fetch(vanillaDir(), d);
                }
                MeshShaderPack.Vanilla v = MeshShaderPack.Vanilla.read(vanillaDir().resolve(d.version()));
                if (v != null) {
                    found.put(d.version(), v);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                LOGGER.error("the {} client's shader fetch was interrupted", d.version());
            } catch (Exception ex) {
                LOGGER.error("the {} client's shaders could not be fetched from Mojang: {}", d.version(), ex.toString());
            }
        }
        return found;
    }

    /**
     * Build the shader pack ({@link MeshShaderPack}) once per run: our sections from the jar, added to each client
     * version's own vanilla shaders ({@link #vanilla}). A client version it has no shaders for would draw a detailed
     * creature as a flat map, so on a dedicated server that is an ERROR in the log; a player's own game needs only its
     * own version. {@code -Dmoddingfromamod.meshShaders} names a ready pack instead, used as it is.
     */
    static synchronized boolean ensureShaders(MinecraftServer server, boolean mayFetch) {
        MeshStore s = store(server);
        if (!System.getProperty("moddingfromamod.meshShaders", "").isBlank()) {
            return shaders(s) != null;
        }
        Path out = shaderDir(s).toAbsolutePath();
        if (out.equals(built) && shaders(s) != null) {
            return true;
        }
        try {
            java.util.Map<String, MeshShaderPack.Vanilla> found = vanilla(server, mayFetch);
            MeshShaderPack.Built b = MeshShaderPack.build(out, found);
            built = out;
            List<String> wanted = new ArrayList<>();
            for (MeshShaderPack.Dialect d : fetched(server)) {
                wanted.add(d.version());
            }
            List<String> lacking = b.missing().stream().filter(v -> wanted.contains(v) || found.isEmpty()).toList();
            if (lacking.isEmpty()) {
                LOGGER.info("built the mesh shader pack at {} (clients {})", out, found.keySet());
            } else {
                LOGGER.error("built the mesh shader pack at {} WITHOUT {}: those clients draw a detailed creature as "
                        + "a flat map until a start can fetch their shaders", out, lacking);
            }
            return !found.isEmpty();
        } catch (Exception ex) {
            LOGGER.error("the mesh shader pack could not be built", ex);
            return false;
        }
    }

    private static volatile boolean published;

    /**
     * True once this run published the shader pack: a player who joins from now on can see a detailed creature. A
     * server that turned detailed creatures on after it started (the Magician turned on in a running world) has none
     * until its next start, and its maker says so rather than make a creature nobody can see in 3D.
     */
    public static boolean published() {
        return published;
    }

    /**
     * A creature in the world wears stored mesh {@code mesh} (MeshFollow, server thread): recorded as used today, and if
     * the join packs did not offer it, they are planned again for the next joins. A mesh the store does not hold (a
     * test's, a catalogue's) is not recorded.
     */
    public static void used(MinecraftServer server, String mesh) {
        if (server == null || mesh == null) {
            return;
        }
        MeshStore s = store(server);
        long today = MeshStore.today();
        if (today == lastUse.getOrDefault(mesh, -1L)) {
            return;                                  // once a day per mesh: no file read on every attach
        }
        lastUse.put(mesh, today);
        if (!s.meshes().contains(mesh)) {
            return;
        }
        try {
            if (s.use(mesh, today) == com.moddingfromamod.pack.BundlePolicy.Use.NEWLY_OFFERED && published) {
                server.execute(() -> publish(server));
            }
        } catch (IOException ex) {
            LOGGER.warn("mesh {}: its use was not recorded: {}", mesh, ex.toString());
        }
    }

    private static final java.util.Map<String, Long> lastUse = new java.util.concurrent.ConcurrentHashMap<>();

    /** Build the bundles from the store and publish them with the shader pack, for the next joins. */
    static void publish(MinecraftServer server) {
        MeshStore s = store(server);
        Path shaders = shaders(s);
        if (shaders == null) {
            LOGGER.warn("no mesh shader pack (-Dmoddingfromamod.meshShaders or {}): detailed creatures' packs are "
                    + "not pushed", s.shaders());
            return;
        }
        try {
            String host = com.moddingfromamod.vanilla.PackHostConfig.advertiseHost(server);
            List<MeshAudience.Push> all = new ArrayList<>();
            String url = com.moddingfromamod.vanilla.PackHost.publish(shaders, host);
            all.add(new MeshAudience.Push(uuid("moddy-mesh-shaders"), url,
                    com.moddingfromamod.vanilla.PackHost.sha1Of(url), java.util.Set.of(), shaders));
            // the plan may open up a mostly unused closed bundle only while nobody is on (at start, or a quiet server)
            boolean compact = server.getPlayerCount() == 0;
            MeshStore.Bundles bundles = s.buildBundles(MeshBundles.rules(), MeshStore.today(), compact);
            for (MeshStore.BuiltBundle b : bundles.bundles()) {
                String u = com.moddingfromamod.vanilla.PackHost.publish(b.dir(), host);
                // the UUID is the bundle's CONTENT name: a returning client keeps every bundle it already holds
                all.add(new MeshAudience.Push(uuid("moddy-mesh-bundle " + b.bundle().key()), u,
                        com.moddingfromamod.vanilla.PackHost.sha1Of(u), new java.util.HashSet<>(b.bundle().ids()),
                        b.dir()));
            }
            MeshAudience.publishBundles(all);
            long closed = bundles.bundles().stream().filter(b -> b.bundle().closed()).count();
            LOGGER.info("mesh join packs: {} of {} stored meshes offered (used in this world within {} days) in {} closed "
                    + "+ {} recent bundle(s){}{}", bundles.offered(), bundles.stored(), MeshBundles.rules().windowDays(),
                    closed, bundles.bundles().size() - closed, compact ? ", nobody on" : "",
                    bundles.removed() > 0 ? ", " + bundles.removed() + " old bundle folder(s) removed" : "");
            published = true;
        } catch (Exception ex) {
            LOGGER.warn("mesh packs: publish failed", ex);
        }
    }

    static UUID uuid(String name) {
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * The map colours J4's encoder needs ({@code j4pack.py}, {@code MAPCOLOR_JSON}), read from the running game:
     * {@code {"base": {"<id>": <rgb>, ...}}} for every map colour. Written beside the store, once.
     */
    /** Every map colour of the running game, id -> RGB ({@link MeshPacks} codes J4 values with them). */
    static java.util.Map<Integer, Integer> mapColours() {
        java.util.Map<Integer, Integer> m = new java.util.TreeMap<>();
        for (int i = 0; i < 64; i++) {
            MapColor c = MapColor.byId(i);
            if (c != null && c.id == i) {
                m.put(i, c.col);
            }
        }
        return m;
    }

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }
}
