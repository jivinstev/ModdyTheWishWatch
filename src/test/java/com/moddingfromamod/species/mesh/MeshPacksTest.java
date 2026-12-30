package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The J3 pack built in Java ({@link MeshPacks}) is the prototype's ({@code j3pack.build}) exactly, on two real unnamed
 * creatures (a wolf and a fox, made 2026-12-23): the atlas pixel for pixel, every JSON value for value. Each fixture zip
 * holds the triangles step's result ({@code <id>_creature.json}) and what the Python made from it.
 *
 * <p>The J4 maps are Java's own since 2026-12-24 (a vertex table at 12 bits and a k-means palette; the prototype's were
 * 6-bit corners and the 64 most used colours), so they are checked by READING them back as the shader does: every
 * triangle once, its corners within half a step of the creature's, corners it shares with a neighbour one entry, every
 * map within its 128 x 128 pixels, and everything else in the file as the prototype wrote it.
 */
class MeshPacksTest {

    static Path fixtures() {
        return MeshShaderPackTest.repo().resolve("src/test/resources/mesh/packs");
    }

    static Map<Integer, Integer> mapColours() throws IOException {
        JsonObject base = JsonParser.parseString(Files.readString(fixtures().resolve("mapcolor.json"))).getAsJsonObject()
                .getAsJsonObject("base");
        Map<Integer, Integer> m = new HashMap<>();
        base.entrySet().forEach(e -> m.put(Integer.parseInt(e.getKey()), e.getValue().getAsInt()));
        return m;
    }

    /** Unzip a fixture: the creature into {@code in}, the Python's outputs into {@code expected}. */
    static void unzip(String id, Path in, Path expected) throws IOException {
        try (ZipFile z = new ZipFile(fixtures().resolve(id + ".zip").toFile())) {
            for (ZipEntry e : java.util.Collections.list(z.entries())) {
                if (e.isDirectory()) {
                    continue;
                }
                Path to = (e.getName().endsWith("_creature.json") ? in : expected).resolve(e.getName());
                Files.createDirectories(to.getParent());
                Files.write(to, z.getInputStream(e).readAllBytes());
            }
        }
    }

    @Test
    void theWolfIsThePrototypes(@TempDir Path tmp) throws IOException {
        same("realistic_wolf", tmp);
    }

    @Test
    void theFoxIsThePrototypes(@TempDir Path tmp) throws IOException {
        same("fox_hq1", tmp);
    }

    static void same(String id, Path tmp) throws IOException {
        Path in = tmp.resolve("in");
        Path exp = tmp.resolve("expected");
        unzip(id, in, exp);
        MeshPacks.Result r = MeshPacks.build(in, id, mapColours());
        assertTrue(r.triangles() > 1000, id + ": " + r);
        // J4: everything but the maps as the prototype wrote it; the maps read back as the shader reads them
        JsonObject a = json(in.resolve(id + "_j4.json"));
        JsonObject b = json(exp.resolve(id + "_j4.json"));
        JsonObject a2 = a.deepCopy();
        JsonObject b2 = b.deepCopy();
        a2.remove("maps");
        b2.remove("maps");
        sameJson(b2, a2, id + "_j4.json");
        readBack(id, MeshPacks.read(in.resolve(id + "_creature.json")), a);
        // J3: the info, the models and items, the atlas
        sameJson(json(exp.resolve(id + ".json")), json(in.resolve(id + ".json")), id + ".json");
        Path ej3 = exp.resolve("j3pack/assets/j3");
        Path aj3 = in.resolve("j3pack/assets/j3");
        try (Stream<Path> w = Files.walk(ej3)) {
            for (Path f : w.filter(Files::isRegularFile).toList()) {
                Path g = aj3.resolve(ej3.relativize(f).toString());
                assertTrue(Files.isRegularFile(g), "missing " + g);
                if (f.toString().endsWith(".json")) {
                    sameJson(json(f), json(g), ej3.relativize(f).toString());
                } else {
                    samePixels(f, g);
                }
            }
        }
        try (Stream<Path> w = Files.walk(aj3)) {
            assertEquals(count(ej3), w.filter(Files::isRegularFile).count(), id + ": the J3 file count");
        }
    }

    /** One map's values (0..63): colour id {@code ids[v]} is value v. */
    static int[] values(JsonObject j4, int m) {
        int[] inv = new int[256];
        java.util.Arrays.fill(inv, -1);
        var ids = j4.getAsJsonArray("ids");
        for (int v = 0; v < ids.size(); v++) {
            inv[ids.get(v).getAsInt()] = v;
        }
        byte[] raw = java.util.Base64.getDecoder().decode(j4.getAsJsonArray("maps").get(m).getAsString());
        int[] px = new int[raw.length];
        for (int i = 0; i < raw.length; i++) {
            px[i] = inv[raw[i] & 255];
            assertTrue(px[i] >= 0, "map " + m + " pixel " + i + " is no code colour");
        }
        return px;
    }

    static int n2(int[] px, int i) {
        return px[i] + 64 * px[i + 1];
    }

