package com.moddingfromamod.species.mesh;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.imageio.ImageIO;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * J4 lab (tools/j4perf): how far J4's drawing is from the true mesh, and what it costs a frame, with no client.
 *
 * <pre>
 *   build WORK FRAMES MAPCOLOR OUT          the game's own steps: V9 triangles (or -Dtris=FILE), the creature, J3 + J4 packs; and
 *                                           OUT/creature.bin (the exact triangles and colours, for the reference)
 *   score OUT ARM IMGDIR                    render every view: the reference (exact, back faces culled, like J3) and
 *                                           J4 decoded from OUT/&lt;id&gt;_j4.json and traced the way the shader traces;
 *                                           prints one JSON line of metrics a view (OUT also needs mapcolor.json)
 * </pre>
 *
 * The cost a view is counted, not timed: {@code fetches_720p} (map reads), {@code nodes_720p} (tree nodes) and
 * {@code tri_tests_720p} (triangle tests) over a 1280x720 frame. J4 is fragment-bound, so map reads are its cost; on
 * one Mac a 30% cut in map reads gave 5-11% more frames up close, so read a lab ratio as an upper bound on the change in
 * frame rate. Views: front, side, back and three-quarter at 0.25 to 7 blocks. {@code -Dpose=head:15} turns a part
 * (J4's most expensive pose is a turned head).
 *
 * ARM selects the J4 decode: "shipped" (the shader as it is), or a flag list read by the simulated shader:
 * cull (skip back faces).
 */
public final class J4Lab {
    static final int W = 480, H = 270;
    static final double FOV = Math.toRadians(70);
    static final int[] MODS = {180, 220, 255, 135};
    static String TEX = System.getProperty("tex", "888");
    static final boolean HALF = Boolean.getBoolean("half");
    static final Map<String, Double> POSE = new HashMap<>();
    static {
        for (String kv : System.getProperty("pose", "").split(",")) {
            if (kv.contains(":")) POSE.put(kv.split(":")[0], Math.toRadians(Double.parseDouble(kv.split(":")[1])));
        }
    }

    static double[] turnv(double[] v, double[] p, double[] k, double t) {
        double[] d = sub(v, p);
        double c = Math.cos(t), s = Math.sin(t);
        double[] x = cross(k, d);
        double kd = dot(k, d);
        return new double[]{p[0] + d[0] * c + x[0] * s + k[0] * kd * (1 - c), p[1] + d[1] * c + x[1] * s + k[1] * kd * (1 - c),
                p[2] + d[2] * c + x[2] * s + k[2] * kd * (1 - c)};
    }

    static double h(double x) {          // a mediump float: what a 16-bit float keeps of x
        return HALF ? Float.float16ToFloat(Float.floatToFloat16((float) x)) : x;
    }

    static double[] h(double[] a) {
        return HALF ? new double[]{h(a[0]), h(a[1]), h(a[2])} : a;
    }
    static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    public static void main(String[] a) throws Exception {
        switch (a[0]) {
            case "build" -> build(Path.of(a[1]), Path.of(a[2]), Path.of(a[3]), Path.of(a[4]), a.length > 5 ? a[5] : "HQ-lab");
            case "winding" -> winding(Path.of(a[1]));
            case "palette" -> palette(Path.of(a[1]));
            case "slack" -> slack(Path.of(a[1]));
            case "quant" -> quant(Path.of(a[1]), Path.of(a[2]));
            case "score" -> score(Path.of(a[1]), a[2], Path.of(a[3]), a.length > 4 ? a[4] : "");
            default -> throw new IllegalArgumentException(a[0]);
        }
    }

    // ---------------------------------------------------------------- build

    static Map<Integer, Integer> colours(Path mapcolor) throws IOException {
        JsonObject base = JsonParser.parseString(Files.readString(mapcolor)).getAsJsonObject().getAsJsonObject("base");
        Map<Integer, Integer> m = new java.util.TreeMap<>();
        base.entrySet().forEach(e -> m.put(Integer.parseInt(e.getKey()), e.getValue().getAsInt()));
        return m;
    }

    static void build(Path work, Path frames, Path mapcolor, Path out, String label) throws Exception {
        Files.createDirectories(out);
        long t0 = System.nanoTime();
        double[][][] tt;
        int[][] tc;
        String trisFile = System.getProperty("tris");
        if (trisFile != null) {
            // -Dtris=FILE: triangles from a budget experiment ({"tris":[x,y,z,...],"cols":[r,g,b,...]}) instead of V9
            JsonObject j = JsonParser.parseString(Files.readString(Path.of(trisFile))).getAsJsonObject();
            JsonArray ta = j.getAsJsonArray("tris"), ca = j.getAsJsonArray("cols");
            int n = ca.size() / 3;
            tt = new double[n][3][3];
            tc = new int[n][3];
            for (int i = 0; i < n; i++) {
                for (int k = 0; k < 3; k++) {
                    for (int d = 0; d < 3; d++) {
                        tt[i][k][d] = ta.get(i * 9 + k * 3 + d).getAsDouble();
                    }
                    tc[i][k] = ca.get(i * 3 + k).getAsInt();
                }
            }
        } else {
            MeshTriangles.Result tri = MeshTriangles.v9(work.resolve("mesh_main.glb"), 1000);
            tt = tri.tris();
            tc = tri.cols();
        }
        MeshPacks.Creature c = MeshCreature.build(label, tt, tc, work, frames);
        MeshPacks.Result r = MeshPacks.build(c, out, colours(mapcolor));
        System.out.printf(Locale.ROOT, "built %s: %d triangles, %d maps %s in %d ms%n", r.id(), r.triangles(), r.maps(),
                r.segments(), (System.nanoTime() - t0) / 1_000_000);
        writeExact(c, out.resolve("creature.json"));
    }

    static void writeExact(MeshPacks.Creature c, Path f) throws IOException {
        JsonObject o = new JsonObject();
        JsonArray v = new JsonArray();
        JsonArray col = new JsonArray();
        JsonArray part = new JsonArray();
        for (int t = 0; t < c.tri().length; t++) {
            for (int k = 0; k < 3; k++) {
                for (double x : c.v(t, k)) {
                    v.add(x);
                }
            }
            for (int x : c.cols()[t]) {
                col.add(x);
            }
            part.add(c.disp()[t]);
        }
        o.add("v", v);
        o.add("cols", col);
        o.add("part", part);
        JsonArray w = new JsonArray();
        for (int t = 0; t < c.tri().length; t++) {
            String pp = c.disp()[t];
            for (int k = 0; k < 3; k++) {
                w.add(pp.equals("body") ? 0.0 : Math.min(1.0, Math.max(0.0, c.wt().get(c.tri()[t][k]).getOrDefault(pp, 0.0))));
            }
        }
        o.add("w", w);
        JsonObject joints = new JsonObject();
        for (String pp : c.parts()) {
            if (pp.equals("body")) continue;
            double[] a = MeshPacks.meshAxis(c, pp);
            double l = Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]);
            JsonArray j = new JsonArray();
            for (double x : MeshPacks.joint(c, pp)) j.add(x);
            for (double x : a) j.add(x / l);
            joints.add(pp, j);
        }
        o.add("joints", joints);
        JsonArray parts = new JsonArray();
        c.parts().forEach(parts::add);
        o.add("parts", parts);
        o.addProperty("rid", c.rid());
        Files.writeString(f, GSON.toJson(o));
    }

    // ---------------------------------------------------------------- the meshes being compared

    /** A triangle list: 9 coordinates and an rgb (0..255) per triangle. */
    record Tris(double[][] v, int[][] rgb) {
    }

    static Tris exact(Path out) throws IOException {
        if (!Files.exists(out.resolve("creature.json"))) {      // no exact mesh (a stored creature): the J4 maps decoded
            return decoded(maps(out, out.resolve("mapcolor.json")));
        }
        JsonObject o = JsonParser.parseString(Files.readString(out.resolve("creature.json"))).getAsJsonObject();
        JsonArray v = o.getAsJsonArray("v");
        JsonArray c = o.getAsJsonArray("cols");
        int n = c.size() / 3;
        double[][] vv = new double[n][9];
        int[][] cc = new int[n][3];
        for (int t = 0; t < n; t++) {
            for (int k = 0; k < 9; k++) {
                vv[t][k] = v.get(9 * t + k).getAsDouble();
            }
            for (int k = 0; k < 3; k++) {
                cc[t][k] = c.get(3 * t + k).getAsInt();
            }
        }
        JsonArray part = o.getAsJsonArray("part");
        JsonArray w = o.getAsJsonArray("w");
        JsonObject joints = o.getAsJsonObject("joints");
        if (w != null && !POSE.isEmpty()) {
            for (int t = 0; t < n; t++) {
                String pp = part.get(t).getAsString();
                Double th = POSE.get(pp);
                if (th == null || !joints.has(pp)) continue;
                JsonArray j = joints.getAsJsonArray(pp);
                double[] piv = {j.get(0).getAsDouble(), j.get(1).getAsDouble(), j.get(2).getAsDouble()};
                double[] ax = {j.get(3).getAsDouble(), j.get(4).getAsDouble(), j.get(5).getAsDouble()};
                for (int k = 0; k < 3; k++) {
                    double[] v0 = {vv[t][3 * k], vv[t][3 * k + 1], vv[t][3 * k + 2]};
                    double[] r = turnv(v0, piv, ax, w.get(3 * t + k).getAsDouble() * th);
                    System.arraycopy(r, 0, vv[t], 3 * k, 3);
                }
            }
        }
        return new Tris(vv, cc);
    }

    /** One J4 map's values (0..63), decoded from its colour ids the way the shader does: (red + blue) & 63. */
    static List<int[]> maps(Path out, Path mapcolor) throws IOException {
        Path f;
        try (var s = Files.list(out)) {
            f = s.filter(p -> p.getFileName().toString().endsWith("_j4.json")).findFirst().orElseThrow();
        }
        JsonObject o = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
        Map<Integer, Integer> base = colours(mapcolor);
        List<String> pn = new ArrayList<>();
        o.getAsJsonArray("parts").forEach(e -> pn.add(e.getAsString()));
        PARTNAMES = pn;
        List<int[]> r = new ArrayList<>();
        for (var e : o.getAsJsonArray("maps")) {
            byte[] raw = Base64.getDecoder().decode(e.getAsString());
            int[] px = new int[raw.length];
            for (int i = 0; i < raw.length; i++) {
                int id = raw[i] & 255;
                int rgb = base.getOrDefault(id >> 2, 0);
                int m = MODS[id & 3];
                int rr = ((rgb >> 16) & 255) * m / 255;
                int bb = (rgb & 255) * m / 255;
                if (TEX.equals("565")) {          // a 16-bit texture: 5 bits red, 5 blue, widened back
                    rr = (rr >> 3) << 3 | rr >> 5;
                    bb = (bb >> 3) << 3 | bb >> 5;
                } else if (TEX.equals("444")) {
                    rr = (rr >> 4) * 17;
                    bb = (bb >> 4) * 17;
                } else if (TEX.equals("666")) {
                    rr = (rr >> 2) << 2 | rr >> 6;
                    bb = (bb >> 2) << 2 | bb >> 6;
                }
                px[i] = (rr + bb) & 63;
            }
            r.add(px);
        }
        return r;
    }

    /** The triangles as J4 stores them (rest pose), for views and bounds when no exact mesh is kept. */
    static Tris decoded(List<int[]> maps) {
        List<double[]> v = new ArrayList<>();
        List<int[]> c = new ArrayList<>();
        for (int[] px : maps) {
            int nseg = Math.min(4, px[6]);
            int tri0 = px[13] + 64 * px[14] + 4096 * px[15];
            for (int s = 0; s < nseg; s++) {
                int base = 100 + 20 * s;
                double[] smin = new double[3], sext = new double[3];
                for (int k = 0; k < 3; k++) {
                    smin[k] = (px[base + 2 + 2 * k] + 64 * px[base + 3 + 2 * k] - 2048) / 256.0;
                    sext[k] = (px[base + 8 + 2 * k] + 64 * px[base + 9 + 2 * k]) / 256.0;
                }
                int n0 = px[base + 14] + 64 * px[base + 15], n1 = px[base + 16] + 64 * px[base + 17];
                for (int nd = n0; nd < n1; nd++) {
                    int a = 1024 + 12 * nd;
                    int cnt = px[a + 9];
                    if (cnt == 0) continue;
                    if (px[95] == 3) {
                        int blk = tri0 + px[a + 10] + 64 * px[a + 11] + 4096 * (cnt >> 4);
                        int nv = px[blk], vs = px[base + 1] == 1 ? 7 : 6, tb = blk + 1 + vs * nv;
                        for (int j = 0; j < (cnt & 15); j++) {
                            int p0 = px[tb + 3 * j], p1 = px[tb + 3 * j + 1];
                            int[] q = {p0 & 15, (p0 >> 4) | ((p1 & 3) << 2), p1 >> 2};
                            double[] tv = new double[9];
                            for (int k = 0; k < 3; k++) {
                                int va = blk + 1 + vs * q[k];
                                for (int d = 0; d < 3; d++) tv[3 * k + d] = smin[d] + (px[va + 2 * d] + 64 * px[va + 2 * d + 1]) / 4095.0 * sext[d];
                            }
                            int ci = px[tb + 3 * j + 2];
                            v.add(tv);
                            c.add(new int[]{px[260 + 3 * ci] * 4, px[261 + 3 * ci] * 4, px[262 + 3 * ci] * 4});
                        }
                        continue;
                    }
                    int first = px[a + 10] + 64 * px[a + 11];
                    int vtx0 = px[92] + 64 * px[93] + 4096 * px[94];
                    for (int j = 0; j < cnt; j++) {
                        double[] tv = new double[9];
                        int ci;
                        if (vtx0 > 0) {
                            int t = tri0 + 7 * (first + j);
                            for (int k = 0; k < 3; k++) {
                                int va = vtx0 + 7 * (px[t + 2 * k] + 64 * px[t + 2 * k + 1]);
                                for (int d = 0; d < 3; d++) tv[3 * k + d] = smin[d] + (px[va + 2 * d] + 64 * px[va + 2 * d + 1]) / 4095.0 * sext[d];
                            }
                            ci = px[t + 6];
                        } else {
                            int t = tri0 + 12 * (first + j);
                            for (int q = 0; q < 9; q++) tv[q] = smin[q % 3] + px[t + q] / 63.0 * sext[q % 3];
                            ci = px[t + 9];
                        }
                        v.add(tv);
                        c.add(new int[]{px[260 + 3 * ci] * 4, px[261 + 3 * ci] * 4, px[262 + 3 * ci] * 4});
                    }
                }
            }
        }
        return new Tris(v.toArray(new double[0][]), c.toArray(new int[0][]));
    }

    static void slack(Path out) throws IOException {
        List<int[]> ms = maps(out, out.resolve("mapcolor.json"));
        for (int m = 0; m < ms.size(); m++) {
            int[] px = ms.get(m);
            for (int s = 0; s < Math.min(4, px[6]); s++) {
                int base = 100 + 20 * s;
                int part = px[base];
                double[] sext = new double[3];
                for (int k = 0; k < 3; k++) sext[k] = (px[base + 8 + 2 * k] + 64 * px[base + 9 + 2 * k]) / 256.0;
                int n0 = px[base + 14] + 64 * px[base + 15], n1 = px[base + 16] + 64 * px[base + 17];
                int leaves = 0, slackLeaves = 0; double sumRatio = 0; int[] hist = new int[64];
                for (int nd = n0; nd < n1; nd++) {
                    int a = 1024 + 12 * nd;
                    hist[px[a + 6]]++;
                    if (px[a + 9] == 0) continue;
                    leaves++;
                    double size = 0;
                    for (int k = 0; k < 3; k++) size = Math.max(size, (px[a + 3 + k] - px[a + k]) / 63.0 * sext[k]);
                    if (px[a + 6] > 0) { slackLeaves++; sumRatio += px[a + 6] / 32.0 * 0.35 / Math.max(size, 1e-3); }
                }
                StringBuilder h = new StringBuilder();
                for (int i = 0; i < 64; i++) if (hist[i] > 0) h.append(i).append(':').append(hist[i]).append(' ');
                System.out.printf(Locale.ROOT, "map %d seg %d part %s skinned %d: %d nodes, %d leaves, %d with slack, mean slack/leafsize at 20deg %.2f | slack hist %s%n",
                        m, s, part < PARTNAMES.size() ? PARTNAMES.get(part) : "?", px[base + 1], n1 - n0, leaves, slackLeaves,
                        slackLeaves == 0 ? 0 : sumRatio / slackLeaves, h);
            }
        }
    }

    // ---------------------------------------------------------------- views

    record View(String name, double[] eye, double[] at) {
    }

    static List<View> views(Tris ex) {
        double ylo = 1e9, yhi = -1e9;
        for (double[] t : ex.v()) {
            for (int k = 0; k < 3; k++) {
                ylo = Math.min(ylo, t[3 * k + 1]);
                yhi = Math.max(yhi, t[3 * k + 1]);
            }
        }
        double mid = (ylo + yhi) / 2;
        List<View> v = new ArrayList<>();
        String[] side = {"front", "side", "back", "three-quarter"};
        double[] az = {0, 90, 180, 45};
        double[] dist = {0.25, 0.9, 1.6, 2.5, 4, 7};
        for (int s = 0; s < side.length; s++) {
            for (double d : dist) {
                double a = Math.toRadians(az[s]);
                // the creature faces +z in its own frame (heading 0); "front" looks at its face
                double[] eye = {Math.sin(a) * d, mid + Math.min(0.25, d * 0.15), Math.cos(a) * d};
                double[] at = {0, mid, 0};
                if (d < 0.5) {      // inside the body: look across it, as a camera does that walks into him
                    eye = new double[]{Math.sin(a) * d, mid, Math.cos(a) * d};
                    at = new double[]{-Math.sin(a) * 2, mid, -Math.cos(a) * 2};
                }
                v.add(new View(side[s] + "@" + d, eye, at));
            }
        }
        return v;
    }

    /** Camera basis: right, up, forward; and the projection scale. */
    record Cam(double[] e, double[] r, double[] u, double[] f, double sy, double sx) {
        static Cam of(View v) {
            double[] f = norm(sub(v.at(), v.eye()));
            double[] r = norm(cross(f, new double[]{0, 1, 0}));
            double[] u = cross(r, f);
            double sy = 1 / Math.tan(FOV / 2);
            return new Cam(v.eye(), r, u, f, sy, sy * H / W);
        }

        double[] ray(double px, double py) {
            double nx = (px + 0.5) / W * 2 - 1;
            double ny = 1 - (py + 0.5) / H * 2;
            double[] d = new double[3];
            for (int k = 0; k < 3; k++) {
                d[k] = f[k] + r[k] * nx / sx + u[k] * ny / sy;
            }
            return d;
        }

        /** Camera-space x, y, z (z forward). */
        double[] cs(double[] p) {
            double[] q = sub(p, e);
            return new double[]{dot(q, r), dot(q, u), dot(q, f)};
        }
    }

    // ---------------------------------------------------------------- the reference: an exact raster, like J3 draws

    static final double NEAR = 0.05;
    static boolean INWARD = !"out".equals(System.getProperty("winding", "in"));

    /** Rasterise with a depth buffer; flat colour; lit like the shader. Returns rgb (or -1) and depth per pixel. */
    static int[] raster(Tris m, Cam cam, boolean cull, float[] depth) {
        int[] img = new int[W * H];
        java.util.Arrays.fill(img, -1);
        java.util.Arrays.fill(depth, Float.POSITIVE_INFINITY);
        for (int t = 0; t < m.v().length; t++) {
            double[] a = {m.v()[t][0], m.v()[t][1], m.v()[t][2]};
            double[] b = {m.v()[t][3], m.v()[t][4], m.v()[t][5]};
            double[] c = {m.v()[t][6], m.v()[t][7], m.v()[t][8]};
            double[] n = cross(sub(b, a), sub(c, a));
            double nl = Math.sqrt(dot(n, n));
            if (nl < 1e-15) {
                continue;
            }
            double[] toEye = sub(cam.e(), a);
            boolean front = (dot(n, toEye) > 0) != INWARD;
            if (cull && !front) {
                continue;
            }
            double[] nn = {n[0] / nl, n[1] / nl, n[2] / nl};
            if (dot(nn, toEye) < 0) {      // lit on the side the camera sees, as the shader does
                nn = new double[]{-nn[0], -nn[1], -nn[2]};
            }
            int rgb = shade(m.rgb()[t], nn);
            List<double[]> poly = new ArrayList<>(List.of(cam.cs(a), cam.cs(b), cam.cs(c)));
            poly = clipNear(poly);
            for (int i = 1; i + 1 < poly.size(); i++) {
                fill(poly.get(0), poly.get(i), poly.get(i + 1), cam, rgb, img, depth);
            }
        }
        return img;
    }

    static List<double[]> clipNear(List<double[]> p) {
        List<double[]> o = new ArrayList<>();
        for (int i = 0; i < p.size(); i++) {
            double[] s = p.get(i), e = p.get((i + 1) % p.size());
            boolean si = s[2] >= NEAR, ei = e[2] >= NEAR;
            if (si) {
                o.add(s);
            }
            if (si != ei) {
                double t = (NEAR - s[2]) / (e[2] - s[2]);
                o.add(new double[]{s[0] + (e[0] - s[0]) * t, s[1] + (e[1] - s[1]) * t, NEAR});
            }
        }
        return o;
    }

    static void fill(double[] a, double[] b, double[] c, Cam cam, int rgb, int[] img, float[] depth) {
        double[][] s = new double[3][];
        double[][] q = {a, b, c};
        for (int k = 0; k < 3; k++) {
            double x = q[k][0] / q[k][2] * cam.sx(), y = q[k][1] / q[k][2] * cam.sy();
            s[k] = new double[]{(x + 1) / 2 * W - 0.5, (1 - y) / 2 * H - 0.5, 1 / q[k][2]};
        }
        double area = (s[1][0] - s[0][0]) * (s[2][1] - s[0][1]) - (s[2][0] - s[0][0]) * (s[1][1] - s[0][1]);
        if (Math.abs(area) < 1e-12) {
            return;
        }
        int x0 = (int) Math.max(0, Math.floor(Math.min(s[0][0], Math.min(s[1][0], s[2][0]))));
        int x1 = (int) Math.min(W - 1, Math.ceil(Math.max(s[0][0], Math.max(s[1][0], s[2][0]))));
        int y0 = (int) Math.max(0, Math.floor(Math.min(s[0][1], Math.min(s[1][1], s[2][1]))));
        int y1 = (int) Math.min(H - 1, Math.ceil(Math.max(s[0][1], Math.max(s[1][1], s[2][1]))));
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                double w0 = ((s[1][0] - x) * (s[2][1] - y) - (s[2][0] - x) * (s[1][1] - y)) / area;
                double w1 = ((s[2][0] - x) * (s[0][1] - y) - (s[0][0] - x) * (s[2][1] - y)) / area;
                double w2 = 1 - w0 - w1;
                if (w0 < 0 || w1 < 0 || w2 < 0) {
                    continue;
                }
                double iz = w0 * s[0][2] + w1 * s[1][2] + w2 * s[2][2];
                float z = (float) (1 / iz);
                int i = y * W + x;
                if (z < depth[i]) {
                    depth[i] = z;
                    img[i] = rgb;
                }
            }
        }
    }

    static final double[] L0 = norm(new double[]{0.2, 1.0, -0.7});
    static final double[] L1 = norm(new double[]{-0.2, 1.0, 0.7});

    static int shade(int[] c, double[] n) {
        double s = Math.min(1.0, (Math.max(0, dot(L0, n)) + Math.max(0, dot(L1, n))) * 0.6 + 0.4);
        int r = (int) Math.round(Math.min(255, c[0] * s));
        int g = (int) Math.round(Math.min(255, c[1] * s));
        int b = (int) Math.round(Math.min(255, c[2] * s));
        return (r << 16) | (g << 8) | b;
    }

    // ---------------------------------------------------------------- J4, traced as the shader traces it

    static final class Cost {
        long quadPx, fetches, nodes, triTests, hitPx;
    }

    /** Every map: its screen rectangle (as the vertex shader makes it), then per pixel the shader's walk. */
    static int[] j4(List<int[]> maps, Cam cam, View view, boolean cull, float[] depth, Cost cost) {
        int[] img = new int[W * H];
        java.util.Arrays.fill(img, -1);
        java.util.Arrays.fill(depth, Float.POSITIVE_INFINITY);
        for (int[] px : maps) {
            int[] rect = rect(px, cam);
            for (int y = rect[1]; y < rect[3]; y++) {
                for (int x = rect[0]; x < rect[2]; x++) {
                    cost.quadPx++;
                    double[] d = cam.ray(x, y);
                    Hit h = trace(px, h(cam.e()), h(d), cull, cost);
                    if (h == null) {
                        continue;
                    }
                    // depth along the view axis, as the depth test compares
                    float z = (float) (h.t * dot(d, cam.f()));
                    int i = y * W + x;
                    if (NODEPTH || z < depth[i]) {
                        depth[i] = z;
                        double[] n = norm(h.n);
                        if (dot(n, d) > 0) {
                            n = new double[]{-n[0], -n[1], -n[2]};
                        }
                        img[i] = shade(h.rgb, n);
                    }
                }
            }
        }
        for (int i = 0; i < img.length; i++) {
            if (img[i] >= 0) {
                cost.hitPx++;
            }
        }
        return img;
    }

    static double SLACK = 0;
    static final boolean NODEPTH = Boolean.getBoolean("nodepth");
    static final boolean PRETEST = Boolean.getBoolean("pretest");
    static List<String> PARTNAMES = List.of();

    static int val(int[] px, int i, Cost c) {
        c.fetches++;
        return px[i];
    }

    static int n2(int[] px, int i, Cost c) {
        return val(px, i, c) + 64 * val(px, i + 1, c);
    }

    /** Screen rectangle of this map: the cube of radius R around its centre; the whole screen if it reaches the camera. */
    static int[] rect(int[] px, Cam cam) {
        double R = (px[7] + 64 * px[8]) / 256.0;
        double[] cl = {(px[16] + 64 * px[17] - 2048) / 256.0, (px[9] + 64 * px[10] - 2048) / 256.0,
                (px[18] + 64 * px[19] - 2048) / 256.0};
        double lx = 1, ly = 1, hx = -1, hy = -1;
        boolean near = false;
        for (int c = 0; c < 8; c++) {
            double[] q = {cl[0] + R * ((c & 1) == 0 ? -1 : 1), cl[1] + R * ((c & 2) == 0 ? -1 : 1),
                    cl[2] + R * ((c & 4) == 0 ? -1 : 1)};
            double[] s = cam.cs(q);
            if (s[2] < 0.05) {
                near = true;
            }
            double w = Math.max(s[2], 0.05);
            double nx = s[0] / w * cam.sx(), ny = s[1] / w * cam.sy();
            lx = Math.min(lx, nx);
            hx = Math.max(hx, nx);
            ly = Math.min(ly, ny);
            hy = Math.max(hy, ny);
        }
        if (near) {
            lx = -1;
            ly = -1;
            hx = 1;
            hy = 1;
        }
        lx = Math.max(-1, Math.min(1, lx));
        hx = Math.max(-1, Math.min(1, hx));
        ly = Math.max(-1, Math.min(1, ly));
        hy = Math.max(-1, Math.min(1, hy));
        int x0 = (int) Math.round((lx + 1) / 2 * W), x1 = (int) Math.round((hx + 1) / 2 * W);
        int y0 = (int) Math.round((1 - hy) / 2 * H), y1 = (int) Math.round((1 - ly) / 2 * H);
        return new int[]{x0, y0, x1, y1};
    }

    record Hit(double t, double[] n, int[] rgb) {
    }

    static double boxT(int[] px, int node, double[] o, double[] inv, double[] smin, double[] sext, Cost c) {
        c.nodes++;
        int a = 1024 + 12 * node;
        double sl = SLACK > 0 ? val(px, a + 6, c) * SLACK : 0;
        double tmin = -1e30, tmax = 1e30;
        for (int k = 0; k < 3; k++) {
            double bl = h(smin[k] + h(val(px, a + k, c) / 63.0 * sext[k])) - sl;
            double bh = h(smin[k] + h(val(px, a + 3 + k, c) / 63.0 * sext[k])) + sl;
            double t0 = h(h(bl - o[k]) * inv[k]), t1 = h(h(bh - o[k]) * inv[k]);
            tmin = Math.max(tmin, Math.min(t0, t1));
            tmax = Math.min(tmax, Math.max(t0, t1));
        }
        return tmax < Math.max(tmin, 0) ? 1e30 : Math.max(tmin, 0);
    }

    /** The shader's meshMain at rest (no limb turned): segments nearest first, the near-first stack walk. */
    static Hit trace(int[] px, double[] ro, double[] rd, boolean cull, Cost c) {
        int nseg = Math.min(4, px[6]);
        int tri0 = PRETEST ? px[13] + 64 * px[14] + 4096 * px[15] : n2(px, 13, c) + 4096 * val(px, 15, c);
        boolean anySeg = false;
        double[][] smin = new double[nseg][3], sext = new double[nseg][3];
        int[] n0 = new int[nseg];
        double[][] so = new double[nseg][], sd = new double[nseg][], sinv = new double[nseg][3], spiv = new double[nseg][], sax = new double[nseg][];
        double[] sth = new double[nseg];
        boolean[] skin = new boolean[nseg];
        double[] inv = new double[3];
        for (int k = 0; k < 3; k++) {
            inv[k] = h(1.0 / (Math.abs(rd[k]) < 1e-12 ? 1e-12 : rd[k]));
        }
        double[] tseg = new double[4];
        java.util.Arrays.fill(tseg, 1e30);
        for (int s = 0; s < nseg; s++) {
            int base = 100 + 20 * s;
            for (int k = 0; k < 3; k++) {     // read per vertex in the shader: not charged per pixel
                smin[s][k] = (px[base + 2 + 2 * k] + 64 * px[base + 3 + 2 * k] - 2048) / 256.0;
                sext[s][k] = (px[base + 8 + 2 * k] + 64 * px[base + 9 + 2 * k]) / 256.0;
            }
            n0[s] = px[base + 14] + 64 * px[base + 15];
            int part = px[base];
            skin[s] = px[base + 1] == 1;
            int pb = 20 + 9 * part;
            spiv[s] = new double[]{(px[pb] + 64 * px[pb + 1] - 2048) / 256.0, (px[pb + 2] + 64 * px[pb + 3] - 2048) / 256.0,
                    (px[pb + 4] + 64 * px[pb + 5] - 2048) / 256.0};
            sax[s] = norm(new double[]{px[pb + 6] - 32.0, px[pb + 7] - 32.0, px[pb + 8] - 32.0});
            sth[s] = part > 0 && part < PARTNAMES.size() ? POSE.getOrDefault(PARTNAMES.get(part), 0.0) : 0.0;
            so[s] = Math.abs(sth[s]) > 1e-5 ? turnv(ro, spiv[s], sax[s], -sth[s]) : ro;
            sd[s] = Math.abs(sth[s]) > 1e-5 ? turnv(rd, new double[3], sax[s], -sth[s]) : rd;
            for (int k = 0; k < 3; k++) {
                sinv[s][k] = 1.0 / (Math.abs(sd[s][k]) < 1e-12 ? 1e-12 : sd[s][k]);
            }
            SLACK = Math.abs(sth[s]) / 32.0;
            if (PRETEST) {
                // the segment's own box, passed per vertex (no read): turned limbs move a corner at most |angle| * its
                // reach from the pivot, so the box grows by that
                double reach = 0;
                for (int q = 0; q < 8; q++) {
                    double[] cr = {smin[s][0] + ((q & 1) == 0 ? 0 : sext[s][0]), smin[s][1] + ((q & 2) == 0 ? 0 : sext[s][1]),
                            smin[s][2] + ((q & 4) == 0 ? 0 : sext[s][2])};
                    reach = Math.max(reach, Math.sqrt(dot(sub(cr, spiv[s]), sub(cr, spiv[s]))));
                }
                double sl = Math.abs(sth[s]) * reach;
                double tmin = -1e30, tmax = 1e30;
                for (int k = 0; k < 3; k++) {
                    double t0 = (smin[s][k] - sl - so[s][k]) * sinv[s][k], t1 = (smin[s][k] + sext[s][k] + sl - so[s][k]) * sinv[s][k];
                    tmin = Math.max(tmin, Math.min(t0, t1));
                    tmax = Math.min(tmax, Math.max(t0, t1));
                }
                if (tmax < Math.max(tmin, 0)) {
                    tseg[s] = 1e30;
                    continue;
                }
                if (!anySeg) {
                    anySeg = true;
                    c.fetches += 3;                       // the header read, once, for a pixel that may hit
                }
            }
            tseg[s] = boxT(px, n0[s], so[s], sinv[s], smin[s], sext[s], c);
        }
        double best = 1e30;
        double[] hitN = null;
        int hitCol = 0;
        for (int it = 0; it < 4; it++) {
            int s = 0;
            for (int k = 1; k < 4; k++) {
                if (tseg[k] < tseg[s]) {
                    s = k;
                }
            }
            if (tseg[s] >= best) {
                break;
            }
            tseg[s] = 2e30;
            SLACK = Math.abs(sth[s]) / 32.0;
            int[] stk = new int[24];
            double[] stt = new double[24];
            int sp = 0;
            int i = n0[s];
            int guard = 0;
            while (guard++ < 1024) {
                int a = 1024 + 12 * i;
                int cnt = val(px, a + 9, c);
                boolean descended = false;
                if (cnt == 0) {
                    int l = i + 1, r = n2(px, a + 10, c);
                    double tl = boxT(px, l, so[s], sinv[s], smin[s], sext[s], c);
                    double tq = boxT(px, r, so[s], sinv[s], smin[s], sext[s], c);
                    boolean hl = tl < best, hr = tq < best;
                    if (hl && hr) {
                        boolean lf = tl <= tq;
                        stk[sp] = lf ? r : l;
                        stt[sp] = lf ? tq : tl;
                        sp = Math.min(sp + 1, 23);
                        i = lf ? l : r;
                        continue;
                    }
                    if (hl) {
                        i = l;
                        continue;
                    }
                    if (hr) {
                        i = r;
                        continue;
                    }
                } else if (px[95] == 3) {
                    int blk = tri0 + n2(px, a + 10, c) + 4096 * (cnt >> 4);
                    int nv = val(px, blk, c);
                    int vs = skin[s] ? 7 : 6;
                    boolean turn = skin[s] && Math.abs(sth[s]) > 1e-5;
                    double[][] lv = new double[16][];
                    for (int k = 0; k < nv; k++) {
                        int va = blk + 1 + vs * k;
                        double[] pp = new double[3];
                        for (int d = 0; d < 3; d++) pp[d] = h(smin[s][d] + h(n2(px, va + 2 * d, c) / 4095.0 * sext[s][d]));
                        if (turn) {
                            double w = val(px, va + 6, c) / 63.0;
                            if (w < 0.999) pp = turnv(pp, spiv[s], sax[s], -(1 - w) * sth[s]);
                        }
                        lv[k] = pp;
                    }
                    int tb = blk + 1 + vs * nv;
                    for (int j = 0; j < (cnt & 15); j++) {
                        c.triTests++;
                        int t = tb + 3 * j;
                        int p0 = val(px, t, c), p1 = val(px, t + 1, c);
                        double[][] v = {lv[p0 & 15], lv[(p0 >> 4) | ((p1 & 3) << 2)], lv[p1 >> 2]};
                        double[] e1 = h(sub(v[1], v[0])), e2 = h(sub(v[2], v[0]));
                        double[] pv = h(cross(sd[s], e2));
                        double det = h(dot(e1, pv));
                        if (Math.abs(det) < 1e-14) continue;
                        double id = 1.0 / det;
                        double[] tv = h(sub(so[s], v[0]));
                        double u = h(dot(tv, pv) * id);
                        if (u < 0 || u > 1) continue;
                        double[] qv = h(cross(tv, e1));
                        double vv = h(dot(sd[s], qv) * id);
                        if (vv < 0 || u + vv > 1) continue;
                        double tt = h(dot(e2, qv) * id);
                        if (tt > 0 && tt < best) {
                            best = tt;
                            hitN = Math.abs(sth[s]) > 1e-5 ? turnv(cross(e1, e2), new double[3], sax[s], sth[s]) : cross(e1, e2);
                            hitCol = val(px, t + 2, c);
                        }
                    }
                } else {
                    int first = n2(px, a + 10, c);
                    for (int j = 0; j < Math.min(8, cnt); j++) {
                        c.triTests++;
                        boolean v2 = px[92] + px[93] + px[94] > 0;
                        int vtx0 = px[92] + 64 * px[93] + 4096 * px[94];
                        int t = tri0 + (v2 ? 7 : 12) * (first + j);
                        double[][] v = new double[3][3];
                        int[] ca = new int[3];
                        for (int q = 0; q < 3; q++) {
                            if (v2) {
                                ca[q] = vtx0 + 7 * n2(px, t + 2 * q, c);
                                for (int k = 0; k < 3; k++) {
                                    v[q][k] = h(smin[s][k] + h(n2(px, ca[q] + 2 * k, c) / 4095.0 * sext[s][k]));
                                }
                            } else {
                                for (int k = 0; k < 3; k++) {
                                    v[q][k] = h(smin[s][k] + h(val(px, t + 3 * q + k, c) / 63.0 * sext[s][k]));
                                }
                            }
                        }
                        if (skin[s] && Math.abs(sth[s]) > 1e-5) {
                            double[] ws;
                            if (v2) {
                                ws = new double[]{val(px, ca[0] + 6, c) / 63.0, val(px, ca[1] + 6, c) / 63.0, val(px, ca[2] + 6, c) / 63.0};
                            } else {
                                int wa = val(px, t + 10, c), wb = val(px, t + 11, c);
                                ws = new double[]{(wa & 15) / 15.0, ((wa >> 4) | ((wb & 3) << 2)) / 15.0, (wb >> 2) / 15.0};
                            }
                            for (int q = 0; q < 3; q++) {
                                if (ws[q] < 0.999) v[q] = turnv(v[q], spiv[s], sax[s], -(1 - ws[q]) * sth[s]);
                            }
                        }
                        double[] e1 = h(sub(v[1], v[0])), e2 = h(sub(v[2], v[0]));
                        double[] pv = h(cross(sd[s], e2));
                        double det = h(dot(e1, pv));
                        if (Math.abs(det) < 1e-14) {
                            continue;
                        }
                        if (cull && (det < 0) != INWARD) {      // a back face (outward winding: det > 0 when the ray meets the front)
                            continue;
                        }
                        double id = 1.0 / det;
                        double[] tv = h(sub(so[s], v[0]));
                        double u = h(dot(tv, pv) * id);
                        if (u < 0 || u > 1) {
                            continue;
                        }
                        double[] qv = h(cross(tv, e1));
                        double vv = h(dot(sd[s], qv) * id);
                        if (vv < 0 || u + vv > 1) {
                            continue;
                        }
                        double tt = h(dot(e2, qv) * id);
                        if (tt > 0 && tt < best) {
                            best = tt;
                            hitN = Math.abs(sth[s]) > 1e-5 ? turnv(cross(e1, e2), new double[3], sax[s], sth[s]) : cross(e1, e2);
                            hitCol = val(px, t + (v2 ? 6 : 9), c);
                        }
                    }
                }
                boolean more = false;
                while (sp > 0) {
                    sp--;
                    if (stt[sp] < best) {
                        i = stk[sp];
                        more = true;
                        break;
                    }
                }
                if (!more) {
                    break;
                }
            }
        }
        if (hitN == null) {
            return null;
        }
        int[] rgb = {val(px, 260 + 3 * hitCol, c) * 4, val(px, 261 + 3 * hitCol, c) * 4,
                val(px, 262 + 3 * hitCol, c) * 4};
        return new Hit(best, hitN, rgb);
    }

    // ---------------------------------------------------------------- compare

    static void score(Path out, String arm, Path imgDir, String only) throws Exception {
        Files.createDirectories(imgDir);
        Path mapcolor = out.resolve("mapcolor.json");
        Tris ex = exact(out);
        List<int[]> maps = maps(out, mapcolor);
        boolean cull = arm.contains("cull");
        int bytes = 0;
        for (int[] m : maps) {
            bytes += m.length;
        }
        System.out.println(GSON.toJson(Map.of("arm", arm, "triangles", ex.v().length, "maps", maps.size(), "bytes", bytes)));
        for (View v : views(ex)) {
            if (!only.isEmpty() && !v.name().matches(only)) {
                continue;
            }
            Cam cam = Cam.of(v);
            float[] dr = new float[W * H];
            float[] dj = new float[W * H];
            int[] ref = raster(ex, cam, true, dr);
            Cost cost = new Cost();
            long t0 = System.nanoTime();
            int[] got = j4(maps, cam, v, cull, dj, cost);
            long ms = (System.nanoTime() - t0) / 1_000_000;
            Map<String, Object> m = compare(ref, got);
            m.put("view", v.name());
            m.put("arm", arm);
            double scale = (1280.0 * 720.0) / (W * H);
            m.put("quad_px_720p", Math.round(cost.quadPx * scale));
            m.put("fetches_720p", Math.round(cost.fetches * scale));
            m.put("tri_tests_720p", Math.round(cost.triTests * scale));
            m.put("nodes_720p", Math.round(cost.nodes * scale));
            m.put("sim_ms", ms);
            System.out.println(GSON.toJson(m));
            write(imgDir.resolve(arm + "_" + v.name() + ".png"), ref, got);
        }
    }

    static void winding(Path out) throws Exception {
        Tris ex = exact(out);
        for (View v : views(ex)) {
            if (v.name().contains("@0.25")) continue;
            Cam cam = Cam.of(v);
            float[] d1 = new float[W * H], d2 = new float[W * H];
            int[] all = raster(ex, cam, false, d1);
            int[] cul = raster(ex, cam, true, d2);
            int px = 0, diff = 0;
            for (int i = 0; i < all.length; i++) {
                if (all[i] >= 0) { px++; if (Math.abs(d1[i] - d2[i]) > 1e-4f) diff++; }
            }
            System.out.printf(Locale.ROOT, "%s: %d px, %.2f%% where culling changes the nearest surface%n", v.name(), px, 100.0 * diff / Math.max(1, px));
        }
    }

    /** How far each triangle's colour lands from its own, for two palettes of 64. */
    static void palette(Path out) throws Exception {
        Tris ex = exact(out);
        int n = ex.rgb().length;
        double[][] c = new double[n][3];
        for (int i = 0; i < n; i++) for (int k = 0; k < 3; k++) c[i][k] = ex.rgb()[i][k];
        Map<String, Integer> cnt = new java.util.TreeMap<>();
        Map<String, int[]> key = new HashMap<>();
        for (int[] x : ex.rgb()) { String k = x[0] + "," + x[1] + "," + x[2]; cnt.merge(k, 1, Integer::sum); key.put(k, x); }
        List<String> byUse = new ArrayList<>(cnt.keySet());
        byUse.sort((a, b) -> Integer.compare(cnt.get(b), cnt.get(a)));
        double[][] freq = new double[Math.min(64, byUse.size())][];
        for (int i = 0; i < freq.length; i++) { int[] x = key.get(byUse.get(i)); freq[i] = new double[]{x[0], x[1], x[2]}; }
        double[][] km = MeshKMeans.kmeans2(c, 64, 7).centres();
        for (String arm : new String[]{"by-use", "kmeans64"}) {
            double[][] pal = arm.equals("by-use") ? freq : km;
            double sum = 0, worst = 0; int over20 = 0;
            for (double[] x : c) {
                double b = 1e9;
                for (double[] q : pal) { double d = Math.sqrt(Math.pow(x[0]-q[0],2)+Math.pow(x[1]-q[1],2)+Math.pow(x[2]-q[2],2)); b = Math.min(b, d); }
                sum += b; worst = Math.max(worst, b); if (b > 20) over20++;
            }
            System.out.printf(Locale.ROOT, "%-10s mean %.1f  worst %.1f  triangles off by >20: %d of %d%n", arm, sum / n, worst, over20, n);
        }
    }

    /** Corner precision alone: the exact mesh rastered (culled) against the same mesh with its corners snapped. */
    static void quant(Path out, Path imgs) throws Exception {
        Files.createDirectories(imgs);
        Tris ex = exact(out);
        Tris shipped = decoded(maps(out, out.resolve("mapcolor.json")));
        double[] lo = {1e9, 1e9, 1e9}, hi = {-1e9, -1e9, -1e9};
        for (double[] t : ex.v()) for (int q = 0; q < 9; q++) { lo[q % 3] = Math.min(lo[q % 3], t[q]); hi[q % 3] = Math.max(hi[q % 3], t[q]); }
        Map<String, Tris> arms = new LinkedHashMap<>();
        arms.put("shipped (64 steps a segment box)", shipped);
        for (int bits : new int[]{6, 7, 8, 9, 12}) {
            double[][] v = new double[ex.v().length][9];
            int steps = (1 << bits) - 1;
            for (int t = 0; t < v.length; t++) for (int q = 0; q < 9; q++) {
                int a = q % 3; double e = hi[a] - lo[a];
                v[t][q] = lo[a] + Math.rint((ex.v()[t][q] - lo[a]) / e * steps) / steps * e;
            }
            arms.put("one creature box, " + (steps + 1) + " steps", new Tris(v, ex.rgb()));
        }
        // the colours of 'shipped' are its palette's; give every arm the exact colours so only corners differ
        arms.put("shipped (64 steps a segment box)", new Tris(shipped.v(), shipped.rgb()));
        for (var e : arms.entrySet()) {
            double holes = 0, cerr = 0, wrong = 0; int nv = 0;
            for (View v : views(ex)) {
                if (v.name().endsWith("@0.25")) continue;
                Cam cam = Cam.of(v);
                float[] d1 = new float[W * H], d2 = new float[W * H];
                int[] ref = raster(ex, cam, true, d1);
                int[] got = raster(e.getValue(), cam, true, d2);
                Map<String, Object> m = compare(ref, got);
                holes += (double) m.get("holes_pct"); cerr += (double) m.get("colour_err"); wrong += (double) m.get("wrong_colour_pct"); nv++;
                if (v.name().equals("front@0.9")) write(imgs.resolve(e.getKey().replaceAll("[^a-z0-9]+", "_") + ".png"), ref, got);
            }
            System.out.printf(Locale.ROOT, "%-34s holes %.2f%%  colour err %.1f  wrong %.1f%%%n", e.getKey(), holes / nv, cerr / nv, wrong / nv);
        }
    }

    static Map<String, Object> compare(int[] ref, int[] got) {
        int both = 0, holes = 0, spill = 0, refPx = 0, wrong = 0;
        double err = 0;
        for (int i = 0; i < ref.length; i++) {
            boolean a = ref[i] >= 0, b = got[i] >= 0;
            if (a) {
                refPx++;
            }
            if (a && b) {
                both++;
                double d = rgbDist(ref[i], got[i]);
                err += d;
                if (d > 40) {
                    wrong++;
                }
            } else if (a) {
                holes++;
            } else if (b) {
                spill++;
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ref_px", refPx);
        m.put("holes_pct", pct(holes, Math.max(1, refPx)));
        m.put("spill_pct_of_screen", pct(spill, ref.length));
        m.put("colour_err", both == 0 ? 0 : Math.round(err / both * 10) / 10.0);
        m.put("wrong_colour_pct", pct(wrong, Math.max(1, both)));
        return m;
    }

    static double pct(int a, int b) {
        return Math.round(1000.0 * a / b) / 10.0;
    }

    static double rgbDist(int a, int b) {
        int dr = ((a >> 16) & 255) - ((b >> 16) & 255);
        int dg = ((a >> 8) & 255) - ((b >> 8) & 255);
        int db = (a & 255) - (b & 255);
        return Math.sqrt(dr * dr + dg * dg + db * db);
    }

    static void write(Path f, int[] ref, int[] got) throws IOException {
        BufferedImage im = new BufferedImage(W * 2 + 4, H, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W * 2 + 4; x++) {
                im.setRGB(x, y, 0xffffff);
            }
            for (int x = 0; x < W; x++) {
                int bg = ((x / 16 + y / 16) & 1) == 0 ? 0x9ad0f0 : 0xb8e0f8;
                im.setRGB(x, y, ref[y * W + x] >= 0 ? ref[y * W + x] : bg);
                im.setRGB(W + 4 + x, y, got[y * W + x] >= 0 ? got[y * W + x] : bg);
            }
        }
        ImageIO.write(im, "png", f.toFile());
    }

    // ---------------------------------------------------------------- vectors

    static double[] sub(double[] a, double[] b) {
        return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    static double[] norm(double[] a) {
        double l = Math.sqrt(dot(a, a));
        return l < 1e-30 ? a : new double[]{a[0] / l, a[1] / l, a[2] / l};
    }

    private J4Lab() {
    }

    @SuppressWarnings("unused")
    private static final Map<String, Object> UNUSED = new HashMap<>();
}
