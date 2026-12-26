package com.moddingfromamod.species.mesh;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * <b>The mesh store</b>: every detailed creature's artifacts, kept with the world (docs/MESH_CREATURES.md, A4 and
 * step 5). No Minecraft: a folder and its index, so the bundle rule and the store are Gate A.
 *
 * <pre>
 * &lt;world&gt;/moddy-meshes/
 *   index.json                 {"v":1,"meshes":[{mesh, species, made, bones}, ...]} in the order they were made
 *   &lt;mesh&gt;/sculpt.json         the full fitted sculpt (hundreds of boxes: the creature's SHAPE)
 *   &lt;mesh&gt;/skeleton.json       one box per moving part (what the rig spawns and poses)
 *   &lt;mesh&gt;/info.json           J3's info (parts, axes, clips, roots, raise, grips, pivots)
 *   &lt;mesh&gt;/j4.json             J4's maps (the 6-bit format)
 *   &lt;mesh&gt;/j3/assets/j3/...     J3's item models, models and texture (what a join bundle carries)
 *   &lt;mesh&gt;/provenance.json     the wish's words, the character, who and which wish, the job's times
 *   packs/bundle-&lt;k&gt;/          the join bundles (MeshBundles), rebuilt only when their meshes change
 *   shaders/                   the ONE constant shader pack (J3 + J4, every client dialect), placed by the tools
 * </pre>
 *
 * <p>A mesh id is the J3/J4 resource id ({@code j3:<mesh>_<part>}), one per detailed creature MADE, never reused: a
 * species re-made in detail gets a new mesh (new geometry is J4 until the next join), and the species points at its
 * newest.
 */
public final class MeshStore {

    public static final String DIR = "moddy-meshes";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** One stored mesh: its id, the creature's species id, when it was made, and its skeleton's bone names. */
    public record Entry(String mesh, String species, long made, List<String> bones) {
        public Entry {
            bones = List.copyOf(bones);
        }
    }

    private final Path root;

    public MeshStore(Path root) {
        this.root = root.toAbsolutePath().normalize();   // the job runs in its own folder: never relative
    }

    public Path root() {
        return root;
    }

    public Path dir(String mesh) {
        return root.resolve(mesh);
    }

    public Path shaders() {
        return root.resolve("shaders");
    }

    /** Every stored mesh, in the order they were made. */
    public synchronized List<Entry> entries() {
        Path idx = root.resolve("index.json");
        if (!Files.exists(idx)) {
            return List.of();
        }
        try {
            JsonObject o = JsonParser.parseString(Files.readString(idx)).getAsJsonObject();
            List<Entry> out = new ArrayList<>();
            for (var e : o.getAsJsonArray("meshes")) {
                JsonObject m = e.getAsJsonObject();
                List<String> bones = new ArrayList<>();
                if (m.has("bones")) {
                    m.getAsJsonArray("bones").forEach(b -> bones.add(b.getAsString()));
                }
                out.add(new Entry(m.get("mesh").getAsString(), m.get("species").getAsString(),
                        m.has("made") ? m.get("made").getAsLong() : 0L, bones));
            }
            return out;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The newest mesh made for {@code species}, if any. */
    public Optional<Entry> forSpecies(String species) {
        Entry found = null;
        for (Entry e : entries()) {
            if (e.species().equals(species)) {
                found = e;
            }
        }
        return Optional.ofNullable(found);
    }

    /** A fresh mesh id for a creature: its id (a-z0-9_, at most 24) and six hex digits. */
    public static String newMeshId(String species, long seed) {
        String s = species == null ? "" : species.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", "_")
                .replaceAll("_+", "_").replaceAll("^_|_$", "");
        if (s.isEmpty()) {
            s = "creature";
        }
        if (s.length() > 24) {
            s = s.substring(0, 24).replaceAll("_$", "");
        }
        return s + "_" + String.format(Locale.ROOT, "%06x", seed & 0xffffffL);
    }

    /**
     * Keep the generation job's output for {@code mesh} ({@link MeshPipeline}'s {@code OUT/<mesh>/} plus the skeleton beside it) and
     * add it to the index, last. The files are copied in before the index names them, so a reader never sees a mesh
     * whose files are missing.
     */
    public synchronized Entry add(String mesh, String species, Path jobOut, JsonObject provenance) throws IOException {
        Path d = dir(mesh);
        Files.createDirectories(d);
        copy(jobOut.resolve(mesh + "_sculpt.json"), d.resolve("sculpt.json"));
        copy(jobOut.resolve(mesh + "_skeleton.json"), d.resolve("skeleton.json"));
        copy(jobOut.resolve(mesh + ".json"), d.resolve("info.json"));
        copy(jobOut.resolve(mesh + "_j4.json"), d.resolve("j4.json"));
        Path j3 = jobOut.resolve("j3pack").resolve("assets").resolve("j3");
        if (!Files.isDirectory(j3)) {
            throw new IOException("no J3 pieces at " + j3);
        }
        copyTree(j3, d.resolve("j3").resolve("assets").resolve("j3"));
        JsonObject prov = provenance == null ? new JsonObject() : provenance.deepCopy();
        Path times = jobOut.resolve("times.json");
        if (Files.exists(times)) {
            prov.add("job", JsonParser.parseString(Files.readString(times)));
        }
        write(d.resolve("provenance.json"), GSON.toJson(prov));
        List<String> bones = new ArrayList<>();
        JsonObject sk = JsonParser.parseString(Files.readString(d.resolve("skeleton.json"))).getAsJsonObject();
        sk.getAsJsonArray("parts").forEach(p -> bones.add(p.getAsJsonObject().get("name").getAsString()));
        Entry e = new Entry(mesh, species, System.currentTimeMillis(), bones);
        List<Entry> all = new ArrayList<>(entries());
        all.removeIf(x -> x.mesh().equals(mesh));
        all.add(e);
        writeIndex(all);
        return e;
    }

    private void writeIndex(List<Entry> all) throws IOException {
        JsonObject o = new JsonObject();
        o.addProperty("v", 1);
        JsonArray a = new JsonArray();
        for (Entry e : all) {
            JsonObject m = new JsonObject();
            m.addProperty("mesh", e.mesh());
            m.addProperty("species", e.species());
            m.addProperty("made", e.made());
            JsonArray b = new JsonArray();
            e.bones().forEach(b::add);
            m.add("bones", b);
            a.add(m);
        }
        o.add("meshes", a);
        write(root.resolve("index.json"), GSON.toJson(o));
    }

    /** A built join bundle: the bundle, its pack folder, and its content digest. */
    public record BuiltBundle(MeshBundles.Bundle bundle, Path dir, String digest) {
    }

    /**
     * The join bundles of every stored mesh, {@code size} to a bundle, each written to {@code packs/bundle-<k>/} only
     * when its meshes changed ({@code meshes.txt} names them): a full bundle is never rewritten. Its digest is over
     * its files' paths and bytes, so it changes exactly when its content does.
     */
    public synchronized List<BuiltBundle> buildBundles(int size) throws IOException {
        List<String> order = entries().stream().map(Entry::mesh).toList();
        List<BuiltBundle> out = new ArrayList<>();
        for (MeshBundles.Bundle b : MeshBundles.of(order, size)) {
            Path p = root.resolve("packs").resolve("bundle-" + b.index());
            Path list = p.resolve("meshes.txt");
            String want = String.join("\n", b.meshes()) + "\n";
            if (!Files.exists(list) || !Files.readString(list).equals(want)) {
                deleteTree(p);
                Files.createDirectories(p);
                write(p.resolve("pack.mcmeta"), mcmeta("Moddy's detailed creatures, bundle " + b.index()));
                for (String m : b.meshes()) {
                    copyTree(dir(m).resolve("j3"), p);
                }
                write(list, want);
            }
            out.add(new BuiltBundle(b, p, digest(p)));
        }
        return out;
    }

    /** A pack.mcmeta every client from 1.21.8 (format 64) up reads. */
    static String mcmeta(String description) {
        JsonObject pack = new JsonObject();
        pack.addProperty("description", description);
        pack.addProperty("pack_format", 64);
        JsonObject sup = new JsonObject();
        sup.addProperty("min_inclusive", 64);
        sup.addProperty("max_inclusive", 999);
        pack.add("supported_formats", sup);
        pack.addProperty("min_format", 64);
        pack.addProperty("max_format", 999);
        JsonObject o = new JsonObject();
        o.add("pack", pack);
        return GSON.toJson(o);
    }

    /** sha1 over every file's relative path and bytes, in path order. */
    public static String digest(Path dir) throws IOException {
        try (Stream<Path> s = Files.walk(dir)) {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            for (Path f : s.filter(Files::isRegularFile).sorted().toList()) {
                md.update(dir.relativize(f).toString().replace('\\', '/').getBytes(StandardCharsets.UTF_8));
                md.update((byte) 0);
                md.update(Files.readAllBytes(f));
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void copy(Path from, Path to) throws IOException {
        if (!Files.exists(from)) {
            throw new IOException("missing " + from);
        }
        Files.createDirectories(to.getParent());
        Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void copyTree(Path from, Path to) throws IOException {
        try (Stream<Path> s = Files.walk(from)) {
            for (Path f : s.sorted().toList()) {
                Path t = to.resolve(from.relativize(f).toString());
                if (Files.isDirectory(f)) {
                    Files.createDirectories(t);
                } else {
                    Files.createDirectories(t.getParent());
                    Files.copy(f, t, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    static void deleteTree(Path p) throws IOException {
        if (!Files.exists(p)) {
            return;
        }
        try (Stream<Path> s = Files.walk(p)) {
            for (Path f : s.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.delete(f);
            }
        }
    }

    private static void write(Path p, String text) throws IOException {
        Files.createDirectories(p.getParent());
        Path tmp = p.resolveSibling(p.getFileName() + ".tmp");
        Files.writeString(tmp, text);
        Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