    /**
     * Read every map as the shader does (rendertype_text.fsh: segments, their trees, each leaf's block of corners and
     * triangles) and match each triangle to the creature's.
     */
    static void readBack(String id, MeshPacks.Creature c, JsonObject j4) {
        int T = c.tri().length;
        int[] seen = new int[T];
        double worstCorner = 0;
        double colourSum = 0;
        double colourWorst = 0;
        int maps = j4.getAsJsonArray("maps").size();
        for (int m = 0; m < maps; m++) {
            int[] px = values(j4, m);
            assertEquals(128 * 128, px.length, id + " map " + m + " size");
            int nseg = px[6];
            assertTrue(nseg >= 1 && nseg <= 4, id + " map " + m + ": " + nseg + " segments");
            int tri0 = n2(px, 13) + 4096 * px[15];
            assertTrue(tri0 >= MeshPacks.NODE0, id + " map " + m + ": leaf blocks at " + tri0);
            assertEquals(MeshPacks.FORMAT, px[MeshPacks.FORMAT_AT], id + " map " + m + ": format");
            for (int s = 0; s < nseg; s++) {
                int base = 100 + 20 * s;
                String part = c.parts().get(px[base]);
                double[] lo = new double[3];
                double[] ext = new double[3];
                for (int k = 0; k < 3; k++) {
                    lo[k] = (n2(px, base + 2 + 2 * k) - 2048) / 256.0;
                    ext[k] = n2(px, base + 8 + 2 * k) / 256.0;
                }
                int n0 = n2(px, base + 14);
                int n1 = n2(px, base + 16);
                for (int nd = n0; nd < n1; nd++) {
                    int a = MeshPacks.NODE0 + MeshPacks.NODE_PX * nd;
                    int skip = n2(px, a + 7);
                    assertTrue(skip > nd && skip <= n1, id + " map " + m + " node " + nd + " skips to " + skip);
                    int cnt = px[a + 9] & 15;
                    if (cnt == 0) {
                        continue;
                    }
                    assertTrue(cnt <= MeshPacks.LEAF, id + " map " + m + " node " + nd + ": " + cnt + " triangles");
                    int blk = tri0 + n2(px, a + 10) + 4096 * (px[a + 9] >> 4);
                    int nv = px[blk];
                    int vs = MeshPacks.VTX_PX + (part.equals("body") ? 0 : 1);
                    int tb = blk + 1 + vs * nv;
                    assertTrue(nv >= 3 && tb + MeshPacks.TRI_PX * cnt <= px.length,
                            id + " map " + m + " node " + nd + ": a block of " + nv + " corners at " + blk);
                    for (int j = 0; j < cnt; j++) {
                        int t = tb + MeshPacks.TRI_PX * j;
                        int[] corner = {px[t] & 15, (px[t] >> 4) | ((px[t + 1] & 3) << 2), px[t + 1] >> 2};
                        double[][] got = new double[3][3];
                        for (int q = 0; q < 3; q++) {
                            assertTrue(corner[q] < nv, id + " map " + m + " node " + nd + ": corner " + corner[q] + " of " + nv);
                            int va = blk + 1 + vs * corner[q];
                            for (int k = 0; k < 3; k++) {
                                got[q][k] = lo[k] + n2(px, va + 2 * k) / 4095.0 * ext[k];
                            }
                        }
                        int match = match(c, part, got, ext, seen);
                        if (match < 0) {
                            double bestD = 1e9;
                            int bestT = -1;
                            for (int tt = 0; tt < T; tt++) {
                                double d = 0;
                                for (int q = 0; q < 3; q++) {
                                    for (int k = 0; k < 3; k++) {
                                        d = Math.max(d, Math.abs(got[q][k] - c.v(tt, q)[k]));
                                    }
                                }
                                if (d < bestD) {
                                    bestD = d;
                                    bestT = tt;
                                }
                            }
                            fail(id + " map " + m + ": a triangle of " + part + " matches none of the creature's; nearest "
                                    + bestT + " (" + c.disp()[bestT] + ", seen " + seen[bestT] + ") is " + bestD
                                    + " off; step " + ext[0] / 4095.0);
                        }
                        seen[match]++;
                        for (int q = 0; q < 3; q++) {
                            for (int k = 0; k < 3; k++) {
                                worstCorner = Math.max(worstCorner, Math.abs(got[q][k] - c.v(match, q)[k]));
                            }
                        }
                        int ci = px[t + 2];
                        double e = 0;
                        for (int k = 0; k < 3; k++) {
                            double d = px[260 + 3 * ci + k] * 4 - c.cols()[match][k];
                            e += d * d;
                        }
                        colourSum += Math.sqrt(e);
                        colourWorst = Math.max(colourWorst, Math.sqrt(e));
                    }
                }
            }
        }
        for (int t = 0; t < T; t++) {
            assertEquals(1, seen[t], id + ": triangle " + t + " drawn " + seen[t] + " times");
        }
        // 12 bits across a box under 4 blocks: a quarter of a millimetre at most (the 6-bit corners were up to 3 cm off)
        assertTrue(worstCorner < 0.0006, id + ": a corner " + worstCorner + " blocks from the creature's");
        // the palette: 64 k-means colours at 6 bits a channel. Measured 2026-12-24 (see the assertion message)
        assertTrue(colourSum / T < 12 && colourWorst < 64, id + ": colour off by " + colourSum / T + " on average, "
                + colourWorst + " at worst");
    }

