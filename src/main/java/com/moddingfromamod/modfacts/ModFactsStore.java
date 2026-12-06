package com.moddingfromamod.modfacts;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.runtime.RuntimeConfig;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforgespi.language.IModFileInfo;

/**
 * The facts of every installed mod, built once per server start: the jar half cached on disk per jar checksum (an
 * unchanged jar is never read again), the live half (mobs' real strength, the command tree) read from the running game.
 * No model, no network, no decompiler. Read by the Magician's {@code mod_facts} and {@code find_content}, and available
 * to the Builder and Apprentice (local data only).
 */
public final class ModFactsStore {

    /** Bump when {@link JarFacts}' shape changes: a cached file from another version is never read. */
    static final int SCHEMA = 1;
    /** Mods that never describe content of their own here. */
    static final Set<String> SKIP = Set.of("minecraft", "neoforge", ModdingFromAModMod.MODID);
    private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private static final Map<String, ModFacts> FACTS = new ConcurrentHashMap<>();
    private static volatile boolean ready;

    private ModFactsStore() {
    }

    private static volatile Set<String> known = Set.of();
    private static volatile Map<String, List<String>> byNamespace = Map.of();

    /** Every id the game knows (items, blocks, entities, structures, biomes, dimensions), for {@link IdRespell}. */
    public static Set<String> knownIds() {
        return known;
    }

    /** The same ids by namespace. */
    public static Map<String, List<String>> idsByNamespace() {
        return byNamespace;
    }

    /** Built yet? Before the first server start, and while it builds, every answer is "not yet". */
    public static boolean ready() {
        return ready;
    }

    /** One mod's facts, or null. */
    public static ModFacts get(String modId) {
        return FACTS.get(modId);
    }

    /** Every mod with facts, by id. */
    public static Map<String, ModFacts> all() {
        return Collections.unmodifiableMap(new TreeMap<>(FACTS));
    }

    /** The installed mods that add something a wish can use, one line each (libraries left out). */
    public static String overview(Map<String, ModFacts> all) {
        StringBuilder sb = new StringBuilder();
        for (ModFacts f : all.values()) {
            if (hasContent(f)) {
                sb.append("  ").append(f.oneLine()).append('\n');
            }
        }
        return sb.length() == 0 ? "No installed mod adds mobs, items, structures or commands."
                : "Installed mods that add content (call mod_facts with one for its ids, commands and story):\n" + sb;
    }

    /** A library (no mobs, items, commands, structures or dimensions of its own) adds nothing to wish for. */
    public static boolean hasContent(ModFacts f) {
        return f.mobs().stream().anyMatch(ModFacts.Mob::living) || !f.jar().items().isEmpty() || !f.commands().isEmpty()
                || !f.jar().structures().isEmpty() || !f.jar().dimensions().isEmpty();
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        try {
            build(event.getServer());
        } catch (RuntimeException e) {
            LOG.warn("mod facts: could not build ({})", e.toString());
        }
    }

