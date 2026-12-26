package com.moddingfromamod.reference;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * <b>Everything kept about a named character, by a recorded link, and the one way to forget all of it</b>
 * (docs/MESH_CREATURES.md, "Reuse and forget").
 *
 * <p>Each thing kept about a character is written by its own writer: the looked-up facts
 * ({@link ReferenceResearcher}, {@code <key>.json}), the checked description ({@link WishBriefs},
 * {@code briefs/<mode>-<key>.txt}), the detailed creature's reference picture (the mesh maker,
 * {@code pictures/<key>.png}) and the finished mesh a second wish may reuse ({@code species/mesh/MeshMaker}). Each
 * writer records what it wrote here, as it writes, in one link file per character, {@code links/<key>.json} beside
 * the cache. So forgetting a character deletes exactly the files its link names, never files found by matching a
 * name, and nothing else.
 *
 * <p>A link names a mesh only as a REUSE link: forgetting drops the link so the next wish makes a new one, and never
 * touches the mesh's files. A creature already standing in a world keeps drawing; its mesh leaves the join packs only
 * when the pack policy stops offering it ({@code pack/BundlePolicy}).
 *
 * <p>Links live in {@link ReferenceResearcher}'s cache directory, so a test that points the cache elsewhere gets its own
 * links too.
 */
public final class CharacterLinks {

    private static final Logger LOGGER = LoggerFactory.getLogger(CharacterLinks.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private CharacterLinks() {
    }

    /** The folder of link files, inside the reference cache. */
    static Path dir() {
        return ReferenceResearcher.cacheRoot().resolve("links");
    }

    /** A character's key: the reference cache's own ({@link ReferenceResearcher#key}). */
    public static String key(String character) {
        return ReferenceResearcher.key(character);
    }

    /** A finished mesh a later wish for the character may reuse: in which world's store, its id and first species. */
    public record Mesh(String store, String mesh, String species) {
    }

    /**
     * One character's link: its name as first recorded, its key, the files kept about it (relative to the cache
     * directory, in the order written) and the meshes a later wish may reuse.
     */
    public record Link(String character, String key, List<String> files, List<Mesh> meshes) {
        public Link {
            files = List.copyOf(files);
            meshes = List.copyOf(meshes);
        }

        /** The name to show a player: the recorded name, else the key with spaces. */
        public String shown() {
            return character == null || character.isBlank() ? key.replace('_', ' ') : character;
        }

        String toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("v", 1);
            o.addProperty("character", character == null ? "" : character);
            o.addProperty("key", key);
            JsonArray f = new JsonArray();
            files.forEach(f::add);
            o.add("files", f);
            JsonArray m = new JsonArray();
            for (Mesh x : meshes) {
                JsonObject e = new JsonObject();
                e.addProperty("store", x.store());
                e.addProperty("mesh", x.mesh());
                e.addProperty("species", x.species());
                m.add(e);
            }
            o.add("meshes", m);
            return GSON.toJson(o);
        }

        /** A link read back; one this version cannot read is refused (an empty answer), never half read. */
        static Optional<Link> fromJson(String text) {
            try {
                JsonObject o = JsonParser.parseString(text).getAsJsonObject();
                if (!o.has("v") || o.get("v").getAsInt() != 1) {
                    return Optional.empty();
                }
                List<String> files = new ArrayList<>();
                o.getAsJsonArray("files").forEach(e -> files.add(e.getAsString()));
                List<Mesh> meshes = new ArrayList<>();
                o.getAsJsonArray("meshes").forEach(e -> {
                    JsonObject m = e.getAsJsonObject();
                    meshes.add(new Mesh(m.get("store").getAsString(), m.get("mesh").getAsString(),
                            m.get("species").getAsString()));
                });
                return Optional.of(new Link(o.get("character").getAsString(), o.get("key").getAsString(), files,
                        meshes));
            } catch (RuntimeException e) {
                return Optional.empty();
            }
        }

        Link withFile(String rel) {
            Set<String> f = new LinkedHashSet<>(files);
            f.add(rel);
            return new Link(character, key, new ArrayList<>(f), meshes);
        }

        Link withName(String name) {
            return (character == null || character.isBlank()) && name != null && !name.isBlank()
                    ? new Link(name.strip(), key, files, meshes) : this;
        }

        Link withMesh(Mesh m) {
            List<Mesh> ms = new ArrayList<>(meshes);
            ms.removeIf(x -> x.store().equals(m.store()));   // one reusable mesh per world: the newest
            ms.add(m);
            return new Link(character, key, files, ms);
        }
    }

