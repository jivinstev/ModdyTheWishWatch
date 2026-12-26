package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

/**
 * The detailed creatures' shader pack: only our sections ship, added to each client's OWN vanilla shaders. The
 * fixtures under {@code shaderpatch/} are stand-ins written for this test with the shape each patch needs (Mojang's
 * shaders are never committed); the J3 26.x expected outputs are what the patch made of them, held byte for byte. The
 * real 1.21.8 shaders are read from the game on the test classpath, and {@code MESH_VANILLA_DIR} (a folder of
 * {@code <version>/item.vsh|fsh, text.vsh|fsh} fetched with {@link MeshShaderPack#fetch}) checks the 26.x ones.
 */
class MeshShaderPackTest {

    static final Path FIX = Path.of("src/test/resources/mesh/shaderpatch");

    /** The repository root (Gradle runs the tests there). */
    static Path repo() {
        return Path.of("").toAbsolutePath();
    }

    static MeshShaderPack.Vanilla standIn(String v) throws IOException {
        Path d = FIX.resolve(v);
        String iv = Files.readString(d.resolve("item.vsh"));
        String ifs = Files.readString(d.resolve("item.fsh"));
        String tv = Files.isRegularFile(d.resolve("text.vsh")) ? Files.readString(d.resolve("text.vsh")) : "";
        String tf = Files.isRegularFile(d.resolve("text.fsh")) ? Files.readString(d.resolve("text.fsh")) : "";
        return new MeshShaderPack.Vanilla(iv, ifs, tv, tf);
    }

    static MeshShaderPack.Dialect dialect(String v) {
        return MeshShaderPack.dialect(v);
    }

    @Test
    void the26xJ3PatchIsHeldByteForByte() throws IOException {
        String j3 = MeshShaderPack.ours("j3.glsl");
        for (String v : List.of("26.2", "26.3")) {
            Path d = FIX.resolve(v);
            String[] p = MeshShaderPack.patchJ3(Files.readString(d.resolve("item.vsh")),
                    Files.readString(d.resolve("item.fsh")), j3, dialect(v));
            assertEquals(Files.readString(d.resolve("expected/item.vsh")), p[0], v + " vertex");
            assertEquals(Files.readString(d.resolve("expected/item.fsh")), p[1], v + " fragment");
        }
    }

    @Test
    void j3OnTheBaseLightsTheMeshWithTheLightMapAndHasNoOverlay() throws IOException {
        MeshShaderPack.Vanilla v = standIn("1.21.8");
        String[] p = MeshShaderPack.patchJ3(v.itemV(), v.itemF(), MeshShaderPack.ours("j3.glsl"), MeshShaderPack.BASE);
        assertTrue(p[0].contains("vertexColor = col * texelFetch(Sampler2, UV2 / 16, 0);"), p[0]);
        assertTrue(!p[0].contains("overlayColor"), "1.21.8's item shader has no overlay colour");
        assertTrue(p[0].contains("#moj_import <minecraft:globals.glsl>"));
        assertTrue(p[0].indexOf("void main() {\n    vanillaMain();") > p[0].indexOf("void vanillaMain() {"));
        assertTrue(p[1].contains("flat in int isMesh;"));
        assertTrue(p[1].contains("(isMesh == 1 ? vec4(1.0) : texture(Sampler0, texCoord0)) * vertexColor"), p[1]);
    }

    @Test
    void aChangedVanillaShaderIsRefusedNotGuessed() throws IOException {
        String j3 = MeshShaderPack.ours("j3.glsl");
        assertThrows(IllegalArgumentException.class, () -> MeshShaderPack.patchJ3("void main() {}\nin vec3 Position;",
                "in vec2 t;\nvoid main() {}", j3, dialect("26.2")));
        assertThrows(IllegalArgumentException.class, () -> MeshShaderPack.patchJ4("in vec3 Position;\n",
                "void main() {}\n", MeshShaderPack.ours("j4.vsh.glsl"), MeshShaderPack.ours("j4.fsh.glsl"),
                MeshShaderPack.BASE), "no main to rename");
    }

    /** The varyings one side declares, by name, with their location ("" when the dialect has none). */
    static Map<String, String> varyings(String shader, String dir) {
        Map<String, String> out = new LinkedHashMap<>();
        Matcher m = Pattern.compile("(?m)^(layout\\(location = (\\d+)\\) )?flat " + dir + " \\w+ (\\w+)").matcher(shader);
        while (m.find()) {
            out.put(m.group(3), m.group(2) == null ? "" : m.group(2));
        }
        return out;
    }

