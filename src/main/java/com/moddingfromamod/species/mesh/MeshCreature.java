package com.moddingfromamod.species.mesh;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * A detailed creature's triangles placed on its rig, with each vertex's limb weights and each limb's swing axis and
 * clips: the port of the prototype's {@code tri24.triangles} (the placement) and {@code j3pack.creature} (with
 * {@code tri24g}'s parts, weights and smoothing). Its result is what {@link MeshPacks} builds J3 and J4 from.
 *
 * <p>Reads, from the job's work folder: {@code seg2.json} (the rescale), {@code seg2.sculpt.json} and
 * {@code sent4.json} (the fit before and after the game steps), {@code parts_field.npz} (which part each voxel is),
 * {@code seg.json} (the skin: each limb's joint, axis, radius, parent), and the motion step's frames
 * ({@code ingame__mesh__<id>.json}).
 */
public final class MeshCreature {

    static final double BAND = 2.0;
    static final double LAT = 2.0;
    static final double HEM_CAP = 0.35;
    static final int RINGS = 4;
    static final double REACH = 1.5;
    static final String[] LIMBS = {"arm", "leg", "wing", "tail", "head"};

    private MeshCreature() {
    }

    static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    /** The bounding box of a sculpt's boxes ({@code tri24.union}): lo[3], hi[3]. */
    static double[][] union(JsonObject sculpt) {
        double[] lo = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
        double[] hi = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (JsonElement e : sculpt.getAsJsonArray("parts")) {
            JsonArray f = e.getAsJsonObject().getAsJsonArray("from");
            JsonArray t = e.getAsJsonObject().getAsJsonArray("to");
            for (int a = 0; a < 3; a++) {
                lo[a] = Math.min(lo[a], f.get(a).getAsDouble());
                hi[a] = Math.max(hi[a], t.get(a).getAsDouble());
            }
        }
        return new double[][]{lo, hi};
    }

    /** The whole-unit moves the game steps made to the fit: x and z by the box centre, y by the floor. */
    static double[] shift(double[][] a, double[][] b) {
        return new double[]{(b[0][0] + b[1][0]) / 2 - (a[0][0] + a[1][0]) / 2, b[0][1] - a[0][1],
                (b[0][2] + b[1][2]) / 2 - (a[0][2] + a[1][2]) / 2};
    }

    /**
     * {@code tri24.triangles}' placement of V9's triangles (stage 24e): rescaled, turned half a turn about Y (sculpts
     * face -Z), laid onto the fit of the same mesh, then moved as the game steps moved the fit.
     */
    static double[][][] place(double[][][] tris, Path work) throws IOException {
        double rescale = json(work.resolve("seg2.json")).has("rescale") ? json(work.resolve("seg2.json")).get("rescale").getAsDouble() : 1.0;
        double[][] a = union(json(work.resolve("seg2.sculpt.json")));
        double[][] b = union(json(work.resolve("sent4.json")));
        double[] sh = shift(a, b);
        int n = tris.length;
        double[][][] t = new double[n][3][3];
        double[] t0 = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
        double[] t1 = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (int i = 0; i < n; i++) {
            for (int k = 0; k < 3; k++) {
                t[i][k][0] = -(tris[i][k][0] * rescale);
                t[i][k][1] = tris[i][k][1] * rescale;
                t[i][k][2] = -(tris[i][k][2] * rescale);
                for (int d = 0; d < 3; d++) {
                    t0[d] = Math.min(t0[d], t[i][k][d]);
                    t1[d] = Math.max(t1[d], t[i][k][d]);
                }
            }
        }
        double[] onto = {(a[0][0] + a[1][0]) / 2 - (t0[0] + t1[0]) / 2, a[0][1] - t0[1], (a[0][2] + a[1][2]) / 2 - (t0[2] + t1[2]) / 2};
        for (int i = 0; i < n; i++) {
            for (int k = 0; k < 3; k++) {
                for (int d = 0; d < 3; d++) {
                    t[i][k][d] = (t[i][k][d] + onto[d]) + sh[d];
                }
            }
        }
        return t;
    }

    // ------------------------------------------------------------------------------------------------ npz (numpy)

    /** One array of a numpy {@code .npz}: its shape and raw little-endian bytes and dtype descr. */
    record Npy(String descr, int[] shape, byte[] data) {
    }

    static Map<String, Npy> npz(Path file) throws IOException {
        Map<String, Npy> out = new HashMap<>();
        try (ZipFile z = new ZipFile(file.toFile())) {
            for (ZipEntry e : java.util.Collections.list(z.entries())) {
                byte[] b = z.getInputStream(e).readAllBytes();
                ByteBuffer bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
                int major = b[6];
                int hlen;
                int at;
                if (major == 1) {
                    hlen = bb.getShort(8) & 0xFFFF;
                    at = 10;
                } else {
                    hlen = bb.getInt(8);
                    at = 12;
                }
                String header = new String(b, at, hlen, StandardCharsets.ISO_8859_1);
                String descr = header.replaceAll("(?s).*'descr':\\s*'([^']*)'.*", "$1");
                if (header.matches("(?s).*'fortran_order':\\s*True.*")) {
                    throw new IOException(e.getName() + " is Fortran-ordered");
                }
                String sh = header.replaceAll("(?s).*'shape':\\s*\\(([^)]*)\\).*", "$1").trim();
                int[] shape = sh.isEmpty() ? new int[0] : Arrays.stream(sh.split(",")).map(String::trim)
                        .filter(s -> !s.isEmpty()).mapToInt(Integer::parseInt).toArray();
                out.put(e.getName().replaceAll("\\.npy$", ""), new Npy(descr, shape, Arrays.copyOfRange(b, at + hlen, b.length)));
            }
        }
        return out;
    }

    /** The parts step's voxel labels: which part (by name) each fit-frame vertex is in ({@code tri24g.vertex_parts}). */
    static String[] vertexParts(double[][] fitV, Path work) throws IOException {
        Map<String, Npy> f = npz(work.resolve("parts_field.npz"));
        Npy pl = f.get("pl");
        if (!pl.descr().equals("|u1")) {
            throw new IOException("parts_field pl is " + pl.descr());
        }
        int[] dim = pl.shape();
        ByteBuffer ob = ByteBuffer.wrap(f.get("origin").data()).order(ByteOrder.LITTLE_ENDIAN);
        double[] origin = {ob.getDouble(0), ob.getDouble(8), ob.getDouble(16)};
        double pitch = ByteBuffer.wrap(f.get("pitch").data()).order(ByteOrder.LITTLE_ENDIAN).getDouble(0);
        Npy nm = f.get("names");                                // a '<U..' scalar: UTF-32 little-endian
        String names = new String(nm.data(), Charset32.UTF_32LE).replace("\0", "");
        JsonObject nmap = JsonParser.parseString(names).getAsJsonObject();
        byte[] vox = pl.data();
        int sy = dim[1] * dim[2];
        int sz = dim[2];
        List<int[]> filled = null;
        String[] out = new String[fitV.length];
        for (int v = 0; v < fitV.length; v++) {
            double[] q = {-fitV[v][0], fitV[v][1], -fitV[v][2]};
            int[] idx = new int[3];
            boolean inside = true;
            for (int a = 0; a < 3; a++) {
                idx[a] = (int) Math.rint((q[a] - origin[a]) / pitch);
                inside &= idx[a] >= 0 && idx[a] < dim[a];
            }
            int lab = inside ? vox[idx[0] * sy + idx[1] * sz + idx[2]] & 0xFF : 0;
            if (lab == 0) {                                     // just outside the solid: the nearest labelled voxel
                if (filled == null) {
                    filled = new ArrayList<>();
                    for (int i = 0; i < vox.length; i++) {
                        if ((vox[i] & 0xFF) != 0) {
                            filled.add(new int[]{i / sy, (i / sz) % dim[1], i % sz, vox[i] & 0xFF});
                        }
                    }
                }
                long best = Long.MAX_VALUE;
                for (int[] c : filled) {
                    long dx = c[0] - idx[0], dy = c[1] - idx[1], dz = c[2] - idx[2];
                    long d = dx * dx + dy * dy + dz * dz;
                    if (d < best) {
                        best = d;
                        lab = c[3];
                    }
                }
            }
            out[v] = nmap.get(Integer.toString(lab)).getAsString();
        }
        return out;
    }

    /** UTF-32 without depending on the platform's extended charsets list at class-load. */
    static final class Charset32 {
        static final java.nio.charset.Charset UTF_32LE = java.nio.charset.Charset.forName("UTF-32LE");
    }

    // ---------------------------------------------------------------------------------------------- weights

    static double smoothstep(double t) {
        t = Math.max(0.0, Math.min(1.0, t));
        return t * t * (3 - 2 * t);
    }

    static double[] vec(JsonArray a) {
        double[] v = new double[a.size()];
        for (int i = 0; i < v.length; i++) {
            v[i] = a.get(i).getAsDouble();
        }
        return v;
    }

    /** {@code tri24g.weights}: per vertex, (part, weight) pairs: its own part, or a band across each limb's joint. */
    static List<List<Map.Entry<String, Double>>> weights(double[][] fitV, String[] vpart, JsonObject skin, double floorY) {
        List<List<Map.Entry<String, Double>>> W = new ArrayList<>();
        for (String p : vpart) {
            W.add(new ArrayList<>(List.of(Map.entry(p, 1.0))));
        }
        for (var e : skin.entrySet()) {
            String nm = e.getKey();
            JsonObject sk = e.getValue().getAsJsonObject();
            double[] J = vec(sk.getAsJsonArray("joint"));
            double[] a = vec(sk.getAsJsonArray("axis"));
            double r = sk.get("radius_px").getAsDouble();
            String par = sk.get("parent").getAsString();
            if (sk.has("hidden") && sk.get("hidden").getAsBoolean()) {
                double hip = sk.get("hem_below_px").getAsDouble();
                double hw = sk.get("half_width_px").getAsDouble();
                for (int i = 0; i < fitV.length; i++) {
                    double yr = fitV[i][1] - floorY;
                    if (vpart[i].equals(par) && yr < hip && Math.abs(fitV[i][0] - J[0]) < hw) {
                        double w = HEM_CAP * (1 - yr / hip);
                        if (W.get(i).size() == 1 || w > W.get(i).get(0).getValue()) {
                            W.set(i, new ArrayList<>(List.of(Map.entry(nm, w), Map.entry(par, 1 - w))));
                        }
                    }
                }
                continue;
            }
            double b = Math.max(BAND * r, 0.75);
            for (int i = 0; i < fitV.length; i++) {
                if (!vpart[i].equals(nm) && !vpart[i].equals(par)) {
                    continue;
                }
                double[] dv = {fitV[i][0] - J[0], fitV[i][1] - J[1], fitV[i][2] - J[2]};
                double s = dv[0] * a[0] + dv[1] * a[1] + dv[2] * a[2];
                double lx = dv[0] - s * a[0], ly = dv[1] - s * a[1], lz = dv[2] - s * a[2];
                double lat = Math.sqrt(lx * lx + ly * ly + lz * lz);
                if (lat <= LAT * r + 0.5 && Math.abs(s) < b / 2) {
                    double w = smoothstep((s + b / 2) / b);
                    W.set(i, new ArrayList<>(List.of(Map.entry(nm, w), Map.entry(par, 1 - w))));
                }
            }
        }
        return W;
    }

    /** {@code tri24g.smooth}: weights averaged over each vertex's mesh neighbours, 4 rings, then renormalised (> 1e-4). */
    static List<Map<String, Double>> smooth(List<List<Map.Entry<String, Double>>> W, int[][] triV, int nv) {
        TreeSet<String> ps = new TreeSet<>();
        W.forEach(l -> l.forEach(e -> ps.add(e.getKey())));
        List<String> parts = new ArrayList<>(ps);
        Map<String, Integer> ix = new HashMap<>();
        for (int i = 0; i < parts.size(); i++) {
            ix.put(parts.get(i), i);
        }
        int np = parts.size();
        double[][] wm = new double[nv][np];
        for (int v = 0; v < nv; v++) {
            for (var e : W.get(v)) {
                wm[v][ix.get(e.getKey())] += e.getValue();
            }
        }
        TreeSet<Integer>[] adj = new TreeSet[nv];
        for (int v = 0; v < nv; v++) {
            adj[v] = new TreeSet<>();
        }
        for (int[] t : triV) {
            for (int k = 0; k < 3; k++) {
                int a = t[k], b = t[(k + 1) % 3];
                adj[a].add(b);
                adj[b].add(a);
            }
        }
        int[][] nb = new int[nv][];
        for (int v = 0; v < nv; v++) {
            nb[v] = adj[v].stream().mapToInt(Integer::intValue).toArray();
        }
        for (int ring = 0; ring < RINGS; ring++) {
            double[][] nw = new double[nv][np];
            for (int v = 0; v < nv; v++) {
                for (int k = 0; k < np; k++) {
                    double s = 0;
                    for (int u : nb[v]) {
                        s += wm[u][k];
                    }
                    nw[v][k] = (wm[v][k] + s) / (1.0 + nb[v].length);
                }
            }
            wm = nw;
        }
        List<Map<String, Double>> out = new ArrayList<>(nv);
        for (int v = 0; v < nv; v++) {
            double tot = 0;
            for (int k = 0; k < np; k++) {
                if (wm[v][k] > 1e-4) {
                    tot += wm[v][k];
                }
            }
            Map<String, Double> m = new LinkedHashMap<>();
            for (int k = 0; k < np; k++) {
                if (wm[v][k] > 1e-4) {
                    m.put(parts.get(k), wm[v][k] / tot);
                }
            }
            out.add(m);
        }
        return out;
    }

    // ---------------------------------------------------------------------------------------------- clips

    static double[][] mat(JsonArray a12) {
        double[][] m = new double[4][4];
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 4; c++) {
                m[r][c] = a12.get(r * 4 + c).getAsDouble();
            }
        }
        m[3][3] = 1;
        return m;
    }

    /** The inverse of an affine 4x4 (rotation-scale part inverted by cofactors). */
    static double[][] inv(double[][] m) {
        double a = m[0][0], b = m[0][1], c = m[0][2], d = m[1][0], e = m[1][1], f = m[1][2], g = m[2][0], h = m[2][1], i = m[2][2];
        double A = e * i - f * h, B = -(d * i - f * g), C = d * h - e * g;
        double det = a * A + b * B + c * C;
        double[][] r = new double[4][4];
        r[0][0] = A / det;
        r[0][1] = -(b * i - c * h) / det;
        r[0][2] = (b * f - c * e) / det;
        r[1][0] = B / det;
        r[1][1] = (a * i - c * g) / det;
        r[1][2] = -(a * f - c * d) / det;
        r[2][0] = C / det;
        r[2][1] = -(a * h - b * g) / det;
        r[2][2] = (a * e - b * d) / det;
        for (int row = 0; row < 3; row++) {
            r[row][3] = -(r[row][0] * m[0][3] + r[row][1] * m[1][3] + r[row][2] * m[2][3]);
        }
        r[3][3] = 1;
        return r;
    }

    static double[][] mul(double[][] x, double[][] y) {
        double[][] z = new double[4][4];
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 4; c++) {
                double s = 0;
                for (int k = 0; k < 4; k++) {
                    s += x[r][k] * y[k][c];
                }
                z[r][c] = s;
            }
        }
        return z;
    }

    /** {@code j2walk.rot_axis_angle}: a rotation's unit axis and angle (x axis and 0 under 1e-6 rad). */
    static double[] axisAngle(double[][] R) {
        double ang = Math.acos(Math.max(-1, Math.min(1, (R[0][0] + R[1][1] + R[2][2] - 1) / 2)));
        if (ang < 1e-6) {
            return new double[]{1, 0, 0, 0};
        }
        double s = 2 * Math.sin(ang);
        double[] k = {(R[2][1] - R[1][2]) / s, (R[0][2] - R[2][0]) / s, (R[1][0] - R[0][1]) / s};
        double l = Math.sqrt(k[0] * k[0] + k[1] * k[1] + k[2] * k[2]);
        return new double[]{k[0] / l, k[1] / l, k[2] / l, ang};
    }

    /** Python's {@code round(x, 2)}: the exact binary value rounded half to even. */
    static double round2(double x) {
        return new BigDecimal(x).setScale(2, RoundingMode.HALF_EVEN).doubleValue();
    }

    // ---------------------------------------------------------------------------------------------- the creature

    static boolean isLimb(String p) {
        for (String l : LIMBS) {
            if (p.startsWith(l)) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code j3pack.creature}: V9's triangles ({@link MeshTriangles}), placed, welded at 3 decimals, labelled by part,
     * weighted, smoothed; each triangle drawn with the limb that weighs most on it; each limb's swing axis and clips read
     * off the motion step's frames.
     */
    public static MeshPacks.Creature build(String label, double[][][] v9Tris, int[][] v9Cols, Path work, Path rigFrames)
            throws IOException {
        double[][][] tris = place(v9Tris, work);
        double[][] a = union(json(work.resolve("seg2.sculpt.json")));
        double[][] b = union(json(work.resolve("sent4.json")));
        double[] sh = shift(a, b);
        // weld at 3 decimals: np.unique(rows, axis=0) is sorted lexicographically
        int nt = tris.length;
        double[][] keys = new double[nt * 3][];
        for (int i = 0; i < nt; i++) {
            for (int k = 0; k < 3; k++) {
                keys[i * 3 + k] = new double[]{Math.rint(tris[i][k][0] * 1000) / 1000, Math.rint(tris[i][k][1] * 1000) / 1000,
                        Math.rint(tris[i][k][2] * 1000) / 1000};
            }
        }
        Comparator<double[]> lex = (p, q) -> {
            for (int d = 0; d < 3; d++) {
                int c = Double.compare(p[d] + 0.0, q[d] + 0.0);
                if (c != 0) {
                    return c;
                }
            }
            return 0;
        };
        TreeMap<double[], Integer> uniqIx = new TreeMap<>(lex);
        for (double[] k : keys) {
            uniqIx.put(k, 0);
        }
        List<double[]> uniq = new ArrayList<>(uniqIx.keySet());
        int u = 0;
        for (var e : uniqIx.entrySet()) {
            e.setValue(u++);
        }
        int[][] triV = new int[nt][3];
        for (int i = 0; i < nt; i++) {
            for (int k = 0; k < 3; k++) {
                triV[i][k] = uniqIx.get(keys[i * 3 + k]);
            }
        }
        int nv = uniq.size();
        double[][] fitV = new double[nv][];
        for (int i = 0; i < nv; i++) {
            double[] q = uniq.get(i);
            fitV[i] = new double[]{q[0] - sh[0], q[1] - sh[1], q[2] - sh[2]};
        }
        String[] vpart = vertexParts(fitV, work);
        JsonObject skin = json(work.resolve("seg.json")).has("skin") ? json(work.resolve("seg.json")).getAsJsonObject("skin")
                : new JsonObject();
        double minY = Double.POSITIVE_INFINITY;
        for (double[] v : fitV) {
            minY = Math.min(minY, v[1]);
        }
        List<Map<String, Double>> W = smooth(weights(fitV, vpart, skin, minY), triV, nv);
        List<String> limbs = new ArrayList<>();
        for (String p : skin.keySet()) {
            JsonObject sk = skin.getAsJsonObject(p);
            if (isLimb(p) && !(sk.has("hidden") && sk.get("hidden").getAsBoolean())) {
                limbs.add(p);
            }
        }
        java.util.Collections.sort(limbs);
        List<Map<String, Double>> wt = new ArrayList<>();
        for (int v = 0; v < nv; v++) {
            Map<String, Double> d = new LinkedHashMap<>(W.get(v));
            for (String p : limbs) {
                JsonObject sk = skin.getAsJsonObject(p);
                String parent = sk.has("parent") ? sk.get("parent").getAsString() : "body";
                if (d.containsKey(p) && !vpart[v].equals(p) && !vpart[v].equals(parent)) {
                    d.remove(p);
                } else if (d.containsKey(p) && !vpart[v].equals(p)) {
                    double[] J = vec(sk.getAsJsonArray("joint"));
                    double dx = fitV[v][0] - J[0], dy = fitV[v][1] - J[1], dz = fitV[v][2] - J[2];
                    if (Math.sqrt(dx * dx + dy * dy + dz * dz) > REACH * sk.get("radius_px").getAsDouble()) {
                        d.remove(p);
                    }
                }
            }
            wt.add(d);
        }
        double xlo = Double.POSITIVE_INFINITY, xhi = Double.NEGATIVE_INFINITY, zlo = Double.POSITIVE_INFINITY, zhi = Double.NEGATIVE_INFINITY;
        for (double[] v : fitV) {
            xlo = Math.min(xlo, v[0]);
            xhi = Math.max(xhi, v[0]);
            zlo = Math.min(zlo, v[2]);
            zhi = Math.max(zhi, v[2]);
        }
        double[] centre = {(xlo + xhi) / 2, (zlo + zhi) / 2};
        double floor = minY;
        double[][] wv = new double[nv][];
        for (int v = 0; v < nv; v++) {
            wv[v] = MeshPacks.world(fitV[v], centre, floor);
        }
        String[] disp = new String[nt];
        for (int t = 0; t < nt; t++) {
            String best = "body";
            double bw = 0.01;
            for (int v : triV[t]) {
                for (String p : limbs) {
                    double w = wt.get(v).getOrDefault(p, 0.0);
                    if (w > bw) {
                        best = p;
                        bw = w;
                    }
                }
            }
            disp[t] = best;
        }
        // each limb's swing axis and clips, from the game's own motion of the rig
        JsonObject h = json(rigFrames);
        JsonObject sent = json(work.resolve("sent4.json"));
        Map<String, JsonObject> by = new HashMap<>();
        for (JsonElement e : sent.getAsJsonArray("parts")) {
            by.put(e.getAsJsonObject().get("name").getAsString(), e.getAsJsonObject());
        }
        LinkedHashMap<String, String> roots = new LinkedHashMap<>();
        for (JsonElement e : sent.getAsJsonArray("parts")) {
            JsonObject p = e.getAsJsonObject();
            String pt = p.has("part") ? p.get("part").getAsString() : "body";
            JsonObject par = p.has("parent") && !p.get("parent").isJsonNull() ? by.get(p.get("parent").getAsString()) : null;
            // by.get(parent, {}).get("part"): None when there is no parent OR the parent names no part (not "body")
            String parPart = par != null && par.has("part") ? par.get("part").getAsString() : null;
            if (!pt.equals(parPart) && !roots.containsKey(pt)) {
                roots.put(pt, p.get("name").getAsString());
            }
        }
        JsonObject frames = h.getAsJsonObject("frames");
        Map<String, double[][]> rest = mats(frames.getAsJsonArray("rest").get(0).getAsJsonObject());
        LinkedHashMap<String, List<Map<String, double[][]>>> clips = new LinkedHashMap<>();
        for (var ce : frames.entrySet()) {
            List<Map<String, double[][]>> rel = new ArrayList<>();
            for (JsonElement fe : ce.getValue().getAsJsonArray()) {
                Map<String, double[][]> m = mats(fe.getAsJsonObject());
                Map<String, double[][]> row = new LinkedHashMap<>();
                for (var r : roots.entrySet()) {
                    if (rest.containsKey(r.getValue()) && m.containsKey(r.getValue())) {
                        row.put(r.getKey(), mul(m.get(r.getValue()), inv(rest.get(r.getValue()))));
                    }
                }
                rel.add(row);
            }
            clips.put(ce.getKey(), rel);
        }
        Map<String, double[]> axes = new LinkedHashMap<>();
        for (String p : limbs) {
            double bestAng = Double.NEGATIVE_INFINITY;
            double[] bestAxis = {1, 0, 0};
            for (var rel : clips.values()) {
                for (var m : rel) {
                    if (m.containsKey(p)) {
                        double[] aa = axisAngle(m.get(p));
                        if (aa[3] > bestAng) {
                            bestAng = aa[3];
                            bestAxis = new double[]{aa[0], aa[1], aa[2]};
                        }
                    }
                }
            }
            axes.put(p, bestAxis);
        }
        JsonObject clipOut = new JsonObject();
        for (var ce : clips.entrySet()) {
            JsonArray fr = new JsonArray();
            for (var m : ce.getValue()) {
                JsonObject row = new JsonObject();
                for (String p : limbs) {
                    double[] k;
                    double ang;
                    if (m.containsKey(p)) {
                        double[] aa = axisAngle(m.get(p));
                        k = new double[]{aa[0], aa[1], aa[2]};
                        ang = aa[3];
                    } else {
                        k = axes.get(p);
                        ang = 0.0;
                    }
                    double[] ax = axes.get(p);
                    double dot = k[0] * ax[0] + k[1] * ax[1] + k[2] * ax[2];
                    row.addProperty(p, round2(Math.toDegrees(ang) * Math.signum(dot)) + 0.0);
                }
                fr.add(row);
            }
            clipOut.add(ce.getKey(), fr);
        }
        JsonObject rootsOut = new JsonObject();
        roots.forEach(rootsOut::addProperty);
        return new MeshPacks.Creature(label, triV, v9Cols, wv, wt, disp, limbs, skin, axes, centre, floor, clipOut, rootsOut);
    }

    static Map<String, double[][]> mats(JsonObject frame) {
        Map<String, double[][]> out = new LinkedHashMap<>();
        for (var e : frame.getAsJsonObject("parts").entrySet()) {
            out.put(e.getKey(), mat(e.getValue().getAsJsonArray()));
        }
        return out;
    }
}