    /** Read every installed mod. On the server thread: the live half needs the registries and the command tree. */
    public static void build(MinecraftServer server) {
        long t0 = System.nanoTime();
        knownIds(server);
        Map<String, String> owner = classOwners();
        Map<String, List<ModFacts.Command>> commands = commands(server, owner);
        Map<String, List<ModFacts.Mob>> mobs = mobs();
        Map<String, List<String>> placed = structureWhere(server);
        where = placed;
        int cached = 0;
        int read = 0;
        for (IModFileInfo file : ModList.get().getModFiles()) {
            for (var info : file.getMods()) {
                String id = info.getModId();
                if (SKIP.contains(id)) {
                    continue;
                }
                JarFacts jar;
                try {
                    Path path = file.getFile().getFilePath();
                    String sum = checksum(path);
                    Path cache = sum == null ? null : cacheDir().resolve(id + "-" + sum + ".json");
                    if (cache != null && Files.isRegularFile(cache)) {
                        jar = GSON.fromJson(Files.readString(cache), JarFacts.class);
                        cached++;
                    } else {
                        jar = readJar(path, id);
                        read++;
                        if (cache != null && jar != null) {
                            Files.createDirectories(cache.getParent());
                            Path tmp = cache.resolveSibling(cache.getFileName() + ".tmp");
                            Files.writeString(tmp, GSON.toJson(jar), StandardCharsets.UTF_8);
                            Files.move(tmp, cache, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        }
                    }
                } catch (IOException | RuntimeException e) {
                    LOG.warn("mod facts: {} unreadable ({})", id, e.toString());
                    continue;
                }
                if (jar == null) {
                    continue;
                }
                List<ModFacts.Mob> m = new ArrayList<>();
                for (String ns : jar.namespaces()) {
                    m.addAll(mobs.getOrDefault(ns, List.of()));
                }
                Map<String, List<String>> w = new HashMap<>();
                for (String st : jar.structures()) {
                    if (known.contains(st)) {      // a structure this world's registry has: answered, maybe "nowhere"
                        w.put(st, placed.getOrDefault(st, List.of()));
                    }
                }
                FACTS.put(id, new ModFacts(jar, List.copyOf(m), List.copyOf(commands.getOrDefault(id, List.of())),
                        Map.copyOf(w)));
            }
        }
        ready = true;
        // dev only: -Dmoddingfromamod.modFactsDump=<dir> writes each mod's rendered facts (the spike harness reads them)
        String dump = System.getProperty(ModdingFromAModMod.MODID + ".modFactsDump");
        if (dump != null && !dump.isBlank()) {
            try {
                Path dir = Path.of(dump);
                Files.createDirectories(dir);
                Files.writeString(dir.resolve("_overview.txt"), overview(FACTS), StandardCharsets.UTF_8);
                for (var e : FACTS.entrySet()) {
                    Files.writeString(dir.resolve(e.getKey() + ".txt"), e.getValue().render(200_000), StandardCharsets.UTF_8);
                }
            } catch (IOException e) {
                LOG.warn("mod facts: dump failed ({})", e.toString());
            }
        }
        LOG.info("mod facts: {} mods ({} read, {} cached) in {} ms", FACTS.size(), read, cached,
                (System.nanoTime() - t0) / 1_000_000);
    }

    private static volatile Map<String, List<String>> where = Map.of();

    /**
     * The dimensions whose world generation can place this structure (any mod's, or vanilla's), overworld first; empty
     * when none can; null before the server started or for an id the registry lacks.
     */
    public static List<String> whereOf(String structureId) {
        List<String> w = where.get(structureId);
        return w != null ? w : (ready && known.contains(structureId) ? List.of() : null);
    }

    /**
     * Each structure's dimensions, read the way the game decides it: a level's generator lists the structure sets it
     * can place (sets with a biome it has), and a structure in such a set counts only if one of its own biomes is
     * there too. Read once at server start, with the world's datapacks loaded.
     */
    static Map<String, List<String>> structureWhere(MinecraftServer server) {
        Map<String, java.util.TreeSet<String>> out = new HashMap<>();
        for (net.minecraft.server.level.ServerLevel level : server.getAllLevels()) {
            String dim = level.dimension().identifier().toString();
            var chunks = level.getChunkSource();
            var biomes = chunks.getGenerator().getBiomeSource().possibleBiomes();
            for (var set : chunks.getGeneratorState().possibleStructureSets()) {
                for (var entry : set.value().structures()) {
                    var structure = entry.structure();
                    if (structure.value().biomes().stream().anyMatch(biomes::contains)) {
                        structure.unwrapKey().ifPresent(k -> out.computeIfAbsent(k.identifier().toString(),
                                x -> new java.util.TreeSet<>(DIM_ORDER)).add(dim));
                    }
                }
            }
        }
        Map<String, List<String>> done = new HashMap<>();
        out.forEach((k, v) -> done.put(k, List.copyOf(v)));
        return Map.copyOf(done);
    }

    /** The Overworld, the Nether and the End first, then the rest by id. */
    static final java.util.Comparator<String> DIM_ORDER = java.util.Comparator.comparingInt((String d) -> {
        int i = List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end").indexOf(d);
        return i < 0 ? 3 : i;
    }).thenComparing(d -> d);

    private static void knownIds(MinecraftServer server) {
        Set<String> ids = new java.util.HashSet<>();
        BuiltInRegistries.ITEM.keySet().forEach(k -> ids.add(k.toString()));
        BuiltInRegistries.BLOCK.keySet().forEach(k -> ids.add(k.toString()));
        BuiltInRegistries.ENTITY_TYPE.keySet().forEach(k -> ids.add(k.toString()));
        var access = server.registryAccess();
        for (var key : List.of(net.minecraft.core.registries.Registries.STRUCTURE, net.minecraft.core.registries.Registries.BIOME)) {
            access.lookup(key).ifPresent(r -> r.listElementIds().forEach(e -> ids.add(e.identifier().toString())));
        }
        server.levelKeys().forEach(k -> ids.add(k.identifier().toString()));
        Map<String, List<String>> by = new HashMap<>();
        for (String id : ids) {
            by.computeIfAbsent(id.substring(0, id.indexOf(':')), k -> new ArrayList<>()).add(id);
        }
        known = Set.copyOf(ids);
        byNamespace = Map.copyOf(by);
    }

    static Path cacheDir() {
        return RuntimeConfig.home().resolve("mod-facts").resolve("v" + SCHEMA);
    }

    private static JarFacts readJar(Path path, String id) throws IOException {
        if (Files.isRegularFile(path)) {
            try (JarView.Zip z = JarView.of(path)) {
                return JarFacts.read(z, id);
            }
        }
        if (Files.isDirectory(path)) {
            return JarFacts.read(tree(path), id);
        }
        return null;
    }

    /** A directory (a dev run's resources, or a nested jar's file system) as a {@link JarView}. */
    static JarView tree(Path root) throws IOException {
        List<String> paths = new ArrayList<>();
        try (var s = Files.walk(root)) {
            s.filter(Files::isRegularFile).forEach(p -> paths.add(root.relativize(p).toString().replace('\\', '/')));
        }
        return new JarView() {
            @Override
            public List<String> paths() {
                return paths;
            }

            @Override
            public byte[] read(String p) {
                try {
                    Path f = root.resolve(p);
                    return Files.isRegularFile(f) && Files.size(f) <= MAX_ENTRY ? Files.readAllBytes(f) : null;
                } catch (IOException e) {
                    return null;
                }
            }
        };
    }

    /** sha-256 of a jar file, first 16 hex; null for a directory (a dev run: never cached, always read). */
    static String checksum(Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            return null;
        }
        try (InputStream in = Files.newInputStream(path)) {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) {
                d.update(buf, 0, n);
            }
            return HexFormat.of().formatHex(d.digest()).substring(0, 16);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /** Which mod a class came from, by its name, from the loader's own scan of each mod file. */
    static Map<String, String> classOwners() {
        Map<String, String> out = new HashMap<>();
        for (IModFileInfo file : ModList.get().getModFiles()) {
            if (file.getMods().isEmpty()) {
                continue;
            }
            String id = file.getMods().get(0).getModId();
            var scan = file.getFile().getScanResult();
            if (scan == null) {
                continue;
            }
            for (var c : scan.getClasses()) {
                out.put(c.clazz().getClassName(), id);
            }
        }
        return out;
    }

    /** A lambda's host class: {@code a.B$$Lambda/0x…} is {@code a.B}. */
    static String hostClass(String name) {
        int i = name.indexOf("$$Lambda");
        return i >= 0 ? name.substring(0, i) : name;
    }

    /** Every executable command path, grouped by the mod that registered its handler. */
    static Map<String, List<ModFacts.Command>> commands(MinecraftServer server, Map<String, String> owners) {
        Map<String, List<ModFacts.Command>> out = new TreeMap<>();
        CommandDispatcher<CommandSourceStack> d = server.getCommands().getDispatcher();
        CommandSourceStack base = server.createCommandSourceStack();
        List<CommandNode<CommandSourceStack>> roots = new ArrayList<>(d.getRoot().getChildren());
        roots.sort(java.util.Comparator.comparing(CommandNode::getName));
        for (CommandNode<CommandSourceStack> root : roots) {
            walk(root, "/", 0, base, owners, out, 0);
        }
        return out;
    }

    private static void walk(CommandNode<CommandSourceStack> n, String prefix, int level, CommandSourceStack base,
                             Map<String, String> owners, Map<String, List<ModFacts.Command>> out, int depth) {
        int here = Math.max(level, minLevel(n, base));
        String word = n instanceof ArgumentCommandNode<CommandSourceStack, ?> a
                ? "<" + n.getName() + ":" + argText(a) + ">" : n.getName();
        String path = prefix.equals("/") ? "/" + word : prefix + " " + word;
        if (n.getCommand() != null) {
            String owner = owners.get(hostClass(n.getCommand().getClass().getName()));
            if (owner != null && !SKIP.contains(owner)) {
                out.computeIfAbsent(owner, k -> new ArrayList<>())
                        .add(new ModFacts.Command(path, here, ModCommandTiers.tier(path, here)));
            }
        }
        if (depth < 10 && n.getRedirect() == null) {
            List<CommandNode<CommandSourceStack>> kids = new ArrayList<>(n.getChildren());
            kids.sort(java.util.Comparator.comparing(CommandNode::getName));
            for (CommandNode<CommandSourceStack> k : kids) {
                walk(k, path, here, base, owners, out, depth + 1);
            }
        }
    }

    /** An argument type as words: {@code integer(0, 7)}, {@code entity}, {@code BlockPosArgument}. */
    static String argText(ArgumentCommandNode<CommandSourceStack, ?> a) {
        String t = String.valueOf(a.getType());
        if (t.contains("@")) {
            t = a.getType().getClass().getSimpleName();
        }
        return t.replace("EntityArgument", "entity").replace("net.minecraft.commands.arguments.", "");
    }

    /** The lowest permission level (0–4) whose source may use the node; -1 when even level 4 may not (a player-only node). */
    static int minLevel(CommandNode<CommandSourceStack> n, CommandSourceStack base) {
        for (int lvl = 0; lvl <= 4; lvl++) {
            try {
                if (n.canUse(Levels.at(base, lvl))) {
                    return lvl;
                }
            } catch (RuntimeException ignored) {
                // a requirement that needs a player entity throws on the console source
            }
        }
        return -1;
    }

    /** Every modded living entity type, by namespace. */
    @SuppressWarnings("unchecked")
    static Map<String, List<ModFacts.Mob>> mobs() {
        Map<String, List<ModFacts.Mob>> out = new HashMap<>();
        for (EntityType<?> t : BuiltInRegistries.ENTITY_TYPE) {
            Identifier id = BuiltInRegistries.ENTITY_TYPE.getKey(t);
            if (id.getNamespace().equals("minecraft")) {
                continue;
            }
            EntityType<? extends LivingEntity> lt = (EntityType<? extends LivingEntity>) t;
            boolean living = DefaultAttributes.hasSupplier(lt);
            double hp = 0;
            double atk = 0;
            if (living) {
                AttributeSupplier s = DefaultAttributes.getSupplier(lt);
                hp = s.hasAttribute(Attributes.MAX_HEALTH) ? s.getBaseValue(Attributes.MAX_HEALTH) : 0;
                atk = s.hasAttribute(Attributes.ATTACK_DAMAGE) ? s.getBaseValue(Attributes.ATTACK_DAMAGE) : 0;
            }
            String egg = null;
            for (String suffix : List.of("_spawn_egg", "_egg")) {
                Identifier e = Identifier.fromNamespaceAndPath(id.getNamespace(), id.getPath() + suffix);
                if (BuiltInRegistries.ITEM.containsKey(e)) {
                    egg = e.toString();
                    break;
                }
            }
            out.computeIfAbsent(id.getNamespace(), k -> new ArrayList<>())
                    .add(new ModFacts.Mob(id.toString(), t.getCategory().getName(), hp, atk, egg, living));
        }
        return out;
    }

    /** A console source at a permission level. The one line that differs per Minecraft version (1.21.8: {@code withPermission(int)}). */
    static final class Levels {
        private static final net.minecraft.server.permissions.PermissionSet[] AT = {
                net.minecraft.server.permissions.LevelBasedPermissionSet.ALL,
                net.minecraft.server.permissions.LevelBasedPermissionSet.MODERATOR,
                net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER,
                net.minecraft.server.permissions.LevelBasedPermissionSet.ADMIN,
                net.minecraft.server.permissions.LevelBasedPermissionSet.OWNER};

        static CommandSourceStack at(CommandSourceStack base, int level) {
            return base.withPermission(AT[level]);
        }
    }
}