    /** Every J4 patch: vanilla first, our sections behind the world guard, the two sides agreeing. */
    static void assertJ4(String[] p, MeshShaderPack.Dialect d, String what) {
        String v = p[0];
        String f = p[1];
        for (String s : List.of(v, f)) {
            assertEquals(1, count(s, "void vanillaMain() {"), what + ": vanilla's main renamed once");
            assertEquals(1, count(s, "void main() {"), what + ": one main");
        }
        assertTrue(v.contains("void main() {\n    vanillaMain();\n#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)\n"),
                what + ": the vertex runs vanilla first");
        assertTrue(v.contains("mLight = " + d.light() + ";"), what + ": the dialect's light-map read");
        assertTrue(!v.contains("J4_LIGHT"), what);
        assertEquals(varyings(v, "out"), varyings(f, "in"), what + ": the two halves' varyings");
        assertEquals(7, varyings(v, "out").size(), what);
        if (d.locations()) {
            assertEquals(List.of("4", "5", "6", "7", "8", "24", "28"), List.copyOf(varyings(v, "out").values()), what);
        }
        String inc = d.include() ? "#include" : "#moj_import";
        String other = d.include() ? "#moj_import" : "#include";
        assertTrue(!(v + f).contains(other + " <"), what + ": imports in the dialect's own spelling");
        assertTrue(f.contains(inc + " <minecraft:globals.glsl>") && f.contains(inc + " <minecraft:projection.glsl>"),
                what + ": the fragment imports what the ray-cast reads");
        // a shader that writes gl_FragDepth on one path must write it on every path
        int main = f.indexOf("void main() {");
        String mainBody = f.substring(main);
        assertTrue(mainBody.indexOf("gl_FragDepth = gl_FragCoord.z;") < mainBody.indexOf("meshMain();"),
                what + ": the rasterised depth is passed on before anything else");
        assertTrue(mainBody.contains("vanillaMain();"), what);
        for (String s : List.of(v, f)) {
            assertEquals(count(s, "#if"), count(s, "#endif"), what + ": balanced #if blocks");
        }
    }

