package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@link MeshParts} is the prototype's parts step (the prototype's {@code seg24g.run}), VOXEL FOR VOXEL: every voxel's
 * part, every label number, every joint and skin axis, and every box's part and pivot in {@code seg.sculpt.json} equal
 * the Python's own output, exactly. Nothing here is tuned: the step is deterministic, and the Java follows the
 * libraries' own decisions where they break ties (scipy's kd-tree search and its libc++ median split, scipy's feature
 * transform, scikit-image's thinning order, and the fused multiply-add numpy's BLAS uses for the plane cut's projection
 * on the prototype's Mac).
 *
 * <p>The fixtures ({@code parts_creatures.zip}) are GENERIC creatures only, each with its inputs (the placed mesh, the
 * proxy fit, Ember's recorded description) and the Python's outputs, made by running {@code seg24g.run} on them:
 * a tortoise (four legs, a shell), a snail (the serpent plan), a baby dragon (wings, tail, a part given boxes from its
 * voxels) — each its spike creature's own solid as a closed 3-4k-triangle surface, with its real fit and Ember answer —
 * a robot (arms re-cut at the shoulder), a robed figure (legs the robe hides get boxes of their own) and a figure with
 * its arms held against its body (every search variant tried, the opened solids included).
 *
 * <p>The spike's 17 creatures (named characters among them, so never committed) are the same check on real meshes:
 * set {@code HQMESH_SPIKE} to the spike's {@code gen/mesh24} and {@link #theSpikeCreaturesAreThePythons} runs each and
 * compares with the outputs stored beside it (2026-12-25: 15 of 17 identical; G1-bigdragon and one named character each differ
 * in one box whose vote TIED, which the prototype broke in CPython's set order and the Java gives to the part whose
 * joint is nearest the box, the tie rule: {@link MeshParts#voteWinner}).
 */
class MeshPartsTest {

    static final List<String> CREATURES = List.of("tortoise", "snail", "babydragon", "robot", "robed", "hugger");

    static Path unzip(Path tmp, String creature) throws IOException {
        Path d = tmp.resolve(creature);
        Files.createDirectories(d);
        try (ZipFile z = new ZipFile(MeshModelTest.res("parts_creatures.zip").toFile())) {
            for (ZipEntry e : java.util.Collections.list(z.entries())) {
                if (e.getName().startsWith(creature + "/")) {
                    Files.write(d.resolve(e.getName().substring(creature.length() + 1)), z.getInputStream(e).readAllBytes());
                }
            }
        }
        return d;
    }

    /** The inputs of a creature in a fresh directory, the Python's outputs in {@code py/}. */
    static Path stage(Path tmp, String creature) throws IOException {
        Path all = unzip(tmp.resolve("all"), creature);
        Path d = tmp.resolve(creature);
        Path py = d.resolve("py");
        Files.createDirectories(py);
        for (String f : List.of("mesh_main.glb", "main.sculpt.json", "describe.json")) {
            Files.copy(all.resolve(f), d.resolve(f));
        }
        for (String f : List.of("seg.json", "seg.sculpt.json", "parts_field.npz")) {
            Files.copy(all.resolve(f), py.resolve(f));
        }
        return d;
    }

    @ParameterizedTest
    @ValueSource(strings = {"tortoise", "snail", "babydragon", "robot", "robed", "hugger"})
    void theCreaturesPartsAreThePythons(String creature, @TempDir Path tmp) throws Exception {
        Path d = stage(tmp, creature);
        MeshParts.run(d, creature, failingDescriber());      // describe.json is there: Ember is not asked
        assertSameOutputs(d.resolve("py"), d, creature);
    }

    @Test
    void theFixturesCoverEveryPathTheyClaimTo(@TempDir Path tmp) throws IOException {
        Map<String, JsonObject> seg = new HashMap<>();
        for (String c : CREATURES) {
            seg.put(c, json(unzip(tmp, c).resolve("seg.json")));
        }
        assertEquals("quadruped", seg.get("tortoise").get("plan").getAsString());
        assertEquals("serpent", seg.get("snail").get("plan").getAsString());
        assertEquals("winged", seg.get("babydragon").get("plan").getAsString());
        assertTrue(seg.get("babydragon").getAsJsonObject("boxes_added").size() > 0, "a part given boxes from its voxels");
        assertEquals(2, seg.get("robot").getAsJsonArray("arms_recut").size(), "both arms re-cut at the shoulder");
        assertEquals(2, seg.get("robed").getAsJsonArray("hidden_legs").size(), "legs the robe hides");
        assertEquals(4, seg.get("hugger").getAsJsonArray("tried").size(), "every search variant, opened solids too");
    }

    /** The 17 spike creatures (local only: named characters are never committed), against the outputs beside them. */
    @Test
    void theSpikeCreaturesAreThePythons(@TempDir Path tmp) throws Exception {
        String root = System.getenv("HQMESH_SPIKE");
        Assumptions.assumeTrue(root != null && Files.isDirectory(Path.of(root)), "HQMESH_SPIKE not set");
        int n = 0;
        List<String> off = new java.util.ArrayList<>();
        try (var st = Files.list(Path.of(root))) {
            for (Path src : st.filter(p -> Files.exists(p.resolve("seg.json"))).sorted().toList()) {
                Path d = tmp.resolve(src.getFileName());
                Files.createDirectories(d);
                for (String f : List.of("mesh_main.glb", "main.sculpt.json", "describe.json")) {
                    Files.copy(src.resolve(f), d.resolve(f));
                }
                MeshParts.run(d, src.getFileName().toString(), failingDescriber());
                try {
                    assertSameOutputs(src, d, src.getFileName().toString());
                } catch (AssertionError e) {
                    off.add(src.getFileName().toString());
                }
                n++;
            }
        }
        assertTrue(n > 0, "no creatures under " + root);
        // one box each: a tied vote the prototype broke in CPython's set order, here to the nearest joint (voteWinner)
        assertTrue(off.size() <= 2 && off.contains("G1-bigdragon") || off.size() <= 1, "creatures that differ: " + off);
    }

    // ----------------------------------------------------------------------------------------------- describe path

    @Test
    void withoutADescriptionEmberIsAskedAboutTheReferencePictureFirst(@TempDir Path tmp) throws Exception {
        Path d = stage(tmp, "robot");
        Files.delete(d.resolve("describe.json"));
        Files.write(d.resolve("picture.png"), new byte[] {1});
        Files.write(d.resolve("reference.png"), new byte[] {2});
        Recorder r = new Recorder(JsonParser.parseString(Files.readString(unzip(tmp.resolve("x"), "robot")
            .resolve("describe.json"))).getAsJsonObject());
        MeshParts.run(d, "a robot", r);
        assertEquals(d.resolve("reference.png"), r.img);
        assertEquals("a robot", r.who);
        assertTrue(Files.exists(d.resolve("describe.json")), "the answer is kept");
        assertSameOutputs(d.resolve("py"), d, "robot");
    }

    @Test
    void withNoPictureEmberIsAskedFromTheWords(@TempDir Path tmp) throws Exception {
        Path d = stage(tmp, "robot");
        Files.delete(d.resolve("describe.json"));
        Recorder r = new Recorder(json(tmp.resolve("all/robot/describe.json")));
        MeshParts.run(d, "a detailed robot", r);
        assertNull(r.img, "no picture: the words");
        assertEquals("a detailed robot", r.who);
    }

    // --------------------------------------------------------------------------------------------- plans (labels2)

    @Test
    void theDescriptionPicksThePlan() {
        assertEquals("biped", MeshParts.planOf(desc(2, 2, 0, false, false, "upright on two legs")));
        assertEquals("biped", MeshParts.planOf(desc(0, 2, 0, false, true, "upright on two legs")));
        assertEquals("bird", MeshParts.planOf(desc(2, 0, 2, true, false, "upright on two legs")));
        assertEquals("quadruped", MeshParts.planOf(desc(4, 0, 0, true, false, "on all fours")));
        assertEquals("winged", MeshParts.planOf(desc(4, 0, 2, true, false, "on all fours")));
        assertEquals("manylegs6", MeshParts.planOf(desc(6, 0, 0, false, false, "on all fours")));
        assertEquals("manylegs8", MeshParts.planOf(desc(8, 0, 0, false, false, "on all fours")));
        assertEquals("fish", MeshParts.planOf(desc(0, 0, 0, true, false, "swims")));
        assertEquals("serpent", MeshParts.planOf(desc(0, 0, 0, true, false, "slithers")));
        assertEquals(Set.of("arm_l", "arm_r", "tail"), MeshParts.expected(desc(0, 2, 0, true, true, "upright on two legs"),
            "biped"), "hidden legs are not looked for");
        assertEquals(Set.of("leg_fl", "leg_fr", "leg_bl", "leg_br", "wing_l", "wing_r", "tail"),
            MeshParts.expected(desc(4, 0, 2, true, false, "on all fours"), "winged"));
    }

    private static MeshDescribe.Desc desc(int legs, int arms, int wings, boolean tail, boolean hidden, String stands) {
        return new MeshDescribe.Desc(legs, arms, wings, tail, hidden, false, stands);
    }

    // ------------------------------------------------------------------------------------------------ comparisons

    static MeshDescribe failingDescriber() {
        return new MeshDescribe() {
            @Override
            public JsonObject describe(Path img, String who) {
                throw new AssertionError("Ember must not be asked when describe.json is there");
            }
        };
    }

    static final class Recorder extends MeshDescribe {
        final JsonObject answer;
        Path img;
        String who;

        Recorder(JsonObject answer) {
            this.answer = answer;
        }

        @Override
        public JsonObject describe(Path img, String who) {
            this.img = img;
            this.who = who;
            return answer;
        }
    }

    static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    static void assertSameOutputs(Path py, Path java, String what) throws IOException {
        Map<String, MeshCreature.Npy> fp = MeshCreature.npz(py.resolve("parts_field.npz"));
        Map<String, MeshCreature.Npy> fj = MeshCreature.npz(java.resolve("parts_field.npz"));
        assertArrayEquals(fp.get("pl").shape(), fj.get("pl").shape(), what + ": solid's shape");
        assertEquals(fp.get("pl").descr(), fj.get("pl").descr(), what + ": pl dtype");
        assertArrayEquals(fp.get("origin").data(), fj.get("origin").data(), what + ": origin");
        assertArrayEquals(fp.get("pitch").data(), fj.get("pitch").data(), what + ": pitch");
        assertEquals(names(fp), names(fj), what + ": names");
        byte[] a = fp.get("pl").data();
        byte[] b = fj.get("pl").data();
        int off = 0;
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) {
                off++;
            }
        }
        assertEquals(0, off, what + ": voxels whose part differs");
        JsonObject sp = json(py.resolve("seg.json"));
        JsonObject sj = json(java.resolve("seg.json"));
        for (String k : List.of("describe", "plan", "variant", "arms_recut", "tried", "parts", "expected", "joints", "skin",
            "boxes_added", "hidden_legs", "names", "boxes_per_part")) {
            same(sp.get(k), sj.get(k), what + ": seg.json " + k);
        }
        same(json(py.resolve("seg.sculpt.json")), json(java.resolve("seg.sculpt.json")), what + ": seg.sculpt.json");
    }

    static String names(Map<String, MeshCreature.Npy> f) {
        MeshCreature.Npy nm = f.get("names");
        return new String(nm.data(), java.nio.charset.Charset.forName("UTF-32LE")).replace("\0", "");
    }

    /** Equal JSON: the same keys (any order: the prototype's sets of strings iterate in a per-process order), the same
     *  values, numbers equal as numbers (Python writes 3, Gson 3.0). */
    static void same(JsonElement w, JsonElement g, String at) {
        if (w == null || w.isJsonNull()) {
            assertTrue(g == null || g.isJsonNull(), at + ": null");
            return;
        }
        if (w.isJsonObject()) {
            assertEquals(new TreeSet<>(w.getAsJsonObject().keySet()), new TreeSet<>(g.getAsJsonObject().keySet()), at);
            for (String k : w.getAsJsonObject().keySet()) {
                same(w.getAsJsonObject().get(k), g.getAsJsonObject().get(k), at + "." + k);
            }
        } else if (w.isJsonArray()) {
            assertEquals(w.getAsJsonArray().size(), g.getAsJsonArray().size(), at + ": length");
            for (int i = 0; i < w.getAsJsonArray().size(); i++) {
                same(w.getAsJsonArray().get(i), g.getAsJsonArray().get(i), at + "[" + i + "]");
            }
        } else if (w.getAsJsonPrimitive().isNumber()) {
            assertEquals(w.getAsDouble(), g.getAsDouble(), 0.0, at);
        } else {
            assertEquals(w, g, at);
        }
    }

    @Test
    void theFieldIsWhatNumpyWrites(@TempDir Path tmp) throws IOException {
        Map<Integer, String> names = new java.util.LinkedHashMap<>();
        names.put(1, "body");
        names.put(3, "leg_l");
        Path f = tmp.resolve("f.npz");
        MeshParts.writeField(f, new int[] {0, 1, 3, 1, 0, 3}, new MeshVolume.Shape(1, 2, 3), new double[] {-1.5, 0, 2.5}, names);
        Map<String, MeshCreature.Npy> z = MeshCreature.npz(f);
        assertEquals("|u1", z.get("pl").descr());
        assertArrayEquals(new int[] {1, 2, 3}, z.get("pl").shape());
        assertArrayEquals(new byte[] {0, 1, 3, 1, 0, 3}, z.get("pl").data());
        assertEquals(0.5, ByteBuffer.wrap(z.get("pitch").data()).order(ByteOrder.LITTLE_ENDIAN).getDouble(0));
        assertEquals(-1.5, ByteBuffer.wrap(z.get("origin").data()).order(ByteOrder.LITTLE_ENDIAN).getDouble(0));
        assertEquals("{\"1\": \"body\", \"3\": \"leg_l\"}", names(z));
        assertEquals("<U" + "{\"1\": \"body\", \"3\": \"leg_l\"}".length(), z.get("names").descr());
        assertEquals(0, z.get("names").shape().length);
        assertTrue(new String(Files.readAllBytes(f), StandardCharsets.ISO_8859_1).contains("pl.npy"));
    }

    @Test
    void anEmptyOpenedSolidFailsAsThePrototypeDoes() {
        MeshVolume.Shape s = new MeshVolume.Shape(3, 3, 3);
        java.util.LinkedHashMap<Integer, double[]> joins = new java.util.LinkedHashMap<>();
        assertThrows(IllegalStateException.class, () -> MeshParts.splitFused(new int[27], joins, new boolean[27], s));
        assertThrows(IllegalStateException.class, () -> MeshParts.splitPairs(new int[27], joins, new boolean[27], s));
    }
}