    /** The creature triangle of {@code part} whose corners, in order, are within half a 12-bit step of {@code got}. */
    static int match(MeshPacks.Creature c, String part, double[][] got, double[] ext, int[] seen) {
        for (int t = 0; t < c.tri().length; t++) {
            if (!c.disp()[t].equals(part) || seen[t] > 0) {          // a twin triangle: the next one
                continue;
            }
            boolean ok = true;
            for (int q = 0; q < 3 && ok; q++) {
                for (int k = 0; k < 3 && ok; k++) {
                    ok = Math.abs(got[q][k] - c.v(t, q)[k]) <= ext[k] / 4095.0 * 0.5 + 1e-6;
                }
            }
            if (ok) {
                return t;
            }
        }
        return -1;
    }

    static long count(Path d) throws IOException {
        try (Stream<Path> w = Files.walk(d)) {
            return w.filter(Files::isRegularFile).count();
        }
    }

    static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    /** JSON equal value for value: numbers compared as doubles (Python writes 0.0 where Gson writes 0). */
    static void sameJson(JsonElement want, JsonElement got, String where) {
        if (want.isJsonObject()) {
            assertTrue(got.isJsonObject(), where);
            assertEquals(want.getAsJsonObject().keySet(), got.getAsJsonObject().keySet(), where + " keys");
            for (String k : want.getAsJsonObject().keySet()) {
                sameJson(want.getAsJsonObject().get(k), got.getAsJsonObject().get(k), where + "." + k);
            }
        } else if (want.isJsonArray()) {
            assertTrue(got.isJsonArray(), where);
            assertEquals(want.getAsJsonArray().size(), got.getAsJsonArray().size(), where + " length");
            for (int i = 0; i < want.getAsJsonArray().size(); i++) {
                sameJson(want.getAsJsonArray().get(i), got.getAsJsonArray().get(i), where + "[" + i + "]");
            }
        } else if (want.isJsonPrimitive() && want.getAsJsonPrimitive().isNumber()) {
            assertEquals(want.getAsDouble(), got.getAsDouble(), 0.0, where);
        } else {
            assertEquals(want, got, where);
        }
    }

    /** {@link #sameJson} with numbers equal within {@code tol}. */
    static void sameJsonNear(JsonElement want, JsonElement got, String where, double tol) {
        if (want.isJsonObject()) {
            assertTrue(got.isJsonObject(), where);
            assertEquals(want.getAsJsonObject().keySet(), got.getAsJsonObject().keySet(), where + " keys");
            for (String k : want.getAsJsonObject().keySet()) {
                sameJsonNear(want.getAsJsonObject().get(k), got.getAsJsonObject().get(k), where + "." + k, tol);
            }
        } else if (want.isJsonArray()) {
            assertTrue(got.isJsonArray(), where);
            assertEquals(want.getAsJsonArray().size(), got.getAsJsonArray().size(), where + " length");
            for (int i = 0; i < want.getAsJsonArray().size(); i++) {
                sameJsonNear(want.getAsJsonArray().get(i), got.getAsJsonArray().get(i), where + "[" + i + "]", tol);
            }
        } else if (want.isJsonPrimitive() && want.getAsJsonPrimitive().isNumber()) {
            assertEquals(want.getAsDouble(), got.getAsDouble(), tol, where);
        } else {
            assertEquals(want, got, where);
        }
    }

    static void samePixels(Path want, Path got) throws IOException {
        BufferedImage a = javax.imageio.ImageIO.read(want.toFile());
        BufferedImage b = javax.imageio.ImageIO.read(got.toFile());
        assertEquals(a.getWidth(), b.getWidth(), want + " width");
        assertEquals(a.getHeight(), b.getHeight(), want + " height");
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    fail(want.getFileName() + " differs first at (" + x + ", " + y + "): python "
                            + Integer.toHexString(a.getRGB(x, y)) + ", java " + Integer.toHexString(b.getRGB(x, y)));
                }
            }
        }
    }

    @Test
    void halfIsRoundedToEvenAsPythonDoes() {
        assertEquals(List.of(0, 2048), List.of(MeshPacks.enc(-8.0 + 0.5 / 4096)[1], MeshPacks.enc(-7.5)[0] << 8
                | MeshPacks.enc(-7.5)[1]));
        assertEquals(2, MeshPacks.q7(2.5, 0, 63, 0));                // np.round(2.5) == 2
        assertEquals(4, MeshPacks.q7(3.5, 0, 63, 0));                // np.round(3.5) == 4
    }
}