    static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) {
            n++;
        }
        return n;
    }

    @Test
    void j4IsAddedToEveryDialectsTextShader() throws IOException {
        String jv = MeshShaderPack.ours("j4.vsh.glsl");
        String jf = MeshShaderPack.ours("j4.fsh.glsl");
        for (String ver : List.of("1.21.8", "26.2", "26.3")) {
            MeshShaderPack.Vanilla v = standIn(ver);
            MeshShaderPack.Dialect d = dialect(ver);
            assertJ4(MeshShaderPack.patchJ4(v.textV(), v.textF(), jv, jf, d), d, ver);
        }
    }

    @Test
    void anImportVanillaAlreadyMakesIsNotMadeTwice() throws IOException {
        MeshShaderPack.Vanilla v = standIn("1.21.8");
        String[] p = MeshShaderPack.patchJ4(v.textV(), v.textF(), MeshShaderPack.ours("j4.vsh.glsl"),
                MeshShaderPack.ours("j4.fsh.glsl"), MeshShaderPack.BASE);
        assertEquals(1, count(p[0], "<minecraft:projection.glsl>"));
        assertEquals(1, count(p[1], "<minecraft:fog.glsl>"));
        assertEquals(1, count(p[0], "uniform sampler2D Sampler0;"), "the vertex half reads the map");
        assertEquals(1, count(p[1], "uniform sampler2D Sampler0;"), "the fragment's own, not a second");
    }

    /** The game on the test classpath is 1.21.8: its own shaders take both patches (what single-player does). */
    @Test
    void theInstalledGamesOwnShadersTakeBothPatches() throws IOException {
        MeshShaderPack.Dialect d = MeshShaderPack.BASE;
        String iv = game(d.item() + ".vsh");
        String ifs = game(d.item() + ".fsh");
        String tv = game(d.text() + ".vsh");
        String tf = game(d.text() + ".fsh");
        String[] j3 = MeshShaderPack.patchJ3(iv, ifs, MeshShaderPack.ours("j3.glsl"), d);
        assertTrue(j3[0].contains("vanillaMain();") && j3[1].contains("isMesh == 1"));
        assertJ4(MeshShaderPack.patchJ4(tv, tf, MeshShaderPack.ours("j4.vsh.glsl"), MeshShaderPack.ours("j4.fsh.glsl"),
                d), d, "the game's 1.21.8");
    }

    static String game(String file) throws IOException {
        try (InputStream in = MeshShaderPackTest.class.getResourceAsStream("/assets/minecraft/shaders/core/" + file)) {
            if (in == null) {
                throw new AssertionError("the game's shaders/core/" + file + " is not on the test classpath");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Dev only: the 26.x clients' real shaders, fetched into MESH_VANILLA_DIR/<version>/. */
    @Test
    @EnabledIfEnvironmentVariable(named = "MESH_VANILLA_DIR", matches = ".+")
    void theRealNewerClientsShadersTakeBothPatches() throws IOException {
        Path dir = Path.of(System.getenv("MESH_VANILLA_DIR"));
        for (MeshShaderPack.Dialect d : MeshShaderPack.NEWER) {
            MeshShaderPack.Vanilla v = MeshShaderPack.Vanilla.read(dir.resolve(d.version()));
            assertTrue(v != null, "no " + d.version() + " in " + dir);
            String[] j3 = MeshShaderPack.patchJ3(v.itemV(), v.itemF(), MeshShaderPack.ours("j3.glsl"), d);
            assertTrue(j3[0].contains("vanillaMain();"));
            assertJ4(MeshShaderPack.patchJ4(v.textV(), v.textF(), MeshShaderPack.ours("j4.vsh.glsl"),
                    MeshShaderPack.ours("j4.fsh.glsl"), d), d, d.version());
        }
    }

    @Test
    void theBuiltPackHasEveryClientsShaders(@TempDir Path tmp) throws IOException {
        Map<String, MeshShaderPack.Vanilla> found = new LinkedHashMap<>();
        for (String v : List.of("1.21.8", "26.2", "26.3")) {
            found.put(v, standIn(v));
        }
        Path out = tmp.resolve("shaders");
        Files.createDirectories(out);
        Files.writeString(out.resolve("stale.txt"), "from an older build");
        MeshShaderPack.Built b = MeshShaderPack.build(out, found);
        assertEquals(List.of(), b.missing());
        assertTrue(Files.isRegularFile(out.resolve("pack.mcmeta")));
        for (MeshShaderPack.Dialect d : MeshShaderPack.ALL) {
            for (String f : List.of(d.item() + ".vsh", d.item() + ".fsh", d.text() + ".vsh", d.text() + ".fsh")) {
                assertTrue(Files.isRegularFile(out.resolve(d.path(f))), d.path(f));
            }
        }
        String meta = Files.readString(out.resolve("pack.mcmeta"));
        for (MeshShaderPack.Dialect d : MeshShaderPack.NEWER) {
            assertTrue(meta.contains("\"directory\": \"" + d.overlay() + "\""), d.overlay());
        }
        assertTrue(!Files.exists(out.resolve("stale.txt")), "a build replaces the old pack whole");
        assertTrue(!Files.exists(tmp.resolve("shaders.part")));
    }

    @Test
    void aMissingClientIsNamed(@TempDir Path tmp) throws IOException {
        MeshShaderPack.Built b = MeshShaderPack.build(tmp.resolve("shaders"), Map.of("1.21.8", standIn("1.21.8")));
        assertEquals(List.of("26.2", "26.3"), b.missing());
        assertTrue(Files.isRegularFile(b.pack().resolve("pack.mcmeta")));
        assertTrue(Files.isRegularFile(b.pack().resolve(MeshShaderPack.BASE.path("rendertype_text.fsh"))));
    }

    @Test
    void everyNewerClientHasADialectAndAnOlder121IsTheBase() {
        assertEquals(MeshShaderPack.BASE, MeshShaderPack.dialect("1.21.8"));
        assertEquals(MeshShaderPack.BASE, MeshShaderPack.dialect("1.21.11"));
        assertEquals("v26_3", MeshShaderPack.dialect("26.3").overlay());
        assertEquals(null, MeshShaderPack.dialect("27.1"));
    }

    @Test
    void ourFilesHoldOnlyOurSections() throws IOException {
        for (String f : List.of("j3.glsl", "j4.vsh.glsl", "j4.fsh.glsl")) {
            String s = MeshShaderPack.ours(f);
            assertTrue(!s.contains("void main()"), f + ": a vanilla main does not belong in our sections");
            assertTrue(!s.contains("#version"), f);
        }
        List<String> sections = new ArrayList<>(List.of(
                MeshShaderPack.section(MeshShaderPack.ours("j3.glsl"), "helpers"),
                MeshShaderPack.section(MeshShaderPack.ours("j4.vsh.glsl"), "body"),
                MeshShaderPack.section(MeshShaderPack.ours("j4.fsh.glsl"), "helpers")));
        for (String s : sections) {
            assertTrue(s.length() > 200);
        }
    }

    static final String[] ITEM = {MeshShaderPack.CORE + "item.vsh", MeshShaderPack.CORE + "item.fsh"};

    /** A zip as a remote file, counting the bytes a reader asks for. */
    static final class Bytes implements MeshShaderPack.Ranged {
        final byte[] all;
        long asked;

        Bytes(byte[] all) {
            this.all = all;
        }

        @Override
        public byte[] tail(int n, long[] len) {
            len[0] = all.length;
            int from = Math.max(0, all.length - n);
            asked += all.length - from;
            return java.util.Arrays.copyOfRange(all, from, all.length);
        }

        @Override
        public byte[] range(long off, int n) {
            int to = (int) Math.min(all.length, off + n);
            asked += to - off;
            return java.util.Arrays.copyOfRange(all, (int) off, to);
        }
    }

    /** A jar-shaped zip: a big file ahead of the two shaders (one deflated, one stored), and one after. */
    static byte[] jar() throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(b)) {
            java.util.Random rnd = new java.util.Random(7);
            byte[] big = new byte[400_000];
            rnd.nextBytes(big);
            z.putNextEntry(new java.util.zip.ZipEntry("net/minecraft/Big.class"));
            z.write(big);
            z.putNextEntry(new java.util.zip.ZipEntry(ITEM[0]));
            z.write("void main() { vertex }\n".repeat(50).getBytes(StandardCharsets.UTF_8));
            byte[] f = "void main() { fragment }\n".getBytes(StandardCharsets.UTF_8);
            java.util.zip.ZipEntry stored = new java.util.zip.ZipEntry(ITEM[1]);
            stored.setMethod(java.util.zip.ZipEntry.STORED);
            stored.setSize(f.length);
            java.util.zip.CRC32 c = new java.util.zip.CRC32();
            c.update(f);
            stored.setCrc(c.getValue());
            z.putNextEntry(stored);
            z.write(f);
            for (int i = 0; i < 3000; i++) {                 // a central directory longer than one tail read
                z.putNextEntry(new java.util.zip.ZipEntry("assets/minecraft/textures/block/padding_" + i + "_"
                        + "x".repeat(20) + ".png"));
                z.write(i);
            }
        }
        return b.toByteArray();
    }

    @Test
    void twoEntriesAreReadByRangesNotTheWholeJar() throws Exception {
        byte[] all = jar();
        Bytes r = new Bytes(all);
        var got = MeshShaderPack.entries(r, ITEM);
        assertEquals("void main() { vertex }\n".repeat(50), new String(got.get(ITEM[0]), StandardCharsets.UTF_8));
        assertEquals("void main() { fragment }\n", new String(got.get(ITEM[1]), StandardCharsets.UTF_8));
        assertTrue(r.asked < all.length / 2, "read " + r.asked + " of " + all.length + " bytes");
    }

    @Test
    void aCorruptEntryIsRefusedByItsCrc() throws Exception {
        byte[] all = jar();
        String find = "void main() { fragment }";            // the stored entry: its bytes sit in the jar as they are
        int at = new String(all, StandardCharsets.ISO_8859_1).indexOf(find);
        all[at] ^= 1;
        assertThrows(IOException.class, () -> MeshShaderPack.entries(new Bytes(all), ITEM));
    }

    @Test
    void aJarWithoutTheEntriesFallsBackToTheWholeJar() throws Exception {
        assertEquals(null, MeshShaderPack.entries(new Bytes(jar()), "assets/minecraft/shaders/core/nothing.vsh"));
    }

    private static int compareBytes(String a, String b) {
        byte[] x = a.getBytes(StandardCharsets.UTF_8);
        byte[] y = b.getBytes(StandardCharsets.UTF_8);
        return java.util.Arrays.compareUnsigned(x, y);
    }
}
