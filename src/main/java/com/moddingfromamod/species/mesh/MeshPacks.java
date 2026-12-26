package com.moddingfromamod.species.mesh;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A detailed creature's J3 and J4 data, built in Java from the triangles step's result ({@code <id>_creature.json},
 * written by the job, {@link MeshPipeline}; was the prototype's {@code hqmesh.py}): the port of the prototype's {@code j3pack.build} and {@code j4pack.build}
 *, held to their output by {@code MeshPacksTest}. Minecraft-free: the map colours come in as data.
 *
 * <p>J3: the creature's triangles as item models on item displays, every triangle a 6x3 data cell in a 7x4 slot of one
 * atlas PNG (corners, per-corner weight, pivot, swing axis), drawn by the constant J3 shader. J4: the same triangles as
 * MAP PIXELS (a bounding-volume tree per part), so a creature made mid-session needs no pack at all. The layouts are
 * documented at the top of {@code j3pack.py} and {@code j4pack.py}.
 *
 * <p>Exactness: Python's {@code round} and {@code np.round} round half to EVEN, so every rounding here is
 * {@link Math#rint}; the prototype's two sorts are stable ({@code kind="stable"}), as {@link List#sort} is.
 */
public final class MeshPacks {

    static final int SLOT_W = 7;
    static final int SLOT_H = 4;
    static final int COLS = 64;
    static final int[][] J2_MARK = {{77, 69, 83}, {83, 72, 49}, {83, 72, 50}, {83, 72, 51}};   // M0 TL, M1 BL, M2 BR, M3 TR
    static final int[] J4_MARK = {37, 3, 58, 21};
    static final int[] MODS = {180, 220, 255, 135};
    static final int RING0 = 512;
    static final int ENTRY = 42;
    static final int NODE0 = 1024;
    static final int NODE_PX = 12;
    // a leaf's block: its corner count, its corners (x, y, z at 12 bits, 2 px each, in the segment's box; on a limb
    // also its weight), then its triangles (three 4-bit corner numbers in 2 px, and a palette colour)
    static final int TRI_PX = 3;
    static final int VTX_PX = 6;                        // a corner on the body; on a limb, one more for its weight
    static final int FORMAT_AT = 95;                    // 3: leaf blocks (0 on a map packed before them)
    static final int FORMAT = 3;
    static final int LEAF = 4;
    static final int CAP = 128 * 128;

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final Gson PRETTY = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();

    private MeshPacks() {
    }

    /** The triangles step's result, as the prototype hqmesh.py's {@code creature_json} wrote it. */
    record Creature(String label, int[][] tri, int[][] cols, double[][] wv, List<Map<String, Double>> wt, String[] disp,
                    List<String> limbs, JsonObject skin, Map<String, double[]> axes, double[] centre, double floor,
                    JsonElement clips, JsonElement roots) {

        String rid() {
            int i = label.indexOf('-');
            return (i < 0 ? label : label.substring(i + 1)).toLowerCase(java.util.Locale.ROOT);
        }

        List<String> parts() {
            List<String> p = new ArrayList<>();
            p.add("body");
            p.addAll(limbs);
            return p;
        }

        double[] v(int t, int k) {
            return wv[tri[t][k]];
        }
    }

    static Creature read(Path f) throws IOException {
        JsonObject o = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
        JsonArray tv = o.getAsJsonArray("tri_v");
        int[][] tri = new int[tv.size()][];
        for (int i = 0; i < tri.length; i++) {
            JsonArray a = tv.get(i).getAsJsonArray();
            tri[i] = new int[]{a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt()};
        }
        JsonArray cs = o.getAsJsonArray("cols");
        int[][] cols = new int[cs.size()][];
        for (int i = 0; i < cols.length; i++) {
            JsonArray a = cs.get(i).getAsJsonArray();
            cols[i] = new int[]{a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt()};
        }
        JsonArray vs = o.getAsJsonArray("wv");
        double[][] wv = new double[vs.size()][];
        for (int i = 0; i < wv.length; i++) {
            wv[i] = vec(vs.get(i).getAsJsonArray());
        }
        List<Map<String, Double>> wt = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray("wt")) {
            Map<String, Double> m = new LinkedHashMap<>();
            e.getAsJsonObject().entrySet().forEach(x -> m.put(x.getKey(), x.getValue().getAsDouble()));
            wt.add(m);
        }
        JsonArray ds = o.getAsJsonArray("disp");
        String[] disp = new String[ds.size()];
        for (int i = 0; i < disp.length; i++) {
            disp[i] = ds.get(i).getAsString();
        }
        List<String> limbs = new ArrayList<>();
        o.getAsJsonArray("limbs").forEach(e -> limbs.add(e.getAsString()));
        Map<String, double[]> axes = new LinkedHashMap<>();
        o.getAsJsonObject("axes").entrySet().forEach(e -> axes.put(e.getKey(), vec(e.getValue().getAsJsonArray())));
        return new Creature(o.get("label").getAsString(), tri, cols, wv, wt, disp, limbs, o.getAsJsonObject("skin"), axes,
                vec(o.getAsJsonArray("centre")), o.get("floor").getAsDouble(), o.get("clips"), o.get("roots"));
    }

    private static double[] vec(JsonArray a) {
        double[] v = new double[a.size()];
        for (int i = 0; i < v.length; i++) {
            v[i] = a.get(i).getAsDouble();
        }
        return v;
    }

    /** Fit frame -> the mesh's own frame (blocks, centred, feet at 0), mirrored in X as the rig draws a sculpt. */
    static double[] world(double[] v, double[] centre, double floor) {
        return new double[]{(v[0] - centre[0]) / 16.0, (v[1] - floor) / 16.0, -((v[2] - centre[1]) / 16.0)};
    }

    static double[] joint(Creature c, String p) {
        return world(vec(c.skin().getAsJsonObject(p).getAsJsonArray("joint")), c.centre(), c.floor());
    }

    /** A limb's swing axis in the mesh frame (the rig's turned half a turn about Y): x and z negated. */
    static double[] meshAxis(Creature c, String p) {
        double[] a = c.axes().getOrDefault(p, new double[]{1, 0, 0}).clone();
        a[0] = -a[0];
        a[2] = -a[2];
        return a;
    }

    /** What the build made: the J3 info's file name, the J4 summary. */
    public record Result(String id, int triangles, int maps, List<Integer> segments) {
    }

    /** Build both from {@code dir/<id>_creature.json} into {@code dir}: {@code <id>.json}, {@code j3pack/}, {@code <id>_j4.json}. */
    public static Result build(Path dir, String id, Map<Integer, Integer> mapColours) throws IOException {
        return build(read(dir.resolve(id + "_creature.json")), dir, mapColours);
    }

    /** Build both from a creature made in Java ({@link MeshCreature}) into {@code dir}. */
    public static Result build(Creature c, Path dir, Map<Integer, Integer> mapColours) throws IOException {
        j3(c, dir);
        return j4(c, dir, mapColours);
    }

    // ---------------------------------------------------------------------------------------------------------------- J3

    static int[] enc(double v) {
        long q = (long) Math.rint((v + 8.0) * 4096.0);
        q = Math.max(0, Math.min(65535, q));
        return new int[]{(int) (q >> 8), (int) (q & 255)};
    }

    private static double norm(double[] a, double[] b) {
        double x = a[0] - b[0];
        double y = a[1] - b[1];
        double z = a[2] - b[2];
        return Math.sqrt(x * x + y * y + z * z);
    }

    private static double round(double x, int places) {
        double s = Math.pow(10, places);
        return Math.rint(x * s) / s;
    }

    static void j3(Creature c, Path out) throws IOException {
        String rid = c.rid();
        Path pack = out.resolve("j3pack");
        MeshShaderPack.deleteTree(pack);
        Path tex = pack.resolve("assets/j3/textures/item");
        Path models = pack.resolve("assets/j3/models/item");
        Path items = pack.resolve("assets/j3/items");
        Files.createDirectories(tex);
        Files.createDirectories(models);
        Files.createDirectories(items);
        List<String> parts = c.parts();
        List<Object[]> cells = new ArrayList<>();                       // part, vertex ids in order, colour
        for (String p : parts) {
            for (int ti = 0; ti < c.tri().length; ti++) {
                if (!c.disp()[ti].equals(p)) {
                    continue;
                }
                int[] t = c.tri()[ti];
                cells.add(new Object[]{p, new int[]{t[0], t[1], t[2]}, c.cols()[ti]});
                cells.add(new Object[]{p, new int[]{t[2], t[1], t[0]}, c.cols()[ti]});
            }
        }
        int n = cells.size();
        int rows = (n + COLS - 1) / COLS;
        int tw = COLS * SLOT_W;
        int th = rows * SLOT_H;
        int[] img = new int[tw * th];                                   // ARGB
        Arrays.fill(img, 0xFF000000);
        Map<String, List<int[]>> faces = new LinkedHashMap<>();
        parts.forEach(p -> faces.put(p, new ArrayList<>()));
        int[][] corner = {{2, 0, 3, 0}, {4, 0, 0, 1}, {1, 1, 2, 1}};
        for (int i = 0; i < n; i++) {
            String p = (String) cells.get(i)[0];
            int[] vs = (int[]) cells.get(i)[1];
            int[] col = (int[]) cells.get(i)[2];
            int x0 = (i % COLS) * SLOT_W;
            int y0 = (i / COLS) * SLOT_H;
            Map<Long, int[]> px = new LinkedHashMap<>();
            px.put(key(0, 0), J2_MARK[0]);
            px.put(key(0, 2), J2_MARK[1]);
            px.put(key(5, 2), J2_MARK[2]);
            px.put(key(5, 0), J2_MARK[3]);
            px.put(key(1, 0), new int[]{col[0], col[1], col[2]});
            for (int k = 0; k < 3; k++) {
                double[] v = c.wv()[vs[k]];
                int[] x = enc(v[0]);
                int[] y = enc(v[1]);
                int[] z = enc(v[2]);
                px.put(key(corner[k][0], corner[k][1]), new int[]{x[0], x[1], y[0]});
                px.put(key(corner[k][2], corner[k][3]), new int[]{y[1], z[0], z[1]});
            }
            int[] w = new int[3];
            for (int k = 0; k < 3; k++) {
                double wk = p.equals("body") ? 0.0 : c.wt().get(vs[k]).getOrDefault(p, 0.0);
                w[k] = (int) Math.rint(Math.min(Math.max(wk, 0), 1) * 255);
            }
            px.put(key(3, 1), w);
            double[] piv;
            double[] ax;
            if (!p.equals("body")) {
                piv = joint(c, p);
                ax = meshAxis(c, p);
            } else {
                piv = new double[3];
                ax = new double[]{1, 0, 0};
            }
            int[] x = enc(piv[0]);
            int[] y = enc(piv[1]);
            int[] z = enc(piv[2]);
            px.put(key(4, 1), new int[]{x[0], x[1], y[0]});
            px.put(key(5, 1), new int[]{y[1], z[0], z[1]});
            int[] a = new int[3];
            for (int k = 0; k < 3; k++) {
                a[k] = (int) Math.rint(Math.max(-127, Math.min(127, ax[k] * 127))) + 128;
            }
            px.put(key(1, 2), a);
            for (var e : px.entrySet()) {
                int dx = (int) (e.getKey() >> 32);
                int dy = (int) (long) e.getKey().intValue();
                int[] rgb = e.getValue();
                img[(y0 + dy) * tw + x0 + dx] = 0xFF000000 | (rgb[0] << 16) | (rgb[1] << 8) | rgb[2];
            }
            faces.get(p).add(new int[]{x0, y0});
        }
        BufferedImage bi = new BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB);
        bi.setRGB(0, 0, tw, th, img, 0, tw);
        javax.imageio.ImageIO.write(bi, "png", tex.resolve(rid + ".png").toFile());
        double su = 16.0 / tw;
        double sv = 16.0 / th;
        for (var f : faces.entrySet()) {
            JsonArray elements = new JsonArray();
            for (int[] xy : f.getValue()) {
                JsonObject el = new JsonObject();
                el.add("from", nums(8, 8, 8));
                el.add("to", nums(8.001, 8.001, 8.001));      // a point: the display draws at scale 1
                JsonObject south = new JsonObject();
                south.add("uv", nums(xy[0] * su, xy[1] * sv, (xy[0] + 6) * su, (xy[1] + 3) * sv));
                south.addProperty("texture", "#d");
                south.addProperty("tintindex", 0);
                JsonObject fs = new JsonObject();
                fs.add("south", south);
                el.add("faces", fs);
                elements.add(el);
            }
            JsonObject model = new JsonObject();
            JsonObject textures = new JsonObject();
            textures.addProperty("d", "j3:item/" + rid);
            textures.addProperty("particle", "j3:item/" + rid);
            model.add("textures", textures);
            model.add("elements", elements);
            Files.writeString(models.resolve(rid + "_" + f.getKey() + ".json"), GSON.toJson(model));
            JsonObject tint = new JsonObject();
            tint.addProperty("type", "minecraft:custom_model_data");
            tint.addProperty("index", 0);
            tint.addProperty("default", 0x808080);
            JsonArray tints = new JsonArray();
            tints.add(tint);
            JsonObject m = new JsonObject();
            m.addProperty("type", "minecraft:model");
            m.addProperty("model", "j3:item/" + rid + "_" + f.getKey());
            m.add("tints", tints);
            JsonObject item = new JsonObject();
            item.add("model", m);
            Files.writeString(items.resolve(rid + "_" + f.getKey() + ".json"), GSON.toJson(item));
        }
        JsonObject info = new JsonObject();
        info.addProperty("label", c.label());
        info.addProperty("id", rid);
        info.add("parts", strings(parts));
        JsonObject fc = new JsonObject();
        faces.forEach((p, l) -> fc.addProperty(p, l.size()));
        info.add("faces", fc);
        info.add("texture", nums(tw, th));
        JsonObject axes = new JsonObject();
        for (String p : c.limbs()) {
            double[] a = c.axes().get(p);
            axes.add(p, nums(round(a[0], 3), round(a[1], 3), round(a[2], 3)));
        }
        info.add("axes", axes);
        info.add("clips", c.clips());
        info.add("roots", c.roots());
        JsonObject raise = new JsonObject();
        for (String p : c.limbs()) {
            raise.addProperty(p, raiseSign(c, p));
        }
        info.add("raise", raise);
        JsonObject grips = new JsonObject();
        for (String p : c.limbs()) {
            if (p.startsWith("arm")) {
                grips.add(p, nums(grip(c, p)));
            }
        }
        info.add("grips", grips);
        JsonObject pivots = new JsonObject();
        for (String p : c.limbs()) {
            double[] j = joint(c, p);
            pivots.add(p, nums(round(j[0], 4), round(j[1], 4), round(j[2], 4)));
        }
        info.add("pivots", pivots);
        Files.writeString(out.resolve(rid + ".json"), PRETTY.toJson(info));
    }

    private static long key(int x, int y) {
        return ((long) x << 32) | (y & 0xFFFFFFFFL);
    }

    private static JsonArray nums(double... v) {
        JsonArray a = new JsonArray();
        for (double d : v) {
            if (d == Math.rint(d) && Math.abs(d) < 1e15) {
                a.add((long) d);
            } else {
                a.add(d);
            }
        }
        return a;
    }

    private static JsonArray strings(List<String> v) {
        JsonArray a = new JsonArray();
        v.forEach(a::add);
        return a;
    }

    /** The vertex ids of the part's triangles, sorted, without repeats (np.unique). */
    private static int[] partVertices(Creature c, String part) {
        java.util.TreeSet<Integer> s = new java.util.TreeSet<>();
        for (int t = 0; t < c.tri().length; t++) {
            if (c.disp()[t].equals(part)) {
                for (int v : c.tri()[t]) {
                    s.add(v);
                }
            }
        }
        return s.stream().mapToInt(Integer::intValue).toArray();
    }

    private static int argmax(int[] ids, double[][] wv, double[] from) {
        int best = ids[0];
        double bd = Double.NEGATIVE_INFINITY;
        for (int v : ids) {
            double d = norm(wv[v], from);
            if (d > bd) {
                bd = d;
                best = v;
            }
        }
        return best;
    }

    /** +1 or -1: the sign of the swing that lifts this limb's far end forward (toward the mesh's +Z). */
    static int raiseSign(Creature c, String part) {
        double[] piv = joint(c, part);
        double[] ax = meshAxis(c, part);
        int[] mine = partVertices(c, part);
        double[] far = c.wv()[argmax(mine, c.wv(), piv)];
        double[] tip = {far[0] - piv[0], far[1] - piv[1], far[2] - piv[2]};
        double len = Math.sqrt(ax[0] * ax[0] + ax[1] * ax[1] + ax[2] * ax[2]);
        double[] k = {ax[0] / len, ax[1] / len, ax[2] / len};
        double t = 0.5;
        double[] cr = {k[1] * tip[2] - k[2] * tip[1], k[2] * tip[0] - k[0] * tip[2], k[0] * tip[1] - k[1] * tip[0]};
        double dot = k[0] * tip[0] + k[1] * tip[1] + k[2] * tip[2];
        double z = tip[2] * Math.cos(t) + cr[2] * Math.sin(t) + k[2] * dot * (1 - Math.cos(t));
        return z > tip[2] ? 1 : -1;
    }

    /** Where this arm holds an item: five sixths of the way from its joint to the tip of the piece connected to it. */
    static double[] grip(Creature c, String part) {
        double[] piv = joint(c, part);
        Map<Integer, Integer> up = new HashMap<>();
        java.util.function.IntUnaryOperator find = a -> {
            while (up.getOrDefault(a, a) != a) {
                int ua = up.get(a);
                up.put(a, up.getOrDefault(ua, ua));
                a = up.get(a);
            }
            return a;
        };
        for (int t = 0; t < c.tri().length; t++) {
            if (!c.disp()[t].equals(part)) {
                continue;
            }
            int r0 = find.applyAsInt(c.tri()[t][0]);
            for (int k = 1; k < 3; k++) {
                int r = find.applyAsInt(c.tri()[t][k]);
                if (r != r0) {
                    up.put(r, r0);
                }
            }
        }
        int[] mine = partVertices(c, part);
        int near = mine[0];
        double nd = Double.POSITIVE_INFINITY;
        for (int v : mine) {
            double d = norm(c.wv()[v], piv);
            if (d < nd) {
                nd = d;
                near = v;
            }
        }
        int root = find.applyAsInt(near);
        int[] piece = Arrays.stream(mine).filter(v -> find.applyAsInt(v) == root).toArray();
        double[] tip = c.wv()[argmax(piece, c.wv(), piv)];
        double f = 10.0 / 12.0;
        return new double[]{round(piv[0] + (tip[0] - piv[0]) * f, 4), round(piv[1] + (tip[1] - piv[1]) * f, 4),
                round(piv[2] + (tip[2] - piv[2]) * f, 4)};
    }

    // ---------------------------------------------------------------------------------------------------------------- J4

    /**
     * The 64 map colour ids J4 writes values with: value v is written as the id whose drawn colour has
     * {@code (red + blue) & 63 == v}, the first such id in id order ({@code j4pack.code}).
     */
    static int[] codeIds(Map<Integer, Integer> base) {
        TreeMap<Integer, int[]> cols = new TreeMap<>();
        for (var e : base.entrySet()) {
            int b = e.getKey();
            if (b == 0) {
                continue;
            }
            int rgb = e.getValue();
            int r = (rgb >> 16) & 255;
            int g = (rgb >> 8) & 255;
            int bl = rgb & 255;
            for (int s = 0; s < 4; s++) {
                int m = MODS[s];
                cols.put(b * 4 + s, new int[]{r * m / 255, g * m / 255, bl * m / 255});
            }
        }
        int[] ids = new int[64];
        for (int v = 0; v < 64; v++) {
            final int want = v;
            ids[v] = cols.entrySet().stream().filter(e -> ((e.getValue()[0] + e.getValue()[2]) & 63) == want)
                    .findFirst().orElseThrow(() -> new IllegalStateException("no map colour codes " + want)).getKey();
        }
        return ids;
    }

    static void num(int[] px, int i, long v, int n) {
        for (int k = 0; k < n; k++) {
            px[i + k] = (int) ((v >> (6 * k)) & 63);
        }
    }

    /** A coordinate at 12 bits (0..4095) across its segment's box: about half a millimetre on a creature. */
    static int q12(double x, double lo, double ext) {
        return (int) Math.max(0, Math.min(4095, Math.rint((x - lo) / Math.max(ext, 1e-9) * 4095.0)));
    }

    /** A leaf's corners: each vertex its triangles use, once, in the order they first use it. */
    static List<Integer> leafCorners(Creature c, int[] tris) {
        List<Integer> vs = new ArrayList<>();
        for (int t : tris) {
            for (int k = 0; k < 3; k++) {
                if (!vs.contains(c.tri()[t][k])) {
                    vs.add(c.tri()[t][k]);
                }
            }
        }
        return vs;
    }

    static int leafPx(int corners, int tris, boolean limb) {
        return 1 + (VTX_PX + (limb ? 1 : 0)) * corners + TRI_PX * tris;
    }

    /** What a segment of these triangles takes in a map: its tree's nodes and its leaves' blocks. */
    static int cost(Creature c, double[][][] V, int[] tids, boolean limb) {
        int n = 0;
        for (Node nd : bvh(tids, V, new ArrayList<>())) {
            n += NODE_PX + (nd.tris == null ? 0 : leafPx(leafCorners(c, nd.tris).size(), nd.tris.length, limb));
        }
        return n;
    }

    /** The most of {@code tids}' leading triangles whose segment fits in {@code room} pixels (0: none). */
    static int fits(Creature c, double[][][] V, int[] tids, int room, boolean limb) {
        if (cost(c, V, tids, limb) <= room) {
            return tids.length;
        }
        int lo = 0, hi = tids.length;                    // lo fits, hi does not
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (cost(c, V, Arrays.copyOfRange(tids, 0, mid), limb) <= room) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    static int q7(double x, double lo, double ext, int mode) {
        double t = (x - lo) / Math.max(ext, 1e-9) * 63.0;
        t = mode < 0 ? Math.floor(t) : mode > 0 ? Math.ceil(t) : Math.rint(t);
        return (int) Math.max(0, Math.min(63, t));
    }

    /** A tree node: its box, its triangles (a leaf) or its second child (inner), and where the walk skips to. */
    static final class Node {
        double[] lo;
        double[] hi;
        int[] tris;
        int skip;
        int right = -1;
        int first;
        double[] segLo;
        double[] segExt;
        String part;
    }

    /** Surface-area-heuristic split on every axis, leaves of at most LEAF triangles, depth-first with skip pointers. */
    static List<Node> bvh(int[] idx, double[][][] V, List<Integer> order) {
        List<Node> nodes = new ArrayList<>();
        rec(idx, V, nodes);
        for (Node n : nodes) {
            if (n.tris != null) {
                for (int t : n.tris) {
                    order.add(t);
                }
            }
        }
        return nodes;
    }

    private static void rec(int[] ids, double[][][] V, List<Node> nodes) {
        int me = nodes.size();
        Node node = new Node();
        nodes.add(node);
        double[] lo = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
        double[] hi = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (int t : ids) {
            for (double[] v : V[t]) {
                for (int a = 0; a < 3; a++) {
                    lo[a] = Math.min(lo[a], v[a]);
                    hi[a] = Math.max(hi[a], v[a]);
                }
            }
        }
        node.lo = lo;
        node.hi = hi;
        if (ids.length <= LEAF) {
            node.tris = ids.clone();
        } else {
            double bestCost = 0;
            int[] bestSrt = null;
            int bestM = 0;
            int n = ids.length;
            for (int ax = 0; ax < 3; ax++) {
                final int axis = ax;
                Integer[] boxed = Arrays.stream(ids).boxed().toArray(Integer[]::new);
                double[] cen = new double[V.length];
                for (int t : ids) {
                    cen[t] = (V[t][0][axis] + V[t][1][axis] + V[t][2][axis]) / 3.0;
                }
                Arrays.sort(boxed, Comparator.comparingDouble(t -> cen[t]));   // stable, as kind="stable"
                int[] srt = Arrays.stream(boxed).mapToInt(Integer::intValue).toArray();
                double[][] tmin = new double[n][3];
                double[][] tmax = new double[n][3];
                for (int i = 0; i < n; i++) {
                    for (int a = 0; a < 3; a++) {
                        tmin[i][a] = Math.min(Math.min(V[srt[i]][0][a], V[srt[i]][1][a]), V[srt[i]][2][a]);
                        tmax[i][a] = Math.max(Math.max(V[srt[i]][0][a], V[srt[i]][1][a]), V[srt[i]][2][a]);
                    }
                }
                double[][] loC = new double[n][3];
                double[][] hiC = new double[n][3];
                double[][] loR = new double[n][3];
                double[][] hiR = new double[n][3];
                for (int i = 0; i < n; i++) {
                    for (int a = 0; a < 3; a++) {
                        loC[i][a] = i == 0 ? tmin[0][a] : Math.min(loC[i - 1][a], tmin[i][a]);
                        hiC[i][a] = i == 0 ? tmax[0][a] : Math.max(hiC[i - 1][a], tmax[i][a]);
                    }
                }
                for (int i = n - 1; i >= 0; i--) {
                    for (int a = 0; a < 3; a++) {
                        loR[i][a] = i == n - 1 ? tmin[i][a] : Math.min(loR[i + 1][a], tmin[i][a]);
                        hiR[i][a] = i == n - 1 ? tmax[i][a] : Math.max(hiR[i + 1][a], tmax[i][a]);
                    }
                }
                int j = -1;
                double jc = 0;
                for (int k = 1; k < n; k++) {
                    double cost = area(loC[k - 1], hiC[k - 1]) * k + area(loR[k], hiR[k]) * (n - k);
                    if (j < 0 || cost < jc) {
                        j = k - 1;
                        jc = cost;
                    }
                }
                if (bestSrt == null || jc < bestCost) {
                    bestCost = jc;
                    bestSrt = srt;
                    bestM = j + 1;
                }
            }
            rec(Arrays.copyOfRange(bestSrt, 0, bestM), V, nodes);
            node.right = nodes.size();
            rec(Arrays.copyOfRange(bestSrt, bestM, bestSrt.length), V, nodes);
        }
        node.skip = nodes.size();
    }

    private static double area(double[] l, double[] h) {
        double d0 = Math.max(h[0] - l[0], 0);
        double d1 = Math.max(h[1] - l[1], 0);
        double d2 = Math.max(h[2] - l[2], 0);
        return d0 * d1 + d1 * d2 + d2 * d0;
    }

    static Result j4(Creature c, Path out, Map<Integer, Integer> mapColours) throws IOException {
        int[] ids = codeIds(mapColours);
        String rid = c.rid();
        List<String> parts = c.parts();
        int T = c.tri().length;
        double[][][] V = new double[T][3][];
        for (int t = 0; t < T; t++) {
            for (int k = 0; k < 3; k++) {
                V[t][k] = c.v(t, k);
            }
        }
        double[][] W = new double[T][3];
        for (int t = 0; t < T; t++) {
            String p = c.disp()[t];
            for (int k = 0; k < 3; k++) {
                W[t][k] = p.equals("body") ? 0.0 : Math.min(1.0, Math.max(0.0, c.wt().get(c.tri()[t][k]).getOrDefault(p, 0.0)));
            }
        }
        Map<String, double[]> piv = new HashMap<>();
        Map<String, double[]> axv = new HashMap<>();
        for (String p : parts) {
            piv.put(p, p.equals("body") ? new double[3] : joint(c, p));
            double[] a = meshAxis(c, p);
            double len = Math.max(1e-9, Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]));
            axv.put(p, new double[]{a[0] / len, a[1] / len, a[2] / len});
        }
        // palette: the 64 most used colours (ties in colour order), each triangle to its nearest
        TreeMap<int[], Integer> count = new TreeMap<>(Arrays::compare);
        for (int[] col : c.cols()) {
            count.merge(new int[]{col[0], col[1], col[2]}, 1, Integer::sum);
        }
        List<Map.Entry<int[], Integer>> byUse = new ArrayList<>(count.entrySet());
        byUse.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        int palN = Math.min(64, byUse.size());
        double[][] pal = new double[palN][];
        for (int i = 0; i < palN; i++) {
            int[] k = byUse.get(i).getKey();
            pal[i] = new double[]{k[0], k[1], k[2]};
        }
        if (byUse.size() > 64) {
            // more colours than a map holds: 64 k-means centres, not the 64 most used, so a small patch of its own
            // colour (an eye, a button) keeps one. The most-used 64 gave a character's 994 colours a worst triangle 89 off and
            // lost his green eyes; k-means: worst 31, 12 triangles over 20 off instead of 291 (2026-12-24)
            double[][] all = new double[c.cols().length][];
            for (int t = 0; t < all.length; t++) {
                all[t] = new double[]{c.cols()[t][0], c.cols()[t][1], c.cols()[t][2]};
            }
            double[][] km = MeshKMeans.kmeans2(all, 64, 7).centres();
            for (int i = 0; i < 64; i++) {
                for (int a = 0; a < 3; a++) {
                    pal[i][a] = Math.max(0, Math.min(255, Math.rint(km[i][a])));
                }
            }
        }
        int[] ci = new int[T];
        for (int t = 0; t < T; t++) {
            int best = 0;
            double bd = Double.POSITIVE_INFINITY;
            for (int i = 0; i < palN; i++) {
                double dr = c.cols()[t][0] - pal[i][0];
                double dg = c.cols()[t][1] - pal[i][1];
                double db = c.cols()[t][2] - pal[i][2];
                double d = dr * dr + dg * dg + db * db;
                if (d < bd) {
                    bd = d;
                    best = i;
                }
            }
            ci[t] = best;
        }
        double ylo = Double.POSITIVE_INFINITY;
        double yhi = Double.NEGATIVE_INFINITY;
        for (double[][] tv : V) {
            for (double[] v : tv) {
                ylo = Math.min(ylo, v[1]);
                yhi = Math.max(yhi, v[1]);
            }
        }
        double ymid = (ylo + yhi) / 2;
        // segments: per part, split across maps by what they really take (nodes, triangles and their own vertices),
        // at most 4 a map (the shader passes them per vertex)
        final int budget = CAP - NODE0;
        List<List<Object[]>> maps = new ArrayList<>();
        List<Object[]> cur = new ArrayList<>();
        int used = 0;
        for (String p : parts) {
            int[] tids = java.util.stream.IntStream.range(0, T).filter(t -> c.disp()[t].equals(p)).toArray();
            while (tids.length > 0) {
                int take = cur.size() >= 4 ? 0 : fits(c, V, tids, budget - used, !p.equals("body"));
                if (take <= 0) {
                    if (cur.isEmpty()) {
                        throw new IllegalStateException(rid + ": a J4 segment cannot fit an empty map");
                    }
                    maps.add(cur);
                    cur = new ArrayList<>();
                    used = 0;
                    continue;
                }
                int[] seg = Arrays.copyOfRange(tids, 0, take);
                cur.add(new Object[]{p, seg});
                used += cost(c, V, seg, !p.equals("body"));
                tids = Arrays.copyOfRange(tids, take, tids.length);
            }
        }
        if (!cur.isEmpty()) {
            maps.add(cur);
        }
        JsonArray blobs = new JsonArray();
        for (List<Object[]> segs : maps) {
            int[] px = new int[CAP];
            System.arraycopy(J4_MARK, 0, px, 0, 4);
            px[4] = 1;                                                   // hidden until the server places it
            px[5] = parts.size();
            px[6] = segs.size();
            double[] loS = {1e9, 1e9, 1e9};
            double[] hiS = {-1e9, -1e9, -1e9};
            for (Object[] sg : segs) {
                String sp = (String) sg[0];
                int[] st = (int[]) sg[1];
                if (sp.equals("body")) {
                    for (int t : st) {
                        for (double[] v : V[t]) {
                            for (int a = 0; a < 3; a++) {
                                loS[a] = Math.min(loS[a], v[a]);
                                hiS[a] = Math.max(hiS[a], v[a]);
                            }
                        }
                    }
                } else {
                    double r = 0;
                    double[] pv = piv.get(sp);
                    for (int t : st) {
                        for (double[] v : V[t]) {
                            r = Math.max(r, norm(v, pv));
                        }
                    }
                    for (int a = 0; a < 3; a++) {
                        loS[a] = Math.min(loS[a], pv[a] - r);
                        hiS[a] = Math.max(hiS[a], pv[a] + r);
                    }
                }
            }
            double[] cen = {(loS[0] + hiS[0]) / 2, (loS[1] + hiS[1]) / 2, (loS[2] + hiS[2]) / 2};
            double rm = norm(hiS, loS) / 2 * 1.05 + 0.05;
            num(px, 7, (long) (rm * 256) + 1, 2);
            num(px, 9, (long) Math.rint(cen[1] * 256) + 2048, 2);
            num(px, 16, (long) Math.rint(cen[0] * 256) + 2048, 2);
            num(px, 18, (long) Math.rint(cen[2] * 256) + 2048, 2);
            num(px, 11, (long) (rm * 256) + 1, 2);
            for (int pi = 0; pi < parts.size(); pi++) {
                String p = parts.get(pi);
                for (int k = 0; k < 3; k++) {
                    num(px, 20 + 9 * pi + 2 * k, (long) Math.rint(piv.get(p)[k] * 256) + 2048, 2);
                    px[20 + 9 * pi + 6 + k] = (int) Math.rint(axv.get(p)[k] * 31) + 32;
                }
            }
            for (int k = 0; k < 64; k++) {
                for (int j = 0; j < 3; j++) {
                    px[260 + 3 * k + j] = (k < palN ? (int) pal[k][j] : 0) >> 2;
                }
            }
            List<Node> nodesAll = new ArrayList<>();
            for (int si = 0; si < segs.size(); si++) {
                String p = (String) segs.get(si)[0];
                int[] tids = (int[]) segs.get(si)[1];
                double[] lo = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
                double[] hi = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
                for (int t : tids) {
                    for (double[] v : V[t]) {
                        for (int a = 0; a < 3; a++) {
                            lo[a] = Math.min(lo[a], v[a]);
                            hi[a] = Math.max(hi[a], v[a]);
                        }
                    }
                }
                double[] ext = new double[3];
                for (int a = 0; a < 3; a++) {
                    lo[a] -= 1e-3;
                    hi[a] += 1e-3;
                    ext[a] = hi[a] - lo[a];
                }
                int base = 100 + 20 * si;
                px[base] = parts.indexOf(p);
                px[base + 1] = p.equals("body") ? 0 : 1;
                // the box in 1/256 block: its start rounded down and its length measured from THAT start, so it still
                // reaches the far edge (measured from the true start it fell up to 1/256 short, and corners past it
                // were clamped: hidden at 6 bits, a quarter-millimetre step at 12)
                double[] qlo = new double[3];
                double[] qext = new double[3];
                for (int k = 0; k < 3; k++) {
                    long l = (long) Math.floor(lo[k] * 256);
                    long e = (long) Math.ceil((lo[k] + ext[k]) * 256) - l;
                    num(px, base + 2 + 2 * k, l + 2048, 2);
                    num(px, base + 8 + 2 * k, e, 2);
                    qlo[k] = l / 256.0;
                    qext[k] = e / 256.0;
                }
                int start = nodesAll.size();
                List<Integer> order = new ArrayList<>();
                List<Node> nodes = bvh(tids, V, order);
                for (Node nd : nodes) {
                    nd.skip += start;
                    if (nd.right >= 0) {
                        nd.right += start;
                    }
                    nd.segLo = qlo;
                    nd.segExt = qext;
                    nd.part = p;
                }
                nodesAll.addAll(nodes);
                num(px, base + 14, start, 2);
                num(px, base + 16, nodesAll.size(), 2);
            }
            int tri0 = NODE0 + NODE_PX * nodesAll.size();
            num(px, 13, tri0, 3);
            // the leaves' blocks, in tree order: each leaf carries its own corners, so a pixel reads a corner once a
            // leaf rather than once a triangle (a corner two leaves share is in both, at the same 12-bit value, so the
            // seam between them cannot open)
            px[FORMAT_AT] = FORMAT;
            int at = tri0;
            for (Node nd : nodesAll) {
                if (nd.tris == null) {
                    continue;
                }
                boolean limb = !nd.part.equals("body");
                List<Integer> vs = leafCorners(c, nd.tris);
                if (vs.size() > 16) {
                    throw new IllegalStateException(rid + ": a J4 leaf with " + vs.size() + " corners");
                }
                if (at + leafPx(vs.size(), nd.tris.length, limb) > CAP) {
                    throw new IllegalStateException(rid + ": a J4 map overflows at " + at);
                }
                nd.first = at - tri0;
                px[at] = vs.size();
                int va = at + 1;
                for (int v : vs) {
                    int t = -1, k = -1;
                    for (int tt : nd.tris) {
                        for (int kk = 0; kk < 3 && t < 0; kk++) {
                            if (c.tri()[tt][kk] == v) {
                                t = tt;
                                k = kk;
                            }
                        }
                    }
                    for (int d = 0; d < 3; d++) {
                        num(px, va + 2 * d, q12(V[t][k][d], nd.segLo[d], nd.segExt[d]), 2);
                    }
                    if (limb) {
                        px[va + 6] = (int) Math.rint(W[t][k] * 63);
                    }
                    va += VTX_PX + (limb ? 1 : 0);
                }
                for (int tt : nd.tris) {
                    int[] q = new int[3];
                    for (int k = 0; k < 3; k++) {
                        q[k] = vs.indexOf(c.tri()[tt][k]);
                    }
                    px[va] = q[0] | (q[1] & 3) << 4;
                    px[va + 1] = q[1] >> 2 | q[2] << 2;
                    px[va + 2] = ci[tt];
                    va += TRI_PX;
                }
                at = va;
            }
            for (int ni = 0; ni < nodesAll.size(); ni++) {
                Node nd = nodesAll.get(ni);
                int a = NODE0 + NODE_PX * ni;
                for (int k = 0; k < 3; k++) {
                    px[a + k] = q7(nd.lo[k], nd.segLo[k], nd.segExt[k], -1);
                    px[a + 3 + k] = q7(nd.hi[k], nd.segLo[k], nd.segExt[k], 1);
                }
                double sl = 0.0;
                if (!nd.part.equals("body")) {
                    double[] pv = piv.get(nd.part);
                    for (int m = ni; m < nd.skip; m++) {          // a leaf is its own subtree; an inner node covers its leaves
                        Node lf = nodesAll.get(m);
                        if (lf.tris == null) {
                            continue;
                        }
                        for (int t : lf.tris) {
                            for (int k = 0; k < 3; k++) {
                                sl = Math.max(sl, norm(V[t][k], pv) * (1.0 - W[t][k]));
                            }
                        }
                    }
                }
                px[a + 6] = Math.min(63, (int) Math.ceil(sl * 32));
                num(px, a + 7, nd.skip, 2);
                // a leaf: its triangle count (4 bits) and, in the 2 bits above it, the top of its block's offset
                px[a + 9] = nd.tris != null ? nd.tris.length | (nd.first >> 12) << 4 : 0;
                num(px, a + 10, nd.tris != null ? nd.first & 4095 : nd.right, 2);
            }
            byte[] blob = new byte[CAP];
            for (int i = 0; i < CAP; i++) {
                if (px[i] < 0 || px[i] > 63) {
                    throw new IllegalStateException(rid + ": a J4 value out of range at " + i + ": " + px[i]);
                }
                blob[i] = (byte) ids[px[i]];
            }
            blobs.add(Base64.getEncoder().encodeToString(blob));
        }
        JsonObject o = new JsonObject();
        o.addProperty("id", rid);
        o.add("parts", strings(parts));
        o.add("maps", blobs);
        JsonArray ia = new JsonArray();
        for (int i : ids) {
            ia.add(i);
        }
        o.add("ids", ia);
        o.add("ring", nums(RING0, ENTRY));
        o.addProperty("ymid", ymid);
        o.addProperty("triangles", T);
        Files.writeString(out.resolve(rid + "_j4.json"), GSON.toJson(o), StandardCharsets.UTF_8);
        List<Integer> segCounts = new ArrayList<>();
        maps.forEach(m -> segCounts.add(m.size()));
        return new Result(rid, T, maps.size(), segCounts);
    }
}
