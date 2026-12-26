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
 *                              (a mesh REUSED for a second species is a second row with the same mesh)
 *   used.txt                   each mesh's last day of use in this world (BundlePolicy's record)
 *   &lt;mesh&gt;/sculpt.json         the full fitted sculpt (hundreds of boxes: the creature's SHAPE)
 *   &lt;mesh&gt;/skeleton.json       one box per moving part (what the rig spawns and poses)
 *   &lt;mesh&gt;/info.json           J3's info (parts, axes, clips, roots, raise, grips, pivots)
 *   &lt;mesh&gt;/j4.json             J4's maps (the 6-bit format)
 *   &lt;mesh&gt;/j3/assets/j3/...     J3's item models, models and texture (what a join bundle carries)
 *   &lt;mesh&gt;/provenance.json     the wish's words, the character, who and which wish, the job's times
 *   packs/plan.txt             the join bundles' plan (BundlePolicy, MeshBundles)
 *   packs/bundle-&lt;key&gt;/        each join bundle, named by its content: written once, never rewritten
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

    /** Every stored mesh id once, in the order the meshes were first stored. */
    public List<String> meshes() {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        entries().forEach(e -> out.add(e.mesh()));
        return new ArrayList<>(out);
    }

    /** True if {@code mesh} is a stored mesh whose files are here. */
    public boolean has(String mesh) {
        return mesh != null && Files.isRegularFile(dir(mesh).resolve("skeleton.json"))
                && Files.isRegularFile(dir(mesh).resolve("sculpt.json"))
                && meshes().contains(mesh);
    }

    /**
     * <b>Reuse</b> a stored mesh for another creature ({@code species}): a second index row naming the same mesh, so
     * the new species attaches it and both keep it. No files are copied. Recorded as used today.
     */
    public synchronized Entry addSpecies(String mesh, String species) throws IOException {
        Entry first = null;
        for (Entry e : entries()) {
            if (e.mesh().equals(mesh)) {
                first = e;
                break;
            }
        }
        if (first == null) {
            throw new IOException("no stored mesh " + mesh);
        }
        Entry e = new Entry(mesh, species, System.currentTimeMillis(), first.bones());
        List<Entry> all = new ArrayList<>(entries());
        all.removeIf(x -> x.mesh().equals(mesh) && x.species().equals(species));
        all.add(e);
        writeIndex(all);
        use(mesh, today());
        return e;
    }

    /** Today, as the use record counts days. */
    public static long today() {
        return java.time.LocalDate.now().toEpochDay();
    }

    /**
     * Each mesh's last day of use in this world ({@code used.txt}). A store from before the record (meshes, no file) is
     * seeded once with every mesh used today, so the first start after the upgrade offers what it always did and the
     * window starts from there, rather than offering nothing to the first joiner.
     */
    public synchronized java.util.Map<String, Long> used() {
        Path f = root.resolve("used.txt");
        try {
            if (Files.exists(f)) {
                return com.moddingfromamod.pack.BundlePolicy.readUsed(Files.readString(f));
            }
            java.util.Map<String, Long> seed = new java.util.HashMap<>();
            long today = today();
            for (String m : meshes()) {
                seed.put(m, today);
            }
            if (!seed.isEmpty()) {
                write(f, com.moddingfromamod.pack.BundlePolicy.writeUsed(seed));
            }
            return seed;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Record that {@code mesh} was used on {@code day} (made, reused, or worn by a creature in a loaded part of the
     * world). Writes the record unless it already says that day; answers what the use changed for the join packs.
     */
    public synchronized com.moddingfromamod.pack.BundlePolicy.Use use(String mesh, long day) throws IOException {
        java.util.Map<String, Long> u = used();
        com.moddingfromamod.pack.BundlePolicy.Use r = com.moddingfromamod.pack.BundlePolicy.use(u, mesh, day,
                MeshBundles.rules());
        if (r != com.moddingfromamod.pack.BundlePolicy.Use.SAME_DAY) {
            write(root.resolve("used.txt"), com.moddingfromamod.pack.BundlePolicy.writeUsed(u));
        }
        return r;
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
        use(mesh, today());   // a mesh just made is in use: the next join's packs carry it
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
    public record BuiltBundle(com.moddingfromamod.pack.BundlePolicy.Bundle bundle, Path dir, String digest) {
    }

    /** The join bundles' plan and what it was made from: how many meshes are stored, and how many it offers. */
    public record Bundles(List<BuiltBundle> bundles, int stored, int offered, int removed) {
    }

    /**
     * <b>The join bundles</b>, by the shared policy ({@link com.moddingfromamod.pack.BundlePolicy}, Java's rules in
     * {@link MeshBundles}): only the meshes this world used within the window, in stable bundles named by their
     * content. A bundle's folder ({@code packs/bundle-<key>/}) is written once and never rewritten, so its digest (what
     * a returning player's client has cached) never changes. {@code compact} when nobody is on: a closed bundle mostly
     * of meshes no longer offered is opened up, and the folders no longer in the plan are deleted.
     */
    public synchronized Bundles buildBundles(com.moddingfromamod.pack.BundlePolicy.Rules rules, long today,
                                             boolean compact) throws IOException {
        List<String> all = meshes();
        List<String> offered = com.moddingfromamod.pack.BundlePolicy.offered(used(), today, java.util.Map.of(), all,
                java.util.Set.of(), m -> MeshBundles.need(dir(m)), rules);
        Path packs = root.resolve("packs");
        Path planFile = packs.resolve(MeshBundles.PLAN);
        List<com.moddingfromamod.pack.BundlePolicy.Bundle> last = Files.exists(planFile)
                ? com.moddingfromamod.pack.BundlePolicy.read(Files.readString(planFile), MeshBundles::dirName)
                : List.of();
        // a closed bundle of meshes whose files are gone cannot be kept, whoever is on
        last = last.stream().filter(b -> b.ids().stream().allMatch(m -> MeshBundles.need(dir(m))
                == com.moddingfromamod.pack.BundlePolicy.Need.PACK)).toList();
        List<com.moddingfromamod.pack.BundlePolicy.Bundle> plan = com.moddingfromamod.pack.BundlePolicy.plan(last,
                offered, compact, rules);
        List<BuiltBundle> out = new ArrayList<>();
        java.util.Set<String> keep = new java.util.HashSet<>();
        for (com.moddingfromamod.pack.BundlePolicy.Bundle b : plan) {
            Path p = packs.resolve(MeshBundles.dirName(b));
            keep.add(p.getFileName().toString());
            Path list = p.resolve("meshes.txt");
            String want = String.join("\n", b.ids()) + "\n";
            if (!Files.exists(list) || !Files.readString(list).equals(want)) {
                Path tmp = packs.resolve("." + p.getFileName() + ".tmp");
                deleteTree(tmp);
                Files.createDirectories(tmp);
                write(tmp.resolve("pack.mcmeta"), mcmeta("Moddy's detailed creatures (" + b.ids().size() + ")"));
                for (String m : b.ids()) {
                    copyTree(dir(m).resolve("j3"), tmp);
                }
                write(tmp.resolve("meshes.txt"), want);
                deleteTree(p);
                Files.move(tmp, p, StandardCopyOption.ATOMIC_MOVE);
            }
            out.add(new BuiltBundle(b, p, digest(p)));
        }
        write(planFile, com.moddingfromamod.pack.BundlePolicy.write(plan, MeshBundles::dirName));
        int removed = 0;
        if (compact && Files.isDirectory(packs)) {
            try (Stream<Path> s = Files.list(packs)) {
                for (Path p : s.toList()) {
                    String n = p.getFileName().toString();
                    String base = n.endsWith(".zip") ? n.substring(0, n.length() - 4) : n;
                    if (base.startsWith("bundle-") && !keep.contains(base)) {
                        deleteTree(p);
                        removed++;
                    }
                }
            }
        }
        return new Bundles(out, all.size(), offered.size(), removed);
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