    /**
     * <b>What forgetting a link deletes</b>, pure: every file it names that lies inside the cache directory, and the
     * link file itself. A name that would leave the cache directory ({@code ..}, an absolute path) is never deleted.
     * Mesh files are never on the list.
     */
    public static List<Path> toDelete(Link link, Path cacheDir) {
        Path root = cacheDir.toAbsolutePath().normalize();
        List<Path> out = new ArrayList<>();
        for (String rel : link.files()) {
            Path p = root.resolve(rel).normalize();
            if (p.startsWith(root) && !p.equals(root)) {
                out.add(p);
            }
        }
        out.add(root.resolve("links").resolve(link.key() + ".json"));
        return out;
    }

    /** The link of {@code key}, if one is recorded. */
    public static synchronized Optional<Link> read(String key) {
        Path f = dir().resolve(key + ".json");
        if (!Files.isRegularFile(f)) {
            return Optional.empty();
        }
        try {
            return Link.fromJson(Files.readString(f, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /** Every recorded link (for a player's suggestions and a test). */
    public static synchronized List<Link> all() {
        List<Link> out = new ArrayList<>();
        if (!Files.isDirectory(dir())) {
            return out;
        }
        try (Stream<Path> s = Files.list(dir())) {
            for (Path p : s.sorted().toList()) {
                String n = p.getFileName().toString();
                if (n.endsWith(".json")) {
                    read(n.substring(0, n.length() - 5)).ifPresent(out::add);
                }
            }
        } catch (IOException e) {
            LOGGER.debug("character links not listed: {}", e.toString());
        }
        return out;
    }

    /**
     * Record that {@code file} (inside the cache directory) was written for the character of {@code key};
     * {@code name} is its name when the writer knows it. Never throws: a link that cannot be written is logged.
     */
    public static synchronized void recordFile(String key, String name, Path file) {
        if (key == null || key.isBlank() || file == null) {
            return;
        }
        Path root = ReferenceResearcher.cacheRoot().toAbsolutePath().normalize();
        Path f = file.toAbsolutePath().normalize();
        if (!f.startsWith(root)) {
            LOGGER.warn("not linking {} to {}: it is outside the reference cache", f, key);
            return;
        }
        String rel = root.relativize(f).toString().replace('\\', '/');
        update(key, l -> l.withName(name).withFile(rel));
    }

    /** Record the finished mesh of {@code character} in the store at {@code storeRoot}, for a later wish to reuse. */
    public static synchronized void recordMesh(String character, Path storeRoot, String mesh, String species) {
        if (character == null || character.isBlank()) {
            return;
        }
        String store = storeRoot.toAbsolutePath().normalize().toString();
        update(key(character), l -> l.withName(character).withMesh(new Mesh(store, mesh, species)));
    }

    /** The mesh a wish for {@code character} may reuse in the store at {@code storeRoot}, if one is linked. */
    public static Optional<Mesh> meshFor(String character, Path storeRoot) {
        if (character == null || character.isBlank()) {
            return Optional.empty();
        }
        String store = storeRoot.toAbsolutePath().normalize().toString();
        return read(key(character)).flatMap(l -> l.meshes().stream().filter(m -> m.store().equals(store))
                .reduce((a, b) -> b));
    }

    /** Where a character's kept reference picture goes: {@code pictures/<key>.png} in the cache. */
    public static Path picturePath(String character) {
        return ReferenceResearcher.cacheRoot().resolve("pictures").resolve(key(character) + ".png");
    }

    /** The character's kept reference picture, if its link names one that is still there. */
    public static Optional<Path> pictureFor(String character) {
        if (character == null || character.isBlank()) {
            return Optional.empty();
        }
        Path p = picturePath(character).toAbsolutePath().normalize();
        Path root = ReferenceResearcher.cacheRoot().toAbsolutePath().normalize();
        String rel = root.relativize(p).toString().replace('\\', '/');
        return read(key(character)).filter(l -> l.files().contains(rel)).filter(l -> Files.isRegularFile(p))
                .map(l -> p);
    }

    /** Keep {@code picture} as the character's reference picture and link it. Never throws. */
    public static void keepPicture(String character, Path picture) {
        if (character == null || character.isBlank() || picture == null || !Files.isRegularFile(picture)) {
            return;
        }
        try {
            Path to = picturePath(character);
            Files.createDirectories(to.getParent());
            Path tmp = to.resolveSibling(to.getFileName() + ".tmp");
            Files.copy(picture, tmp, StandardCopyOption.REPLACE_EXISTING);
            Files.move(tmp, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            recordFile(key(character), character, to);
        } catch (IOException e) {
            LOGGER.warn("the reference picture of {} was not kept: {}", character, e.toString());
        }
    }

    /** What a forget did. */
    public record Forgotten(String shown, int files, int classifications, int meshLinks) {
        public boolean anything() {
            return files > 0 || classifications > 0 || meshLinks > 0;
        }
    }

    /**
     * <b>Forget a character</b>: delete every file its link names (facts, checked descriptions, reference picture), the
     * link itself (and so every mesh reuse link), and the name's in-memory classifications. Meshes are never deleted:
     * creatures already standing keep theirs. Empty when nothing is recorded under that name.
     */
    public static synchronized Optional<Forgotten> forget(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        String key = key(name);
        Optional<Link> link = read(key);
        int classifications = CharacterResolver.forgetClassifications(key);
        ReferenceResearcher.forgetInFlight(key);
        if (link.isEmpty()) {
            return classifications > 0 ? Optional.of(new Forgotten(name.strip(), 0, classifications, 0))
                    : Optional.empty();
        }
        int files = 0;
        Path linkFile = dir().resolve(key + ".json").toAbsolutePath().normalize();
        for (Path p : toDelete(link.get(), ReferenceResearcher.cacheRoot())) {
            try {
                if (Files.deleteIfExists(p) && !p.equals(linkFile)) {
                    files++;
                }
            } catch (IOException e) {
                LOGGER.warn("forgetting {}: {} not deleted: {}", key, p, e.toString());
            }
        }
        LOGGER.info("forgot character {} ({} kept file(s), {} classification(s), {} mesh reuse link(s)); meshes in "
                + "worlds are kept", key, files, classifications, link.get().meshes().size());
        return Optional.of(new Forgotten(link.get().shown(), files, classifications, link.get().meshes().size()));
    }

    private interface Change {
        Link apply(Link l);
    }

    private static void update(String key, Change change) {
        try {
            Link was = read(key).orElse(new Link("", key, List.of(), List.of()));
            Link now = change.apply(was);
            if (now.equals(was) && Files.isRegularFile(dir().resolve(key + ".json"))) {
                return;
            }
            Files.createDirectories(dir());
            Path f = dir().resolve(key + ".json");
            Path tmp = dir().resolve(key + ".json.tmp");
            Files.writeString(tmp, now.toJson(), StandardCharsets.UTF_8);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOGGER.warn("the link of character {} was not written: {}", key, e.toString());
        }
    }
}
