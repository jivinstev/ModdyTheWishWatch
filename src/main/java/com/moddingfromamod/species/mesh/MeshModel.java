package com.moddingfromamod.species.mesh;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * A detailed creature's 3D model as the triangles step starts from it: the GLB the job's mesh session made,
 * read, normalised, coloured per face, welded and smoothed. A port of the prototype's {@code trimesh24.load},
 * {@code face_colours}, {@code joined} and {@code smooth} (trimesh's loader, {@code merge_vertices} and
 * {@code filter_taubin}), held to them by {@code MeshModelTest}.
 *
 * <p>Takes the GLBs trimesh writes (the job's {@code mesh_main.glb}): triangle primitives with POSITION and TEXCOORD_0,
 * node transforms (matrix or TRS), an embedded PNG or JPEG base-colour texture.
 */
public final class MeshModel {

    /** Positions (x, y, z per vertex), triangles (3 ids each), and per-vertex UVs and the texture when it has one. */
    public static final class Mesh {
        public double[] v;
        public int[] f;
        public double[] uv;
        public BufferedImage tex;

        public int vertexCount() {
            return v.length / 3;
        }

        public int faceCount() {
            return f.length / 3;
        }
    }

    private MeshModel() {
    }

    // ------------------------------------------------------------------------------------------------------------ GLB

    /** Read a binary glTF: every mesh primitive, node transforms applied, concatenated in node order. */
    public static Mesh readGlb(Path file) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(Files.readAllBytes(file)).order(ByteOrder.LITTLE_ENDIAN);
        if (b.getInt(0) != 0x46546C67) {
            throw new IOException(file + " is not a GLB");
        }
        int jsonLen = b.getInt(12);
        JsonObject gl = JsonParser.parseString(new String(b.array(), 20, jsonLen, StandardCharsets.UTF_8)).getAsJsonObject();
        int binAt = 20 + jsonLen + 8;
        ByteBuffer bin = b.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        bin.position(binAt);
        bin = bin.slice().order(ByteOrder.LITTLE_ENDIAN);
        JsonArray nodes = gl.getAsJsonArray("nodes");
        int scene = gl.has("scene") ? gl.get("scene").getAsInt() : 0;
        JsonArray roots = gl.getAsJsonArray("scenes").get(scene).getAsJsonObject().getAsJsonArray("nodes");
        Mesh out = new Mesh();
        out.v = new double[0];
        out.f = new int[0];
        out.uv = null;
        for (var r : roots) {
            walk(gl, bin, nodes, r.getAsInt(), identity(), out);
        }
        out.tex = texture(gl, bin);
        if (out.tex == null) {
            out.uv = null;
        }
        return out;
    }

    private static double[] identity() {
        return new double[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    }

    private static void walk(JsonObject gl, ByteBuffer bin, JsonArray nodes, int n, double[] parent, Mesh out) {
        JsonObject node = nodes.get(n).getAsJsonObject();
        double[] m = mul(parent, local(node));
        if (node.has("mesh")) {
            JsonObject mesh = gl.getAsJsonArray("meshes").get(node.get("mesh").getAsInt()).getAsJsonObject();
            for (var pe : mesh.getAsJsonArray("primitives")) {
                JsonObject prim = pe.getAsJsonObject();
                if (prim.has("mode") && prim.get("mode").getAsInt() != 4) {
                    continue;
                }
                JsonObject at = prim.getAsJsonObject("attributes");
                double[] pos = floats(gl, bin, at.get("POSITION").getAsInt());
                double[] uv = at.has("TEXCOORD_0") ? floats(gl, bin, at.get("TEXCOORD_0").getAsInt()) : null;
                if (uv != null) {                       // trimesh flips glTF's V (origin top-left) to its own convention
                    for (int i = 1; i < uv.length; i += 2) {
                        uv[i] = 1.0 - uv[i];
                    }
                }
                int count = pos.length / 3;
                int[] idx;
                if (prim.has("indices")) {
                    idx = ints(gl, bin, prim.get("indices").getAsInt());
                } else {
                    idx = new int[count];
                    for (int i = 0; i < count; i++) {
                        idx[i] = i;
                    }
                }
                boolean ident = Arrays.equals(m, identity());
                for (int i = 0; i < count && !ident; i++) {
                    double x = pos[i * 3];
                    double y = pos[i * 3 + 1];
                    double z = pos[i * 3 + 2];
                    pos[i * 3] = m[0] * x + m[1] * y + m[2] * z + m[3];
                    pos[i * 3 + 1] = m[4] * x + m[5] * y + m[6] * z + m[7];
                    pos[i * 3 + 2] = m[8] * x + m[9] * y + m[10] * z + m[11];
                }
                int base = out.vertexCount();
                for (int i = 0; i < idx.length; i++) {
                    idx[i] += base;
                }
                out.v = concat(out.v, pos);
                out.f = concat(out.f, idx);
                if (uv != null) {
                    out.uv = concat(out.uv == null ? new double[base * 2] : out.uv, uv);
                } else if (out.uv != null) {
                    out.uv = concat(out.uv, new double[count * 2]);
                }
            }
        }
        if (node.has("children")) {
            for (var c : node.getAsJsonArray("children")) {
                walk(gl, bin, nodes, c.getAsInt(), m, out);
            }
        }
    }

    /** A node's own transform, row-major 4x4 (glTF stores a matrix column-major). */
    private static double[] local(JsonObject node) {
        if (node.has("matrix")) {
            JsonArray a = node.getAsJsonArray("matrix");
            double[] m = new double[16];
            for (int c = 0; c < 4; c++) {
                for (int r = 0; r < 4; r++) {
                    m[r * 4 + c] = a.get(c * 4 + r).getAsDouble();
                }
            }
            return m;
        }
        double[] t = vec(node, "translation", new double[]{0, 0, 0});
        double[] q = vec(node, "rotation", new double[]{0, 0, 0, 1});
        double[] s = vec(node, "scale", new double[]{1, 1, 1});
        double x = q[0], y = q[1], z = q[2], w = q[3];
        double[] r = {
                1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w),
                2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w),
                2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)};
        return new double[]{
                r[0] * s[0], r[1] * s[1], r[2] * s[2], t[0],
                r[3] * s[0], r[4] * s[1], r[5] * s[2], t[1],
                r[6] * s[0], r[7] * s[1], r[8] * s[2], t[2],
                0, 0, 0, 1};
    }

    private static double[] vec(JsonObject o, String k, double[] dflt) {
        if (!o.has(k)) {
            return dflt;
        }
        JsonArray a = o.getAsJsonArray(k);
        double[] v = new double[a.size()];
        for (int i = 0; i < v.length; i++) {
            v[i] = a.get(i).getAsDouble();
        }
        return v;
    }

    private static double[] mul(double[] a, double[] b) {
        double[] c = new double[16];
        for (int r = 0; r < 4; r++) {
            for (int k = 0; k < 4; k++) {
                double s = 0;
                for (int j = 0; j < 4; j++) {
                    s += a[r * 4 + j] * b[j * 4 + k];
                }
                c[r * 4 + k] = s;
            }
        }
        return c;
    }

    private static ByteBuffer view(JsonObject gl, ByteBuffer bin, JsonObject acc) {
        JsonObject bv = gl.getAsJsonArray("bufferViews").get(acc.get("bufferView").getAsInt()).getAsJsonObject();
        int off = (bv.has("byteOffset") ? bv.get("byteOffset").getAsInt() : 0)
                + (acc.has("byteOffset") ? acc.get("byteOffset").getAsInt() : 0);
        ByteBuffer d = bin.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        d.position(off);
        return d.slice().order(ByteOrder.LITTLE_ENDIAN);
    }

    private static int width(String type) {
        return switch (type) {
            case "SCALAR" -> 1;
            case "VEC2" -> 2;
            case "VEC3" -> 3;
            case "VEC4" -> 4;
            default -> throw new IllegalArgumentException("accessor type " + type);
        };
    }

    private static int stride(JsonObject gl, JsonObject acc, int natural) {
        JsonObject bv = gl.getAsJsonArray("bufferViews").get(acc.get("bufferView").getAsInt()).getAsJsonObject();
        return bv.has("byteStride") ? bv.get("byteStride").getAsInt() : natural;
    }

    /** A FLOAT accessor, widened to doubles. */
    private static double[] floats(JsonObject gl, ByteBuffer bin, int a) {
        JsonObject acc = gl.getAsJsonArray("accessors").get(a).getAsJsonObject();
        if (acc.get("componentType").getAsInt() != 5126) {
            throw new IllegalArgumentException("accessor " + a + " is not FLOAT");
        }
        int w = width(acc.get("type").getAsString());
        int n = acc.get("count").getAsInt();
        int st = stride(gl, acc, w * 4);
        ByteBuffer d = view(gl, bin, acc);
        double[] out = new double[n * w];
        for (int i = 0; i < n; i++) {
            for (int k = 0; k < w; k++) {
                out[i * w + k] = d.getFloat(i * st + k * 4);
            }
        }
        return out;
    }

    /** An index accessor (unsigned byte, short or int). */
    private static int[] ints(JsonObject gl, ByteBuffer bin, int a) {
        JsonObject acc = gl.getAsJsonArray("accessors").get(a).getAsJsonObject();
        int ct = acc.get("componentType").getAsInt();
        int n = acc.get("count").getAsInt();
        ByteBuffer d = view(gl, bin, acc);
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            out[i] = switch (ct) {
                case 5121 -> d.get(i) & 0xFF;
                case 5123 -> d.getShort(i * 2) & 0xFFFF;
                case 5125 -> d.getInt(i * 4);
                default -> throw new IllegalArgumentException("index type " + ct);
            };
        }
        return out;
    }

    /** The first material's base-colour texture (as trimesh takes it), or null. */
    private static BufferedImage texture(JsonObject gl, ByteBuffer bin) throws IOException {
        if (!gl.has("materials") || !gl.has("textures") || !gl.has("images")) {
            return null;
        }
        JsonObject mat = gl.getAsJsonArray("materials").get(0).getAsJsonObject();
        if (!mat.has("pbrMetallicRoughness")
                || !mat.getAsJsonObject("pbrMetallicRoughness").has("baseColorTexture")) {
            return null;
        }
        int ti = mat.getAsJsonObject("pbrMetallicRoughness").getAsJsonObject("baseColorTexture").get("index").getAsInt();
        int ii = gl.getAsJsonArray("textures").get(ti).getAsJsonObject().get("source").getAsInt();
        JsonObject img = gl.getAsJsonArray("images").get(ii).getAsJsonObject();
        JsonObject bv = gl.getAsJsonArray("bufferViews").get(img.get("bufferView").getAsInt()).getAsJsonObject();
        int off = bv.has("byteOffset") ? bv.get("byteOffset").getAsInt() : 0;
        byte[] bytes = new byte[bv.get("byteLength").getAsInt()];
        bin.duplicate().position(off).get(bytes);
        return javax.imageio.ImageIO.read(new ByteArrayInputStream(bytes));
    }

    private static double[] concat(double[] a, double[] b) {
        double[] c = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, c, a.length, b.length);
        return c;
    }

    private static int[] concat(int[] a, int[] b) {
        int[] c = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, c, a.length, b.length);
        return c;
    }

    // ------------------------------------------------------------------------------------- trimesh24's first steps

    /**
     * {@code trimesh24.load}: as trimesh loads it (vertices merged only where both position and UV agree, at 8 and 4
     * decimal digits), then centred in x and z, feet at y = 0, scaled to {@code height}.
     */
    public static Mesh load(Path glb, double height) throws IOException {
        Mesh m = readGlb(glb);
        if (m.uv != null) {
            merge(m, true);
        } else {
            merge(m, false);
        }
        double[] lo = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
        double[] hi = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        boolean[] used = referenced(m);
        for (int i = 0; i < m.vertexCount(); i++) {
            if (!used[i]) {
                continue;
            }
            for (int a = 0; a < 3; a++) {
                lo[a] = Math.min(lo[a], m.v[i * 3 + a]);
                hi[a] = Math.max(hi[a], m.v[i * 3 + a]);
            }
        }
        double s = height / (hi[1] - lo[1]);
        double tx = -(lo[0] + hi[0]) / 2;
        double ty = -lo[1];
        double tz = -(lo[2] + hi[2]) / 2;
        for (int i = 0; i < m.vertexCount(); i++) {
            m.v[i * 3] = (m.v[i * 3] + tx) * s;
            m.v[i * 3 + 1] = (m.v[i * 3 + 1] + ty) * s;
            m.v[i * 3 + 2] = (m.v[i * 3 + 2] + tz) * s;
        }
        return m;
    }

    private static boolean[] referenced(Mesh m) {
        boolean[] used = new boolean[m.vertexCount()];
        for (int id : m.f) {
            used[id] = true;
        }
        return used;
    }

    /** A rounded row: what trimesh's {@code merge_vertices} compares (np.round: half to even). */
    private record Key(long[] k) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Key other && Arrays.equals(k, other.k);
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(k);
        }
    }

    /**
     * trimesh's {@code merge_vertices}: referenced vertices grouped by position at 8 decimal digits (and UV at 4, when
     * {@code withUv}), the first of each group kept in order, faces remapped. Unreferenced vertices are dropped.
     */
    public static void merge(Mesh m, boolean withUv) {
        int n = m.vertexCount();
        boolean[] used = referenced(m);
        Map<Key, Integer> first = new HashMap<>();
        int[] inverse = new int[n];
        int[] keep = new int[n];
        int kept = 0;
        for (int i = 0; i < n; i++) {
            if (!used[i]) {
                continue;
            }
            long[] k = withUv ? new long[5] : new long[3];
            for (int a = 0; a < 3; a++) {
                k[a] = (long) Math.rint(m.v[i * 3 + a] * 1e8);
            }
            if (withUv) {
                k[3] = (long) Math.rint(m.uv[i * 2] * 1e4);
                k[4] = (long) Math.rint(m.uv[i * 2 + 1] * 1e4);
            }
            Integer at = first.putIfAbsent(new Key(k), kept);
            if (at == null) {
                keep[kept] = i;
                inverse[i] = kept++;
            } else {
                inverse[i] = at;
            }
        }
        double[] v = new double[kept * 3];
        double[] uv = m.uv == null ? null : new double[kept * 2];
        for (int j = 0; j < kept; j++) {
            System.arraycopy(m.v, keep[j] * 3, v, j * 3, 3);
            if (uv != null) {
                System.arraycopy(m.uv, keep[j] * 2, uv, j * 2, 2);
            }
        }
        for (int i = 0; i < m.f.length; i++) {
            m.f[i] = inverse[m.f[i]];
        }
        m.v = v;
        m.uv = uv;
    }

    /** numpy's float remainder by 1 ({@code x % 1.0}): never negative. */
    private static double mod1(double x) {
        double r = x % 1.0;
        if (r != 0 && r < 0) {
            r += 1.0;
        }
        return r;
    }

    /** {@code trimesh24.face_colours}: each face's colour averaged over four points of its texture (160 grey without one). */
    public static double[][] faceColours(Mesh m) {
        int nf = m.faceCount();
        double[][] out = new double[nf][3];
        if (m.tex == null || m.uv == null) {
            for (double[] c : out) {
                Arrays.fill(c, 160.0);
            }
            return out;
        }
        int w = m.tex.getWidth();
        int h = m.tex.getHeight();
        int[] px = m.tex.getRGB(0, 0, w, h, null, 0, w);
        double[][] samples = {{1.0 / 3, 1.0 / 3, 1.0 / 3}, {.6, .2, .2}, {.2, .6, .2}, {.2, .2, .6}};
        for (int fi = 0; fi < nf; fi++) {
            int a = m.f[fi * 3];
            int b = m.f[fi * 3 + 1];
            int c = m.f[fi * 3 + 2];
            double r = 0;
            double g = 0;
            double bl = 0;
            for (double[] s : samples) {
                double pu = m.uv[a * 2] * s[0] + m.uv[b * 2] * s[1] + m.uv[c * 2] * s[2];
                double pv = m.uv[a * 2 + 1] * s[0] + m.uv[b * 2 + 1] * s[1] + m.uv[c * 2 + 1] * s[2];
                int u = (int) Math.max(0, Math.min(w - 1, mod1(pu) * (w - 1)));
                int v = (int) Math.max(0, Math.min(h - 1, (1 - mod1(pv)) * (h - 1)));
                int rgb = px[v * w + u];
                r += (rgb >> 16) & 255;
                g += (rgb >> 8) & 255;
                bl += rgb & 255;
            }
            out[fi][0] = r / samples.length;
            out[fi][1] = g / samples.length;
            out[fi][2] = bl / samples.length;
        }
        return out;
    }

    /** {@code trimesh24.joined}: a copy with vertices merged across texture seams (positions only); faces keep their order. */
    public static Mesh joined(Mesh m) {
        Mesh g = new Mesh();
        g.v = m.v.clone();
        g.f = m.f.clone();
        merge(g, false);
        return g;
    }

    /**
     * {@code trimesh24.smooth}: trimesh's {@code filter_taubin} (lambda 0.5, nu 0.53, 12 passes) with its equal-weight
     * Laplacian: each vertex's neighbours are the vertices its faces' directed edges point to from it.
     */
    public static void smooth(Mesh g, double lamb, double nu, int iterations) {
        int n = g.vertexCount();
        // the operator trimesh/scipy build: a boolean matrix of the directed face edges, so a repeated edge is ONE entry
        // (True + True is True), divided by the row's count of edges INCLUDING repeats. A vertex with a repeated edge
        // therefore has weights summing to under 1 (measured: 7 neighbours of 1/9 each). Columns in order.
        java.util.TreeMap<Integer, Integer>[] nb = new java.util.TreeMap[n];
        int[] deg = new int[n];
        for (int i = 0; i < n; i++) {
            nb[i] = new java.util.TreeMap<>();
        }
        for (int fi = 0; fi < g.faceCount(); fi++) {
            int a = g.f[fi * 3];
            int b = g.f[fi * 3 + 1];
            int c = g.f[fi * 3 + 2];
            nb[a].merge(b, 1, Integer::sum);
            nb[b].merge(c, 1, Integer::sum);
            nb[c].merge(a, 1, Integer::sum);
            deg[a]++;
            deg[b]++;
            deg[c]++;
        }
        int[][] cols = new int[n][];
        double[][] wts = new double[n][];
        for (int i = 0; i < n; i++) {
            cols[i] = new int[nb[i].size()];
            wts[i] = new double[nb[i].size()];
            int k = 0;
            for (var e : nb[i].entrySet()) {
                cols[i][k] = e.getKey();
                wts[i][k++] = 1.0 / deg[i];
            }
        }
        double[] v = g.v;
        double[] dot = new double[n * 3];
        for (int it = 0; it < iterations; it++) {
            for (int i = 0; i < n; i++) {
                int[] cs = cols[i];
                for (int a = 0; a < 3; a++) {
                    double s = 0;
                    for (int k = 0; k < cs.length; k++) {
                        s += wts[i][k] * v[cs[k] * 3 + a];
                    }
                    dot[i * 3 + a] = s - v[i * 3 + a];       // an empty row is 0 in scipy's product
                }
            }
            for (int i = 0; i < n * 3; i++) {
                if (it % 2 == 0) {
                    v[i] += lamb * dot[i];
                } else {
                    v[i] -= nu * dot[i];
                }
            }
        }
    }
}
