package com.moddingfromamod.species.mesh;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The box proxy of a detailed creature: a port of the prototype's {@code sculptfit2.py MESH OUT} (its
 * default switches, no {@code --boxparts}), which the parts step ({@code seg24g}) and the game steps read as
 * {@code main.sculpt.json} and {@code main.json}. The mesh is stood 32 px tall (its longest side at most 56), its
 * mirror plane found and put on a pixel boundary or centre (S1), voxelised at half a pixel and filled, thin parts kept
 * (T2) or traced into turned sticks (T3, realistic meshes), symmetrised (S2), coloured from a k-means palette (P1/P2),
 * grown into boxes in mirror pairs (S3), decaled from six onlooker views (F1-F3), and every exposed face moved to the
 * half-pixel where the fine fill crosses one half (T1). Each step follows the Python decision for decision; the
 * numpy/scipy/scikit-image routines it calls are {@link MeshNd}'s. Held to the Python by {@code MeshFitTest}.
 */
public final class MeshFit {

    static final double TAU = 0.8;
    static final double NEW = 0.25;
    static final int MIN_VOL = 3;
    static final double REST = 0.005;
    static final double MERGE = 14.0;
    static final int DETAIL_MIN = 2;
    static final double SHARP = 45.0;
    static final double DECAL_COVER = 0.7;
    static final double DECAL_TAU = 0.7;
    static final int RELIEF_MAX = 12;
    static final double VIEW_DEPTH = 3.0;
    static final double DECAL_DE = 18.0;
    static final double RAISE = 0.5;
    static final double SYM_MAX = 0.1;
    static final double KEEP_DE = 18.0;
    static final int KEEP_AREA = 4;
    static final double LW = 0.5;
    static final double SHADE_TOL = 0.06;
    static final double SPECKLE = 3.0;
    static final double RAISE_DE = 35.0;
    static final double STICK_AXIS = 0.6;
    static final double STICK_W = 1.0;
    static final double STICK_MIN = 4.0;
    static final double THIN_FILL = 0.2;
    static final double LONG = 56;
    static final int FINE = 2;

    private MeshFit() {
    }

    /** What {@code sculptfit2} writes: {@code OUT.sculpt.json} (the sculpt) and {@code OUT.json} (the info). */
    public record Result(Map<String, Object> sculpt, Map<String, Object> info) {

        public String sculptJson() {
            return MeshFit.json(sculpt);
        }

        public String infoJson() {
            return MeshFit.json(info);
        }

        /** Writes {@code prefix.sculpt.json} and {@code prefix.json}, as {@code sculptfit2.py MESH PREFIX} does. */
        public void write(Path prefix) throws IOException {
            Path dir = prefix.toAbsolutePath().getParent();
            if (dir != null) {
                Files.createDirectories(dir);
            }
            Files.writeString(Path.of(prefix + ".sculpt.json"), sculptJson(), StandardCharsets.UTF_8);
            Files.writeString(Path.of(prefix + ".json"), infoJson(), StandardCharsets.UTF_8);
        }
    }

    // ================================================================================================ the mesh

    /** A loaded mesh: positions, triangles and each face's colour (at its centroid's UV). */
    static final class Surf {
        double[] v;
        int[] f;
        int[] rgb;
        double[] area;
        double[] centre;

        int nf() {
            return f.length / 3;
        }

        void derive() {
            area = MeshClean.areas(v, f);
            centre = new double[f.length];
            for (int fi = 0; fi < nf(); fi++) {
                for (int a = 0; a < 3; a++) {
                    centre[fi * 3 + a] = (v[f[fi * 3] * 3 + a] + v[f[fi * 3 + 1] * 3 + a] + v[f[fi * 3 + 2] * 3 + a]) / 3;
                }
            }
        }

        double totalArea() {
            return NumpyRandom.sum(area);
        }

        double[] extents() {
            double[] lo = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
            double[] hi = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
            for (int id : f) {
                for (int a = 0; a < 3; a++) {
                    lo[a] = Math.min(lo[a], v[id * 3 + a]);
                    hi[a] = Math.max(hi[a], v[id * 3 + a]);
                }
            }
            return new double[]{hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2]};
        }

        /** trimesh's {@code face_normals}: the cross unitised (zero where it is degenerate). */
        double[] normals() {
            double[] n = new double[f.length];
            double[] c = new double[3];
            for (int fi = 0; fi < nf(); fi++) {
                MeshClean.cross(v, f[fi * 3], f[fi * 3 + 1], f[fi * 3 + 2], c);
                double norm = Math.sqrt(c[0] * c[0] + c[1] * c[1] + c[2] * c[2]);
                if (norm > 1e-12) {
                    double inv = 1.0 / norm;
                    for (int a = 0; a < 3; a++) {
                        n[fi * 3 + a] = c[a] * inv;
                    }
                }
            }
            return n;
        }
    }

    /** {@code meshlib.load_glb(path, height)}: stood {@code height} tall, feet at 0, centred; centroid-UV colours. */
    static Surf load(Path glb, double height) throws IOException {
        MeshModel.Mesh m = MeshModel.load(glb, height);
        Surf s = new Surf();
        s.v = m.v;
        s.f = m.f;
        int nf = m.faceCount();
        s.rgb = new int[nf * 3];
        if (m.tex != null && m.uv != null) {
            BufferedImage tex = m.tex;
            int w = tex.getWidth();
            int h = tex.getHeight();
            for (int fi = 0; fi < nf; fi++) {
                double su = (m.uv[m.f[fi * 3] * 2] + m.uv[m.f[fi * 3 + 1] * 2]) + m.uv[m.f[fi * 3 + 2] * 2];
                double sv = (m.uv[m.f[fi * 3] * 2 + 1] + m.uv[m.f[fi * 3 + 1] * 2 + 1]) + m.uv[m.f[fi * 3 + 2] * 2 + 1];
                double uu = su / 3;
                double vv = sv / 3;
                int u = (int) Math.max(0, Math.min(w - 1, mod(uu, 1.0) * (w - 1)));
                int v = (int) Math.max(0, Math.min(h - 1, (1 - mod(vv, 1.0)) * (h - 1)));
                int rgb = tex.getRGB(u, v);
                s.rgb[fi * 3] = (rgb >> 16) & 255;
                s.rgb[fi * 3 + 1] = (rgb >> 8) & 255;
                s.rgb[fi * 3 + 2] = rgb & 255;
            }
        } else {
            Arrays.fill(s.rgb, 160);
        }
        return s;
    }

    /** Python's float {@code %} (the sign of the divisor). */
    static double mod(double a, double b) {
        double r = a % b;
        if (r != 0) {
            if ((b < 0) != (r < 0)) {
                r += b;
            }
        } else {
            r = Math.copySign(0.0, b);
        }
        return r;
    }

    /** trimesh's {@code sample_surface(mesh, count, seed=seed)}: points and their faces. */
    static double[][] sample(Surf m, int count, long seed, int[] faceOut) {
        NumpyRandom.Generator rng = new NumpyRandom.Generator(seed);
        double[] cum = new double[m.nf()];
        double c = 0;
        for (int i = 0; i < cum.length; i++) {
            c += m.area[i];
            cum[i] = c;
        }
        double total = cum[cum.length - 1];
        for (int i = 0; i < count; i++) {
            faceOut[i] = NumpyRandom.searchsortedLeft(cum, rng.random() * total);
        }
        double[][] pts = new double[count][3];
        for (int i = 0; i < count; i++) {
            double r0 = rng.random();
            double r1 = rng.random();
            if (r0 + r1 > 1.0) {
                r0 = Math.abs(r0 - 1.0);
                r1 = Math.abs(r1 - 1.0);
            }
            int fi = faceOut[i];
            int a = m.f[fi * 3];
            int b = m.f[fi * 3 + 1];
            int cc = m.f[fi * 3 + 2];
            for (int k = 0; k < 3; k++) {
                double o = m.v[a * 3 + k];
                double e1 = m.v[b * 3 + k] - o;
                double e2 = m.v[cc * 3 + k] - o;
                pts[i][k] = (e1 * r0 + e2 * r1) + o;
            }
        }
        return pts;
    }

    // ================================================================================================ colour

    /** {@code sculptfit.lab}: sRGB 0-255 to CIE Lab (D65). */
    static double[] lab(double r, double g, double b) {
        double[] c = {r / 255.0, g / 255.0, b / 255.0};
        for (int i = 0; i < 3; i++) {
            c[i] = c[i] > 0.04045 ? Math.pow((c[i] + 0.055) / 1.055, 2.4) : c[i] / 12.92;
        }
        double x = (c[0] * 0.4124 + c[1] * 0.3576 + c[2] * 0.1805) / 0.9505;
        double y = (c[0] * 0.2126 + c[1] * 0.7152 + c[2] * 0.0722) / 1.0;
        double z = (c[0] * 0.0193 + c[1] * 0.1192 + c[2] * 0.9505) / 1.089;
        double fx = x > 0.008856 ? Math.cbrt(x) : 7.787 * x + 16.0 / 116;
        double fy = y > 0.008856 ? Math.cbrt(y) : 7.787 * y + 16.0 / 116;
        double fz = z > 0.008856 ? Math.cbrt(z) : 7.787 * z + 16.0 / 116;
        return new double[]{116 * fy - 16, 500 * (fx - fy), 200 * (fy - fz)};
    }

    static double[][] labs(int[][] rgb) {
        double[][] out = new double[rgb.length][];
        for (int i = 0; i < rgb.length; i++) {
            out[i] = lab(rgb[i][0], rgb[i][1], rgb[i][2]);
        }
        return out;
    }

    static double sq3(double[] a, double[] b) {
        double d0 = a[0] - b[0];
        double d1 = a[1] - b[1];
        double d2 = a[2] - b[2];
        return (d0 * d0 + d1 * d1) + d2 * d2;
    }

    static int nearestColour(double[] x, double[][] pal) {
        int best = 0;
        double bd = Double.POSITIVE_INFINITY;
        for (int p = 0; p < pal.length; p++) {
            double d = sq3(x, pal[p]);
            if (d < bd) {
                bd = d;
                best = p;
            }
        }
        return best;
    }

    static String hexc(int[] rgb) {
        return String.format("#%02X%02X%02X", rgb[0], rgb[1], rgb[2]);
    }

    /** {@code palette2}: k-means in Lab over 40000 surface samples, merged closest pair first, dark/light marks kept. */
    static int[][] palette2(Surf m) {
        int ns = 40000;
        int[] fi = new int[ns];
        sample(m, ns, 4, fi);
        int[][] rgb = new int[ns][];
        Set<Integer> uniq = new HashSet<>();
        for (int i = 0; i < ns; i++) {
            rgb[i] = new int[]{m.rgb[fi[i] * 3], m.rgb[fi[i] * 3 + 1], m.rgb[fi[i] * 3 + 2]};
            uniq.add((rgb[i][0] << 16) | (rgb[i][1] << 8) | rgb[i][2]);
        }
        double[][] X = labs(rgb);
        int k = Math.min(14, uniq.size());
        MeshKMeans.Result km = MeshKMeans.kmeans2(X, k, new NumpyRandom.Generator(0));
        int[] idx = km.labels();
        double[] w = new double[k];
        for (int i : idx) {
            w[i] += 1;
        }
        List<double[]> R = new ArrayList<>();
        List<double[]> C = new ArrayList<>();
        List<Double> W = new ArrayList<>();
        for (int c = 0; c < k; c++) {
            if (w[c] <= 0) {
                continue;
            }
            double[] s = new double[3];
            int n = 0;
            for (int i = 0; i < ns; i++) {
                if (idx[i] == c) {
                    for (int a = 0; a < 3; a++) {
                        s[a] += Math.pow(rgb[i][a] / 255.0, 2.2);
                    }
                    n++;
                }
            }
            for (int a = 0; a < 3; a++) {
                s[a] /= n;
            }
            R.add(s);
            C.add(km.centres()[c].clone());
            W.add(w[c]);
        }
        while (C.size() > 1) {
            double bestD = 0;
            int bi = -1;
            int bj = -1;
            for (int i = 0; i < C.size(); i++) {
                for (int j = 0; j < i; j++) {
                    boolean ei = ext(C.get(i));
                    boolean ej = ext(C.get(j));
                    if (ei != ej) {
                        continue;
                    }
                    double[] ci = C.get(i);
                    double[] cj = C.get(j);
                    double dd0 = ci[0] - cj[0];
                    double dd1 = ci[1] - cj[1];
                    double dd2 = ci[2] - cj[2];
                    double lw = !(ei || ej) ? LW : 1.0;
                    double d = Math.sqrt((lw * dd0) * (lw * dd0) + dd1 * dd1 + dd2 * dd2);
                    double[] ki = chrom(R.get(i));
                    double[] kj = chrom(R.get(j));
                    double cd = (Math.abs(ki[0] - kj[0]) + Math.abs(ki[1] - kj[1])) + Math.abs(ki[2] - kj[2]);
                    if (SHADE_TOL > 0 && cd < SHADE_TOL && Math.abs(dd0) < 35 && !(ei || ej)) {
                        d = Math.min(d, MERGE - 1e-3 - (SHADE_TOL - cd) * 1e-2);
                    }
                    if (d < MERGE && (bi < 0 || d < bestD)) {
                        bestD = d;
                        bi = i;
                        bj = j;
                    }
                }
            }
            if (bi < 0) {
                break;
            }
            double wi = W.get(bi);
            double wj = W.get(bj);
            double[] ci = C.get(bi);
            double[] cj = C.get(bj);
            double[] ri = R.get(bi);
            double[] rj = R.get(bj);
            double[] nc = new double[3];
            double[] nr = new double[3];
            for (int a = 0; a < 3; a++) {
                nc[a] = (ci[a] * wi + cj[a] * wj) / (wi + wj);
                nr[a] = (ri[a] * wi + rj[a] * wj) / (wi + wj);
            }
            C.set(bj, nc);
            R.set(bj, nr);
            W.set(bj, wj + wi);
            C.remove(bi);
            W.remove(bi);
            R.remove(bi);
        }
        int P = C.size();
        int[] lbl = new int[ns];
        int[] cnt = new int[P];
        double[][] Ca = C.toArray(new double[0][]);
        for (int i = 0; i < ns; i++) {
            lbl[i] = nearestColour(X[i], Ca);
            cnt[lbl[i]]++;
        }
        List<int[]> pal = new ArrayList<>();
        for (int p = 0; p < P; p++) {
            pal.add(cnt[p] > 0 ? medianRgb(rgb, lbl, p) : new int[]{128, 128, 128});
        }
        List<Integer> keep = new ArrayList<>();
        for (int p = 0; p < P; p++) {
            double share = (double) cnt[p] / ns;
            if (share > 0.002 || (ext(Ca[p]) && share > 0.0002)) {
                keep.add(p);
            }
        }
        for (int pass = 0; pass < 2; pass++) {
            boolean[] sel = new boolean[ns];
            int n = 0;
            for (int i = 0; i < ns; i++) {
                sel[i] = pass == 0 ? X[i][0] < 18 : X[i][0] > 93;
                n += sel[i] ? 1 : 0;
            }
            if (!((double) n / ns > 0.0002)) {
                continue;
            }
            double[] l0 = new double[n];
            int j = 0;
            for (int i = 0; i < ns; i++) {
                if (sel[i]) {
                    l0[j++] = X[i][0];
                }
            }
            double mean = NumpyRandom.sum(l0) / n;
            boolean any = false;
            for (int p = 0; p < P; p++) {
                if (Math.abs(Ca[p][0] - mean) < 12 && keep.contains(p)) {
                    any = true;
                }
            }
            if (!any) {
                int[] all = new int[ns];
                for (int i = 0; i < ns; i++) {
                    all[i] = sel[i] ? 0 : 1;
                }
                pal.add(medianRgb(rgb, all, 0));
                keep.add(pal.size() - 1);
            }
        }
        int[][] out = new int[keep.size()][];
        for (int i = 0; i < keep.size(); i++) {
            out[i] = pal.get(keep.get(i));
        }
        return out;
    }

    private static boolean ext(double[] c) {
        return c[0] < 28 || c[0] > 88;
    }

    private static double[] chrom(double[] r) {
        double s = Math.max((r[0] + r[1]) + r[2], 1e-6);
        return new double[]{r[0] / s, r[1] / s, r[2] / s};
    }

    /** {@code np.median(rgb[lbl == p], axis=0).astype(uint8)}. */
    private static int[] medianRgb(int[][] rgb, int[] lbl, int p) {
        int n = 0;
        for (int l : lbl) {
            n += l == p ? 1 : 0;
        }
        int[] out = new int[3];
        for (int a = 0; a < 3; a++) {
            double[] col = new double[n];
            int j = 0;
            for (int i = 0; i < rgb.length; i++) {
                if (lbl[i] == p) {
                    col[j++] = rgb[i][a];
                }
            }
            out[a] = (int) MeshNd.median(col);
        }
        return out;
    }

    // ============================================================================================ nearest point

    /** Exact nearest neighbour over a fixed point set (a k-d tree), ties to the lower index. */
    static final class Nearest {
        private final double[] p;
        private final int[] idx;
        private final int[] lo;
        private final int[] hi;
        private final int[] axis;
        private final double[] split;
        private final int[] left;
        private final int[] right;
        private int nodes;
        private double bd;
        private int best;
        private double qx;
        private double qy;
        private double qz;

        Nearest(double[][] pts) {
            int n = pts.length;
            p = new double[n * 3];
            idx = new int[n];
            for (int i = 0; i < n; i++) {
                p[i * 3] = pts[i][0];
                p[i * 3 + 1] = pts[i][1];
                p[i * 3 + 2] = pts[i][2];
                idx[i] = i;
            }
            int cap = 2 * (n / 4 + 1) + 1;
            lo = new int[cap];
            hi = new int[cap];
            axis = new int[cap];
            split = new double[cap];
            left = new int[cap];
            right = new int[cap];
            build(0, n);
        }

        private int build(int from, int to) {
            int node = nodes++;
            lo[node] = from;
            hi[node] = to;
            if (to - from <= 8) {
                axis[node] = -1;
                return node;
            }
            double[] mn = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
            double[] mx = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
            for (int i = from; i < to; i++) {
                for (int a = 0; a < 3; a++) {
                    double v = p[idx[i] * 3 + a];
                    mn[a] = Math.min(mn[a], v);
                    mx[a] = Math.max(mx[a], v);
                }
            }
            int ax = 0;
            for (int a = 1; a < 3; a++) {
                if (mx[a] - mn[a] > mx[ax] - mn[ax]) {
                    ax = a;
                }
            }
            if (mx[ax] - mn[ax] == 0) {
                axis[node] = -1;
                return node;
            }
            int mid = (from + to) >>> 1;
            select(from, to - 1, mid, ax);
            axis[node] = ax;
            split[node] = p[idx[mid] * 3 + ax];
            left[node] = build(from, mid);
            right[node] = build(mid, to);
            return node;
        }

        /** Quickselect: idx[k] gets the k-th smallest along ax, smaller-or-equal before it, greater-or-equal after. */
        private void select(int l, int r, int k, int ax) {
            while (r > l) {
                double pivot = p[idx[(l + r) >>> 1] * 3 + ax];
                int i = l;
                int j = r;
                while (i <= j) {
                    while (p[idx[i] * 3 + ax] < pivot) {
                        i++;
                    }
                    while (p[idx[j] * 3 + ax] > pivot) {
                        j--;
                    }
                    if (i <= j) {
                        int t = idx[i];
                        idx[i] = idx[j];
                        idx[j] = t;
                        i++;
                        j--;
                    }
                }
                if (k <= j) {
                    r = j;
                } else if (k >= i) {
                    l = i;
                } else {
                    return;
                }
            }
        }

        /** The nearest point's index; its squared distance in {@code d2[0]}. */
        int query(double x, double y, double z, double[] d2) {
            qx = x;
            qy = y;
            qz = z;
            bd = Double.POSITIVE_INFINITY;
            best = -1;
            search(0);
            if (d2 != null) {
                d2[0] = bd;
            }
            return best;
        }

        private void search(int node) {
            int ax = axis[node];
            if (ax < 0) {
                for (int i = lo[node]; i < hi[node]; i++) {
                    int q = idx[i];
                    double dx = p[q * 3] - qx;
                    double dy = p[q * 3 + 1] - qy;
                    double dz = p[q * 3 + 2] - qz;
                    double d = (dx * dx + dy * dy) + dz * dz;
                    if (d < bd || (d == bd && q < best)) {
                        bd = d;
                        best = q;
                    }
                }
                return;
            }
            double diff = (ax == 0 ? qx : ax == 1 ? qy : qz) - split[node];
            int near = diff < 0 ? left[node] : right[node];
            int far = diff < 0 ? right[node] : left[node];
            search(near);
            if (diff * diff <= bd) {
                search(far);
            }
        }
    }

    // ============================================================================== S1: mirror plane and grid

    /** numpy's {@code arange(start, stop, step)} for floats. */
    static double[] arange(double start, double stop, double step) {
        int n = (int) Math.ceil((stop - start) / step);
        double[] a = new double[Math.max(n, 0)];
        if (n > 0) {
            a[0] = start;
        }
        if (n > 1) {
            a[1] = start + step;
            double delta = a[1] - a[0];
            for (int i = 2; i < n; i++) {
                a[i] = start + i * delta;
            }
        }
        return a;
    }

    /** {@code mirror_plane}: the x offset of the mesh's mirror plane, and the mirror error there (per height). */
    static double[] mirrorPlane(Surf m) {
        int[] fi = new int[20000];
        double[][] pts = sample(m, 20000, 2, fi);
        Nearest t = new Nearest(pts);
        double[][] q = new double[5000][];
        for (int i = 0; i < 5000; i++) {
            q[i] = pts[i * 4];
        }
        java.util.function.DoubleUnaryOperator err = x0 -> {
            double[] d = new double[q.length];
            double[] d2 = new double[1];
            for (int i = 0; i < q.length; i++) {
                t.query(2 * x0 - q[i][0], q[i][1], q[i][2], d2);
                d[i] = Math.sqrt(d2[0]);
            }
            return MeshNd.median(d);
        };
        double coarse = argminOf(arange(-6.0, 6.0001, 0.5), err);
        double x0 = argminOf(arange(coarse - 0.5, coarse + 0.5001, 0.05), err);
        return new double[]{x0, err.applyAsDouble(x0) / m.extents()[1]};
    }

    private static double argminOf(double[] xs, java.util.function.DoubleUnaryOperator f) {
        double best = xs[0];
        double bv = f.applyAsDouble(xs[0]);
        for (int i = 1; i < xs.length; i++) {
            double v = f.applyAsDouble(xs[i]);
            if (v < bv) {
                bv = v;
                best = xs[i];
            }
        }
        return best;
    }

    /** {@code plane_phase}: circular mean (mod 1) of where the mesh's ax-facing planes sit, area weighted. */
    static double planePhase(Surf m, int ax) {
        double[] n = m.normals();
        int cnt = 0;
        for (int fi = 0; fi < m.nf(); fi++) {
            if (Math.abs(n[fi * 3 + ax]) > 0.985) {
                cnt++;
            }
        }
        if (cnt < 4) {
            return 0.0;
        }
        double[] re = new double[cnt];
        double[] im = new double[cnt];
        int j = 0;
        double tau = 2 * Math.PI;
        for (int fi = 0; fi < m.nf(); fi++) {
            if (Math.abs(n[fi * 3 + ax]) > 0.985) {
                double y = tau * m.centre[fi * 3 + ax];
                double w = m.area[fi];
                re[j] = w * Math.cos(y);
                im[j] = w * Math.sin(y);
                j++;
            }
        }
        double[] s = complexSum(re, im, 0, cnt);
        return mod(Math.atan2(s[1], s[0]) / (2 * Math.PI), 1.0);
    }

    /** numpy's pairwise sum of a complex128 array (four complex accumulators per block of 64). */
    static double[] complexSum(double[] re, double[] im, int off, int count) {
        int n = count * 2;
        if (n < 8) {
            double rr = -0.0;
            double ri = -0.0;
            for (int i = 0; i < count; i++) {
                rr += re[off + i];
                ri += im[off + i];
            }
            return new double[]{rr, ri};
        } else if (n <= 128) {
            double[] r = new double[8];
            for (int q = 0; q < 4; q++) {
                r[2 * q] = re[off + q];
                r[2 * q + 1] = im[off + q];
            }
            int i;
            for (i = 8; i < n - (n % 8); i += 8) {
                for (int q = 0; q < 4; q++) {
                    r[2 * q] += re[off + i / 2 + q];
                    r[2 * q + 1] += im[off + i / 2 + q];
                }
            }
            double rr = (r[0] + r[2]) + (r[4] + r[6]);
            double ri = (r[1] + r[3]) + (r[5] + r[7]);
            for (; i < n; i += 2) {
                rr += re[off + i / 2];
                ri += im[off + i / 2];
            }
            return new double[]{rr, ri};
        } else {
            int n2 = n / 2;
            n2 -= n2 % 8;
            double[] a = complexSum(re, im, off, n2 / 2);
            double[] b = complexSum(re, im, off + n2 / 2, (n - n2) / 2);
            return new double[]{a[0] + b[0], a[1] + b[1]};
        }
    }

    /** The voxel grid {@code solid2} builds. */
    static final class Solid {
        double[] fill;
        int[] shape;
        double[] origin;
        boolean[] fine;
        int[] fshape;
        double[] fine0;
    }

    /** {@code solid2}: per-pixel fill from a half-pixel voxelisation whose pixel boundaries sit at {@code phase}. */
    static Solid solid2(Surf m, double[] phase) {
        double p = 1.0 / FINE;
        double[] s = new double[3];
        for (int a = 0; a < 3; a++) {
            s[a] = mod(-p / 2 - phase[a], p);
        }
        double[] v = new double[m.v.length];
        for (int i = 0; i < v.length; i++) {
            v[i] = m.v[i] + s[i % 3];
        }
        // trimesh's voxelize_subdivide: every vertex of the mesh subdivided until each edge <= pitch / 2
        long[] hits = subdivideHits(v, m.f, p / 2.0, p);
        int[] mn = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        int[] mx = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        int nh = hits.length / 3;
        for (int i = 0; i < nh; i++) {
            for (int a = 0; a < 3; a++) {
                mn[a] = (int) Math.min(mn[a], hits[i * 3 + a]);
                mx[a] = (int) Math.max(mx[a], hits[i * 3 + a]);
            }
        }
        int[] vsh = {mx[0] - mn[0] + 1, mx[1] - mn[1] + 1, mx[2] - mn[2] + 1};
        boolean[] mat = new boolean[MeshNd.size(vsh)];
        for (int i = 0; i < nh; i++) {
            mat[MeshNd.idx(vsh, (int) (hits[i * 3] - mn[0]), (int) (hits[i * 3 + 1] - mn[1]),
                    (int) (hits[i * 3 + 2] - mn[2]))] = true;
        }
        boolean[] filled = MeshNd.fillHoles(mat, vsh);
        double[] fo = new double[3];
        int[] pre = new int[3];
        double[] k0 = new double[3];
        for (int a = 0; a < 3; a++) {
            fo[a] = mn[a] * p - s[a];
            double loB = fo[a] - p / 2;
            k0[a] = Math.floor((loB - phase[a]) + 1e-6);
            pre[a] = (int) Math.rint((loB - (phase[a] + k0[a])) / p);
        }
        int[] fsh = new int[3];
        for (int a = 0; a < 3; a++) {
            int n = vsh[a] + pre[a];
            fsh[a] = n + Math.floorMod(-n, FINE);
        }
        boolean[] fine = new boolean[MeshNd.size(fsh)];
        for (int x = 0; x < vsh[0]; x++) {
            for (int y = 0; y < vsh[1]; y++) {
                for (int z = 0; z < vsh[2]; z++) {
                    if (filled[MeshNd.idx(vsh, x, y, z)]) {
                        fine[MeshNd.idx(fsh, x + pre[0], y + pre[1], z + pre[2])] = true;
                    }
                }
            }
        }
        Solid out = new Solid();
        out.fine = fine;
        out.fshape = fsh;
        out.shape = new int[]{fsh[0] / FINE, fsh[1] / FINE, fsh[2] / FINE};
        out.fill = blockMean(fine, fsh, out.shape);
        out.origin = new double[3];
        out.fine0 = new double[3];
        for (int a = 0; a < 3; a++) {
            out.origin[a] = phase[a] + k0[a] + 0.5;
            out.fine0[a] = phase[a] + k0[a] + p / 2;
        }
        return out;
    }

    /** The mean of each pixel's FINE^3 sub-cells. */
    static double[] blockMean(boolean[] fine, int[] fsh, int[] sh) {
        double[] out = new double[MeshNd.size(sh)];
        for (int x = 0; x < fsh[0]; x++) {
            for (int y = 0; y < fsh[1]; y++) {
                for (int z = 0; z < fsh[2]; z++) {
                    if (fine[MeshNd.idx(fsh, x, y, z)]) {
                        out[MeshNd.idx(sh, x / FINE, y / FINE, z / FINE)] += 1;
                    }
                }
            }
        }
        double cells = FINE * FINE * FINE;
        for (int i = 0; i < out.length; i++) {
            out[i] /= cells;
        }
        return out;
    }

    /**
     * trimesh's {@code subdivide_to_size} (a shared midpoint per long edge, 10 passes at most) then
     * {@code round(v / pitch)}: the voxel of every vertex, original and new.
     */
    static long[] subdivideHits(double[] v0, int[] f0, double maxEdge, double pitch) {
        double[] vs = Arrays.copyOf(v0, Math.max(16, v0.length * 2));
        int nv = v0.length / 3;
        int[] faces = f0.clone();
        for (int it = 0; it <= 10; it++) {
            int nf = faces.length / 3;
            EdgeMap mid = new EdgeMap(nf * 3);
            boolean anyLong = false;
            for (int i = 0; i < faces.length; i++) {
                int a = faces[i];
                int b = faces[i - i % 3 + (i % 3 + 1) % 3];
                long key = edgeKey(a, b);
                if (mid.get(key) == EdgeMap.NONE) {
                    int lo = Math.min(a, b);
                    int hi = Math.max(a, b);
                    double dx = vs[lo * 3] - vs[hi * 3];
                    double dy = vs[lo * 3 + 1] - vs[hi * 3 + 1];
                    double dz = vs[lo * 3 + 2] - vs[hi * 3 + 2];
                    boolean l = Math.sqrt((dx * dx + dy * dy) + dz * dz) > maxEdge;
                    mid.put(key, l ? -1 : -2);
                    anyLong |= l;
                }
            }
            if (!anyLong) {
                break;
            }
            if (it >= 10) {
                throw new IllegalStateException("max_iter exceeded!");
            }
            int[] out = new int[nf * 12];
            int no = 0;
            int[] fv = new int[3];
            int[] fm = new int[3];
            for (int fi = 0; fi < nf; fi++) {
                fv[0] = faces[fi * 3];
                fv[1] = faces[fi * 3 + 1];
                fv[2] = faces[fi * 3 + 2];
                int count = 0;
                for (int k = 0; k < 3; k++) {
                    long key = edgeKey(fv[k], fv[(k + 1) % 3]);
                    int at = mid.get(key);
                    if (at == -2) {
                        fm[k] = -1;
                        continue;
                    }
                    if (at == -1) {
                        int lo = Math.min(fv[k], fv[(k + 1) % 3]);
                        int hi = Math.max(fv[k], fv[(k + 1) % 3]);
                        if ((nv + 1) * 3 > vs.length) {
                            vs = Arrays.copyOf(vs, vs.length * 2);
                        }
                        for (int c = 0; c < 3; c++) {
                            vs[nv * 3 + c] = (vs[lo * 3 + c] + vs[hi * 3 + c]) / 2;
                        }
                        at = nv++;
                        mid.put(key, at);
                    }
                    fm[k] = at;
                    count++;
                }
                if (count == 0) {
                    no = put(out, no, fv[0], fv[1], fv[2]);
                } else if (count == 1) {
                    int j = fm[0] >= 0 ? 0 : fm[1] >= 0 ? 1 : 2;
                    int a = fv[j];
                    int b = fv[(j + 1) % 3];
                    int c = fv[(j + 2) % 3];
                    int pp = fm[j];
                    no = put(out, no, a, pp, c);
                    no = put(out, no, pp, b, c);
                } else if (count == 2) {
                    int un = fm[0] < 0 ? 0 : fm[1] < 0 ? 1 : 2;
                    int j = (un + 1) % 3;
                    int a = fv[j];
                    int b = fv[(j + 1) % 3];
                    int c = fv[(j + 2) % 3];
                    int pp = fm[j];
                    int qq = fm[(j + 1) % 3];
                    double daq = sqd(vs, a, qq);
                    double dpc = sqd(vs, pp, c);
                    no = put(out, no, pp, b, qq);
                    if (daq <= dpc) {
                        no = put(out, no, a, pp, qq);
                        no = put(out, no, a, qq, c);
                    } else {
                        no = put(out, no, a, pp, c);
                        no = put(out, no, pp, qq, c);
                    }
                } else {
                    no = put(out, no, fv[0], fm[0], fm[2]);
                    no = put(out, no, fm[0], fv[1], fm[1]);
                    no = put(out, no, fm[2], fm[1], fv[2]);
                    no = put(out, no, fm[0], fm[1], fm[2]);
                }
            }
            faces = Arrays.copyOf(out, no);
        }
        long[] hits = new long[nv * 3];
        for (int i = 0; i < nv * 3; i++) {
            hits[i] = (long) Math.rint(vs[i] / pitch);
        }
        return hits;
    }

    private static int put(int[] out, int no, int a, int b, int c) {
        out[no] = a;
        out[no + 1] = b;
        out[no + 2] = c;
        return no + 3;
    }

    private static double sqd(double[] vs, int a, int b) {
        double dx = vs[a * 3] - vs[b * 3];
        double dy = vs[a * 3 + 1] - vs[b * 3 + 1];
        double dz = vs[a * 3 + 2] - vs[b * 3 + 2];
        return (dx * dx + dy * dy) + dz * dz;
    }

    /** An open-addressing long -> int map for edges ({@link #NONE} when absent). */
    static final class EdgeMap {
        static final int NONE = Integer.MIN_VALUE;
        private long[] keys;
        private int[] vals;
        private int size;
        private int mask;

        EdgeMap(int expected) {
            int cap = Integer.highestOneBit(Math.max(16, expected * 2) - 1) << 1;
            keys = new long[cap];
            vals = new int[cap];
            Arrays.fill(keys, -1L);
            mask = cap - 1;
        }

        private static int mix(long k) {
            long h = k * 0x9E3779B97F4A7C15L;
            return (int) (h ^ (h >>> 32));
        }

        int get(long k) {
            int i = mix(k) & mask;
            while (keys[i] != -1L) {
                if (keys[i] == k) {
                    return vals[i];
                }
                i = (i + 1) & mask;
            }
            return NONE;
        }

        void put(long k, int v) {
            if (size * 2 >= keys.length) {
                long[] ok = keys;
                int[] ov = vals;
                keys = new long[ok.length * 2];
                vals = new int[ok.length * 2];
                Arrays.fill(keys, -1L);
                mask = keys.length - 1;
                size = 0;
                for (int i = 0; i < ok.length; i++) {
                    if (ok[i] != -1L) {
                        put(ok[i], ov[i]);
                    }
                }
            }
            int i = mix(k) & mask;
            while (keys[i] != -1L) {
                if (keys[i] == k) {
                    vals[i] = v;
                    return;
                }
                i = (i + 1) & mask;
            }
            keys[i] = k;
            vals[i] = v;
            size++;
        }
    }

    private static long edgeKey(int a, int b) {
        return ((long) Math.min(a, b) << 32) | Math.max(a, b);
    }

    /** {@code mirror_index}: each x cell's mirror about x = 0, or -1. */
    static int[] mirrorIndex(double origin, int n) {
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            double c = origin + i;
            long j = (long) Math.rint(-c - origin);
            out[i] = j >= 0 && j < n ? (int) j : -1;
        }
        return out;
    }

    /** {@code symmetrise_fill}: a cell and its mirror averaged, except where they disagree over a region that is meant. */
    static boolean[] symmetriseFill(double[] fill, int[] sh, int[] mi) {
        int n = fill.length;
        double[] mf = new double[n];
        boolean[] a = new boolean[n];
        boolean[] b = new boolean[n];
        boolean[] dis = new boolean[n];
        boolean[] ab = new boolean[n];
        int yz = sh[1] * sh[2];
        for (int i = 0; i < n; i++) {
            int x = i / yz;
            if (mi[x] >= 0) {
                mf[i] = fill[mi[x] * yz + i % yz];
            }
            a[i] = fill[i] >= 0.5;
            b[i] = mf[i] >= 0.5;
            dis[i] = (a[i] ^ b[i]) && mi[x] >= 0;
            ab[i] = a[i] && b[i];
        }
        boolean[] near = MeshNd.dilate(ab, sh, true);
        int[] lbl = MeshNd.label(dis, sh, true, null);
        Set<Integer> far = new HashSet<>();
        for (int i = 0; i < n; i++) {
            if (dis[i] && !near[i] && lbl[i] > 0) {
                far.add(lbl[i]);
            }
        }
        boolean[] meant = new boolean[n];
        for (int i = 0; i < n; i++) {
            meant[i] = far.contains(lbl[i]);
        }
        boolean[] mm = new boolean[n];
        for (int i = 0; i < n; i++) {
            int x = i / yz;
            if (mi[x] >= 0) {
                mm[i] = meant[mi[x] * yz + i % yz];
            }
        }
        for (int i = 0; i < n; i++) {
            meant[i] |= mm[i];
        }
        for (int i = 0; i < n; i++) {
            if (mi[i / yz] >= 0 && !meant[i]) {
                fill[i] = (fill[i] + mf[i]) / 2;
            }
        }
        return meant;
    }

    // ============================================================================================ cell colours

    /** {@code colours}: the surface cells' palette colour from the nearest face, the inside from the nearest surface. */
    static int[] colours(Surf m, boolean[] occ, int[] sh, double[] origin, boolean[] surfOut, int[][][] palOut) {
        boolean[] er = MeshNd.erode(occ, sh, false);
        int n = occ.length;
        for (int i = 0; i < n; i++) {
            surfOut[i] = occ[i] && !er[i];
        }
        double[][] cen = new double[m.nf()][];
        for (int fi = 0; fi < m.nf(); fi++) {
            cen[fi] = new double[]{m.centre[fi * 3], m.centre[fi * 3 + 1], m.centre[fi * 3 + 2]};
        }
        Nearest tree = new Nearest(cen);
        int[][] pal = palette2(m);
        palOut[0] = pal;
        double[][] plab = labs(pal);
        int[] col = new int[n];
        Arrays.fill(col, -1);
        int yz = sh[1] * sh[2];
        for (int i = 0; i < n; i++) {
            if (!surfOut[i]) {
                continue;
            }
            int x = i / yz;
            int y = (i / sh[2]) % sh[1];
            int z = i % sh[2];
            int fi = tree.query(x + origin[0], y + origin[1], z + origin[2], null);
            double[] l = lab(m.rgb[fi * 3], m.rgb[fi * 3 + 1], m.rgb[fi * 3 + 2]);
            col[i] = nearestColour(l, plab);
        }
        boolean[] notSurf = new boolean[n];
        for (int i = 0; i < n; i++) {
            notSurf[i] = !surfOut[i];
        }
        int[][] ft = MeshNd.featureTransform(notSurf, sh);
        int[] out = col.clone();
        for (int i = 0; i < n; i++) {
            if (occ[i] && !surfOut[i]) {
                out[i] = col[MeshNd.idx(sh, ft[0][i], ft[1][i], ft[2][i])];
            }
        }
        return out;
    }

    /** {@code symmetrise_cols}: a differing mirror pair of colours takes the one standing out more from its 5^3 mode. */
    static int[] symmetriseCols(int[] col, int[] sh, int[] mi, int[][] pal, boolean[] meant) {
        double[][] plab = labs(pal);
        int P = pal.length;
        int n = col.length;
        double[][] cnt = new double[P][];
        for (int p = 0; p < P; p++) {
            double[] ind = new double[n];
            for (int i = 0; i < n; i++) {
                ind[i] = col[i] == p ? 1.0 : 0.0;
            }
            cnt[p] = MeshNd.uniformFilter(ind, sh, 5);
        }
        int[] mode = new int[n];
        for (int i = 0; i < n; i++) {
            int best = 0;
            for (int p = 1; p < P; p++) {
                if (cnt[p][i] > cnt[best][i]) {
                    best = p;
                }
            }
            mode[i] = best;
        }
        int[] out = col.clone();
        int yz = sh[1] * sh[2];
        for (int i = 0; i < sh[0]; i++) {
            int j = mi[i];
            if (j < 0 || j < i) {
                continue;
            }
            for (int t = 0; t < yz; t++) {
                int ia = i * yz + t;
                int jb = j * yz + t;
                int a = col[ia];
                int b = col[jb];
                if (a >= 0 && b >= 0 && a != b && !meant[ia] && !meant[jb]) {
                    double sa = dist(plab[a], plab[Math.max(mode[ia], 0)]);
                    double sb = dist(plab[b], plab[Math.max(mode[jb], 0)]);
                    int pick = sa >= sb ? a : b;
                    out[ia] = pick;
                    out[jb] = pick;
                }
            }
        }
        return out;
    }

    static double dist(double[] a, double[] b) {
        return Math.sqrt(sq3(a, b));
    }

    // ============================================================================================ S3: boxes

    static final class Sat {
        final long[] s;
        final int[] sh;

        Sat(boolean[] a, int[] shape) {
            sh = new int[]{shape[0] + 1, shape[1] + 1, shape[2] + 1};
            s = new long[sh[0] * sh[1] * sh[2]];
            for (int x = 1; x < sh[0]; x++) {
                for (int y = 1; y < sh[1]; y++) {
                    for (int z = 1; z < sh[2]; z++) {
                        long v = a[MeshNd.idx(shape, x - 1, y - 1, z - 1)] ? 1 : 0;
                        s[at(x, y, z)] = v + s[at(x - 1, y, z)] + s[at(x, y - 1, z)] + s[at(x, y, z - 1)]
                                - s[at(x - 1, y - 1, z)] - s[at(x - 1, y, z - 1)] - s[at(x, y - 1, z - 1)]
                                + s[at(x - 1, y - 1, z - 1)];
                    }
                }
            }
        }

        private int at(int x, int y, int z) {
            return (x * sh[1] + y) * sh[2] + z;
        }

        long sum(int[] lo, int[] hi) {
            return s[at(hi[0], hi[1], hi[2])] - s[at(lo[0], hi[1], hi[2])] - s[at(hi[0], lo[1], hi[2])]
                    - s[at(hi[0], hi[1], lo[2])] + s[at(lo[0], lo[1], hi[2])] + s[at(lo[0], hi[1], lo[2])]
                    + s[at(hi[0], lo[1], lo[2])] - s[at(lo[0], lo[1], lo[2])];
        }
    }

    private static boolean passes(Sat S, int[] lo, int[] hi) {
        long vol = vol(lo, hi);
        long filled = S.sum(lo, hi);
        return vol - filled <= Math.floor((1 - TAU) * vol + 1e-9);
    }

    static long vol(int[] lo, int[] hi) {
        return (long) (hi[0] - lo[0]) * (hi[1] - lo[1]) * (hi[2] - lo[2]);
    }

    /** {@code grow_pairs}: boxes grown from the deepest uncovered cell, a box's mirror placed with it. */
    static List<int[][]> growPairs(boolean[] occ, int[] sh, int[] mi, boolean[] meant, boolean pairs) {
        int n = occ.length;
        int total = 0;
        for (boolean b : occ) {
            total += b ? 1 : 0;
        }
        Sat S = new Sat(occ, sh);
        boolean[] covered = new boolean[n];
        double[] depth = MeshNd.distances(MeshNd.featureTransform(occ, sh), sh);
        List<int[][]> boxes = new ArrayList<>();
        boolean[] unc = new boolean[n];
        while (true) {
            int left = 0;
            for (int i = 0; i < n; i++) {
                unc[i] = occ[i] && !covered[i];
                left += unc[i] ? 1 : 0;
            }
            if (left < Math.max(MIN_VOL, REST * total)) {
                break;
            }
            int seed = -1;
            double bd = 0;
            for (int i = 0; i < n; i++) {
                double d = unc[i] ? depth[i] : -1;
                if (seed < 0 || d > bd) {
                    bd = d;
                    seed = i;
                }
            }
            int[] lo = {seed / (sh[1] * sh[2]), (seed / sh[2]) % sh[1], seed % sh[2]};
            int[] hi = {lo[0] + 1, lo[1] + 1, lo[2] + 1};
            Sat C = new Sat(unc, sh);
            while (true) {
                double bestScore = 0;
                int[] bl = null;
                int[] bh = null;
                for (int ax = 0; ax < 3; ax++) {
                    for (int sgn = -1; sgn <= 1; sgn += 2) {
                        int[] l2 = lo.clone();
                        int[] h2 = hi.clone();
                        int[] sl;
                        int[] shh;
                        if (sgn < 0) {
                            if (l2[ax] == 0) {
                                continue;
                            }
                            sl = l2.clone();
                            shh = h2.clone();
                            sl[ax] -= 1;
                            shh[ax] = sl[ax] + 1;
                            l2[ax] -= 1;
                        } else {
                            if (h2[ax] >= sh[ax]) {
                                continue;
                            }
                            sl = l2.clone();
                            shh = h2.clone();
                            sl[ax] = h2[ax];
                            shh[ax] = h2[ax] + 1;
                            h2[ax] += 1;
                        }
                        long vol = vol(sl, shh);
                        long filled = S.sum(sl, shh);
                        double full = (double) filled / vol;
                        double nw = (double) C.sum(sl, shh) / vol;
                        if (vol - filled <= Math.floor((1 - TAU) * vol + 1e-9) && nw >= NEW
                                && (bl == null || full + 0.01 * nw > bestScore)) {
                            bestScore = full + 0.01 * nw;
                            bl = l2;
                            bh = h2;
                        }
                    }
                }
                if (bl == null) {
                    break;
                }
                lo = bl;
                hi = bh;
            }
            List<int[][]> out = new ArrayList<>();
            out.add(new int[][]{lo.clone(), hi.clone()});
            if (pairs && mi[lo[0]] >= 0 && mi[hi[0] - 1] >= 0) {
                int[] mlo = {mi[hi[0] - 1], lo[1], lo[2]};
                int[] mhi = {mi[lo[0]] + 1, hi[1], hi[2]};
                if (mlo[0] < hi[0] && lo[0] < mhi[0]) {
                    int[] ulo = new int[3];
                    int[] uhi = new int[3];
                    for (int a = 0; a < 3; a++) {
                        ulo[a] = Math.min(lo[a], mlo[a]);
                        uhi[a] = Math.max(hi[a], mhi[a]);
                    }
                    if (passes(S, ulo, uhi)) {
                        out.clear();
                        out.add(new int[][]{ulo, uhi});
                    }
                } else if (!anyIn(meant, sh, mlo, mhi) && passes(S, mlo, mhi)) {
                    out.add(new int[][]{mlo, mhi});
                }
            }
            boolean gained = false;
            for (int[][] b : out) {
                int[] blo = b[0];
                int[] bhi = b[1];
                long vol = vol(blo, bhi);
                int gain = 0;
                for (int x = blo[0]; x < bhi[0]; x++) {
                    for (int y = blo[1]; y < bhi[1]; y++) {
                        for (int z = blo[2]; z < bhi[2]; z++) {
                            int i = MeshNd.idx(sh, x, y, z);
                            if (occ[i] && !covered[i]) {
                                gain++;
                            }
                            covered[i] |= occ[i];
                            if (vol < MIN_VOL) {
                                covered[i] = true;
                            }
                        }
                    }
                }
                if (vol < MIN_VOL) {
                    continue;
                }
                if (gain > 0) {
                    boxes.add(b);
                    gained = true;
                }
            }
            if (!gained) {
                for (int x = lo[0]; x < hi[0]; x++) {
                    for (int y = lo[1]; y < hi[1]; y++) {
                        for (int z = lo[2]; z < hi[2]; z++) {
                            covered[MeshNd.idx(sh, x, y, z)] = true;
                        }
                    }
                }
            }
        }
        return boxes;
    }

    private static boolean anyIn(boolean[] a, int[] sh, int[] lo, int[] hi) {
        for (int x = Math.max(lo[0], 0); x < Math.min(hi[0], sh[0]); x++) {
            for (int y = Math.max(lo[1], 0); y < Math.min(hi[1], sh[1]); y++) {
                for (int z = Math.max(lo[2], 0); z < Math.min(hi[2], sh[2]); z++) {
                    if (a[MeshNd.idx(sh, x, y, z)]) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** {@code owner_colour}: the box's commonest surface colour (else any colour, else 0). */
    static int ownerColour(int[] col, int[] sh, int[] lo, int[] hi, boolean[] surf) {
        Map<Integer, Integer> c1 = new HashMap<>();
        Map<Integer, Integer> c2 = new HashMap<>();
        for (int x = lo[0]; x < hi[0]; x++) {
            for (int y = lo[1]; y < hi[1]; y++) {
                for (int z = lo[2]; z < hi[2]; z++) {
                    int i = MeshNd.idx(sh, x, y, z);
                    if (col[i] >= 0) {
                        c2.merge(col[i], 1, Integer::sum);
                        if (surf[i]) {
                            c1.merge(col[i], 1, Integer::sum);
                        }
                    }
                }
            }
        }
        Map<Integer, Integer> c = c1.isEmpty() ? c2 : c1;
        return c.isEmpty() ? 0 : bincountArgmax(c);
    }

    /** {@code np.bincount(values).argmax()}: the commonest, the lowest on a tie. */
    static int bincountArgmax(Map<Integer, Integer> counts) {
        int best = -1;
        int bc = -1;
        for (var e : counts.entrySet()) {
            if (e.getValue() > bc || (e.getValue() == bc && e.getKey() < best)) {
                bc = e.getValue();
                best = e.getKey();
            }
        }
        return best;
    }

    /** {@code is_relief}: a small box one pixel thick lying flat on the solid: the slice behind it, or null. */
    static int[][] isRelief(boolean[] occ, int[] sh, int[] lo, int[] hi) {
        int[] d = {hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2]};
        if (Math.min(d[0], Math.min(d[1], d[2])) != 1 || (long) d[0] * d[1] * d[2] > RELIEF_MAX) {
            return null;
        }
        for (int ax = 0; ax < 3; ax++) {
            if (d[ax] != 1) {
                continue;
            }
            for (int side = -1; side <= 1; side += 2) {
                int k = side < 0 ? lo[ax] - 1 : hi[ax];
                if (k < 0 || k >= sh[ax]) {
                    continue;
                }
                int[] bl = lo.clone();
                int[] bh = hi.clone();
                bl[ax] = k;
                bh[ax] = k + 1;
                double behind = meanOcc(occ, sh, bl, bh);
                int k2 = side < 0 ? hi[ax] : lo[ax] - 1;
                double front;
                if (k2 < 0 || k2 >= sh[ax]) {
                    front = 0.0;
                } else {
                    int[] fl = lo.clone();
                    int[] fh = hi.clone();
                    fl[ax] = k2;
                    fh[ax] = k2 + 1;
                    front = meanOcc(occ, sh, fl, fh);
                }
                if (behind >= 0.9 && front == 0.0) {
                    return new int[][]{bl, bh};
                }
            }
        }
        return null;
    }

    static double meanOcc(boolean[] occ, int[] sh, int[] lo, int[] hi) {
        int c = 0;
        int n = 0;
        for (int x = lo[0]; x < hi[0]; x++) {
            for (int y = lo[1]; y < hi[1]; y++) {
                for (int z = lo[2]; z < hi[2]; z++) {
                    c += occ[MeshNd.idx(sh, x, y, z)] ? 1 : 0;
                    n++;
                }
            }
        }
        return (double) c / n;
    }

    // ================================================================================================ T1

    /** {@code refine}: each exposed face moved by -0.5, 0 or +0.5 px to where the fine fill crosses one half. */
    static double[][][] refine(List<int[][]> boxes, boolean[] occ, int[] sh, boolean[] fine, int[] fsh, int[] mi) {
        double[][][] out = new double[boxes.size()][][];
        for (int bi = 0; bi < boxes.size(); bi++) {
            int[] lo = boxes.get(bi)[0];
            int[] hi = boxes.get(bi)[1];
            double[] lof = {lo[0], lo[1], lo[2]};
            double[] hif = {hi[0], hi[1], hi[2]};
            for (int ax = 0; ax < 3; ax++) {
                for (int side = -1; side <= 1; side += 2) {
                    int k = side < 0 ? lo[ax] : hi[ax] - 1;
                    int nb = k + side;
                    if (nb >= 0 && nb < sh[ax]) {
                        int[] l2 = lo.clone();
                        int[] h2 = hi.clone();
                        l2[ax] = nb;
                        h2[ax] = nb + 1;
                        if (meanOcc(occ, sh, l2, h2) > 0.5) {
                            continue;
                        }
                    }
                    double[] prof = new double[3 * FINE];
                    for (int q = -2 * FINE; q < FINE; q++) {
                        int idx = side > 0 ? hi[ax] * FINE + q : lo[ax] * FINE - 1 - q;
                        if (idx < 0 || idx >= fsh[ax]) {
                            prof[q + 2 * FINE] = 0.0;
                            continue;
                        }
                        int[] fl = {lo[0] * FINE, lo[1] * FINE, lo[2] * FINE};
                        int[] fh = {hi[0] * FINE, hi[1] * FINE, hi[2] * FINE};
                        fl[ax] = idx;
                        fh[ax] = idx + 1;
                        for (int a = 0; a < 3; a++) {
                            fh[a] = Math.min(fh[a], fsh[a]);
                        }
                        prof[q + 2 * FINE] = meanOcc(fine, fsh, fl, fh);
                    }
                    int last = -1;
                    for (int i = 0; i < prof.length; i++) {
                        if (prof[i] >= 0.5) {
                            last = i;
                        }
                    }
                    if (last < 0) {
                        continue;
                    }
                    double edge = (double) (last + 1 - 2 * FINE) / FINE;
                    double off = Math.max(-0.5, Math.min(0.5, Math.rint(edge * 2) / 2));
                    if (hi[ax] - lo[ax] + off < 1.0) {
                        off = 0.0;
                    }
                    if (side > 0) {
                        hif[ax] += off;
                    } else {
                        lof[ax] -= off;
                    }
                }
            }
            out[bi] = new double[][]{lof, hif};
        }
        if (mi != null) {
            Map<List<Integer>, Integer> key = new HashMap<>();
            for (int i = 0; i < boxes.size(); i++) {
                key.put(boxKey(boxes.get(i)[0], boxes.get(i)[1]), i);
            }
            for (int i = 0; i < boxes.size(); i++) {
                int[] lo = boxes.get(i)[0];
                int[] hi = boxes.get(i)[1];
                if (mi[lo[0]] < 0 || mi[hi[0] - 1] < 0) {
                    continue;
                }
                Integer j = key.get(boxKey(new int[]{mi[hi[0] - 1], lo[1], lo[2]}, new int[]{mi[lo[0]] + 1, hi[1], hi[2]}));
                if (j == null || j < i) {
                    continue;
                }
                double[] al = out[i][0];
                double[] ah = out[i][1];
                double[] bl = out[j][0];
                double[] bh = out[j][1];
                int n0 = mi[lo[0]] + lo[0];
                double lx = (al[0] + (n0 + 1 - bh[0])) / 2;
                double hx = (ah[0] + (n0 + 1 - bl[0])) / 2;
                al[0] = lx;
                ah[0] = hx;
                bl[0] = n0 + 1 - hx;
                bh[0] = n0 + 1 - lx;
                for (int a = 1; a <= 2; a++) {
                    double l = (al[a] + bl[a]) / 2;
                    double h = (ah[a] + bh[a]) / 2;
                    al[a] = l;
                    bl[a] = l;
                    ah[a] = h;
                    bh[a] = h;
                }
            }
        }
        return out;
    }

    private static List<Integer> boxKey(int[] lo, int[] hi) {
        return List.of(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]);
    }

    // ===================================================================================== views and decals

    /** One onlooker view: per cell the commonest colour and deepest depth, and the sub-pixel image. */
    static final class View {
        int[] ci;
        double[] dmax;
        int[] img;
        double[] dep;
        int w1;
        int w2;
    }

    /** {@code axis_views2}: dense surface samples splatted into six orthographic images, the nearest winning. */
    static View[] axisViews(Surf m, int[][] pal, double[] origin, int[] sh) {
        int ss = 2;
        int n = (int) Math.max(200_000, 80 * m.totalArea());
        int[] fi = new int[n];
        double[][] pts = sample(m, n, 0, fi);
        double[][] plab = labs(pal);
        Map<Integer, Integer> cache = new HashMap<>();
        int[] pidx = new int[n];
        for (int i = 0; i < n; i++) {
            int key = (m.rgb[fi[i] * 3] << 16) | (m.rgb[fi[i] * 3 + 1] << 8) | m.rgb[fi[i] * 3 + 2];
            Integer c = cache.get(key);
            if (c == null) {
                c = nearestColour(lab(m.rgb[fi[i] * 3], m.rgb[fi[i] * 3 + 1], m.rgb[fi[i] * 3 + 2]), plab);
                cache.put(key, c);
            }
            pidx[i] = c;
        }
        double[][] g = new double[n][3];
        for (int i = 0; i < n; i++) {
            for (int a = 0; a < 3; a++) {
                g[i][a] = (pts[i][a] - origin[a]) + 0.5;
            }
        }
        View[] out = new View[6];
        int P = pal.length;
        for (int ax = 0; ax < 3; ax++) {
            int o1 = ax == 0 ? 1 : 0;
            int o2 = ax == 2 ? 1 : 2;
            int W1 = sh[o1] * ss;
            int W2 = sh[o2] * ss;
            int[] u = new int[n];
            int[] v = new int[n];
            int nok = 0;
            int[] okIdx = new int[n];
            for (int i = 0; i < n; i++) {
                u[i] = (int) Math.floor(g[i][o1] * ss);
                v[i] = (int) Math.floor(g[i][o2] * ss);
                if (u[i] >= 0 && u[i] < W1 && v[i] >= 0 && v[i] < W2) {
                    okIdx[nok++] = i;
                }
            }
            for (int side = -1; side <= 1; side += 2) {
                double[] depth = new double[nok];
                for (int t = 0; t < nok; t++) {
                    depth[t] = side * g[okIdx[t]][ax];
                }
                int[] order = MeshNd.argsort(depth);
                int[] img = new int[W1 * W2];
                double[] dep = new double[W1 * W2];
                Arrays.fill(img, -1);
                Arrays.fill(dep, Double.NEGATIVE_INFINITY);
                for (int o : order) {
                    int i = okIdx[o];
                    int at = u[i] * W2 + v[i];
                    img[at] = pidx[i];
                    dep[at] = depth[o];
                }
                View vw = new View();
                vw.img = img;
                vw.dep = dep;
                vw.w1 = W1;
                vw.w2 = W2;
                vw.ci = new int[sh[o1] * sh[o2]];
                vw.dmax = new double[sh[o1] * sh[o2]];
                for (int a = 0; a < sh[o1]; a++) {
                    for (int b = 0; b < sh[o2]; b++) {
                        int[] cnt = new int[P];
                        double dm = Double.NEGATIVE_INFINITY;
                        for (int da = 0; da < ss; da++) {
                            for (int db = 0; db < ss; db++) {
                                int at = (a * ss + da) * W2 + b * ss + db;
                                if (img[at] >= 0) {
                                    cnt[img[at]]++;
                                }
                                dm = Math.max(dm, dep[at]);
                            }
                        }
                        int best = 0;
                        for (int p = 1; p < P; p++) {
                            if (cnt[p] > cnt[best]) {
                                best = p;
                            }
                        }
                        vw.ci[a * sh[o2] + b] = cnt[best] > 0 ? best : -1;
                        vw.dmax[a * sh[o2] + b] = dm;
                    }
                }
                out[ax * 2 + (side + 1) / 2] = vw;
            }
        }
        return out;
    }

    /** {@code symmetrise_views}: the y and z images mirrored within themselves (their first axis is x). */
    static void symmetriseViews(View[] views, int[] mi, int[][] pal, int[] sh) {
        double[][] plab = labs(pal);
        for (int vi = 2; vi < 6; vi++) {
            int ax = vi / 2;
            int o2 = ax == 2 ? 1 : 2;
            View v = views[vi];
            symRows(v.ci, sh[0], sh[o2], 1, mi, plab);
            symRows(v.img, v.w1, v.w2, 2, mi, plab);
        }
    }

    private static void symRows(int[] a, int rows, int cols, int sub, int[] mi, double[][] plab) {
        for (int i = 0; i < rows; i++) {
            int cell = i / sub;
            int j0 = mi[cell];
            if (j0 < 0 || j0 < cell) {
                continue;
            }
            int j = j0 * sub + (sub - 1 - (i % sub));
            boolean any = false;
            for (int c = 0; c < cols; c++) {
                int x = a[i * cols + c];
                int y = a[j * cols + c];
                if (x >= 0 && y >= 0 && x != y) {
                    any = true;
                    break;
                }
            }
            if (!any) {
                continue;
            }
            Map<Integer, Integer> counts = new HashMap<>();
            for (int val : a) {
                if (val >= 0) {
                    counts.merge(val, 1, Integer::sum);
                }
            }
            int main = bincountArgmax(counts);
            for (int c = 0; c < cols; c++) {
                int x = a[i * cols + c];
                int y = a[j * cols + c];
                if (x >= 0 && y >= 0 && x != y) {
                    double sx = dist(plab[x], plab[main]);
                    double sy = dist(plab[y], plab[main]);
                    int pick = sx >= sy ? x : y;
                    a[i * cols + c] = pick;
                    a[j * cols + c] = pick;
                }
            }
        }
    }

    /** A shape box: cells [lo, hi), its colour and part. */
    record ShapeBox(int[] lo, int[] hi, int c, String part) {
    }

    /** A decal before placement. */
    static final class Decal {
        double[] lo;
        double[] hi;
        int c;
        double area;
        double w;
        boolean feature;
        boolean keep;
        String part;
        int ax;
        int side;
        int bi;
    }

    /** {@code decals}: each shape box face's odd colours from the onlooker views, as rectangles (F1, F2, F3). */
    static List<Decal> decals(boolean[] occ, int[] sh, int[] col, List<ShapeBox> boxes, int[][] pal, View[] views) {
        double[][] plab = labs(pal);
        boolean[] kept = new boolean[occ.length];
        for (ShapeBox b : boxes) {
            for (int x = b.lo[0]; x < b.hi[0]; x++) {
                for (int y = b.lo[1]; y < b.hi[1]; y++) {
                    for (int z = b.lo[2]; z < b.hi[2]; z++) {
                        kept[MeshNd.idx(sh, x, y, z)] = true;
                    }
                }
            }
        }
        double ytop = sh[1] * 0.45;
        Set<List<Object>> seen = new HashSet<>();
        List<Decal> out = new ArrayList<>();
        for (int bi = 0; bi < boxes.size(); bi++) {
            ShapeBox box = boxes.get(bi);
            int[] lo = box.lo;
            int[] hi = box.hi;
            int c = box.c;
            for (int ax = 0; ax < 3; ax++) {
                int o1 = ax == 0 ? 1 : 0;
                int o2 = ax == 2 ? 1 : 2;
                for (int side = -1; side <= 1; side += 2) {
                    int k = side < 0 ? lo[ax] : hi[ax] - 1;
                    int nb = k + side;
                    int H = hi[o1] - lo[o1];
                    int Wd = hi[o2] - lo[o2];
                    boolean[] layerOcc = new boolean[H * Wd];
                    int[] layerCol = new int[H * Wd];
                    boolean[] outside = new boolean[H * Wd];
                    int[] cc3 = new int[3];
                    for (int r = 0; r < H; r++) {
                        for (int q = 0; q < Wd; q++) {
                            cc3[ax] = k;
                            cc3[o1] = lo[o1] + r;
                            cc3[o2] = lo[o2] + q;
                            int i = MeshNd.idx(sh, cc3[0], cc3[1], cc3[2]);
                            layerOcc[r * Wd + q] = occ[i];
                            layerCol[r * Wd + q] = col[i];
                            if (nb >= 0 && nb < sh[ax]) {
                                cc3[ax] = nb;
                                outside[r * Wd + q] = !kept[MeshNd.idx(sh, cc3[0], cc3[1], cc3[2])];
                            } else {
                                outside[r * Wd + q] = true;
                            }
                        }
                    }
                    View view = views[ax * 2 + (side + 1) / 2];
                    double plane = side > 0 ? k + 1 : -k;
                    boolean isFace = ax == 2 && side > 0 && hi[1] > ytop;
                    int ss = isFace ? view.w1 / sh[o1] : 1;
                    int FH = H * ss;
                    int FW = Wd * ss;
                    int[] fcol = new int[FH * FW];
                    boolean[] face = new boolean[FH * FW];
                    for (int r = 0; r < FH; r++) {
                        for (int q = 0; q < FW; q++) {
                            int vc;
                            double vd;
                            if (isFace) {
                                int at = (lo[o1] * ss + r) * view.w2 + lo[o2] * ss + q;
                                vc = view.img[at];
                                vd = view.dep[at];
                            } else {
                                int at = (lo[o1] + r) * sh[o2] + lo[o2] + q;
                                vc = view.ci[at];
                                vd = view.dmax[at];
                            }
                            int li = (r / ss) * Wd + q / ss;
                            boolean vis = vd >= plane - VIEW_DEPTH && vd <= plane + 1.0 && vc >= 0;
                            fcol[r * FW + q] = vis ? vc : layerCol[li];
                            if (isFace) {
                                face[r * FW + q] = (layerOcc[li] && outside[li]) || (vis && outside[li]);
                            } else {
                                face[r * FW + q] = (layerOcc[li] || vis) && outside[li];
                            }
                        }
                    }
                    boolean[] odd = new boolean[FH * FW];
                    java.util.TreeSet<Integer> colsSeen = new java.util.TreeSet<>();
                    for (int i = 0; i < odd.length; i++) {
                        odd[i] = face[i] && fcol[i] >= 0 && fcol[i] != c;
                        if (odd[i]) {
                            colsSeen.add(fcol[i]);
                        }
                    }
                    for (int cc : colsSeen) {
                        double contrast = dist(plab[cc], plab[c]);
                        if (contrast < Math.min(DECAL_DE, KEEP_DE)) {
                            continue;
                        }
                        boolean[] mask = new boolean[odd.length];
                        int msum = 0;
                        for (int i = 0; i < odd.length; i++) {
                            mask[i] = odd[i] && fcol[i] == cc;
                            msum += mask[i] ? 1 : 0;
                        }
                        int[] ncomp = new int[1];
                        MeshNd.label(mask, new int[]{FH, FW}, false, ncomp);
                        double L = plab[cc][0];
                        if (ncomp[0] >= 3 && (double) msum / ncomp[0] / (ss * ss) < SPECKLE && 25 <= L && L <= 85
                                && !(isFace && contrast >= RAISE_DE)) {
                            continue;
                        }
                        for (int[] rc : rects2dTol(mask, face, FH, FW, DECAL_TAU)) {
                            int r0 = rc[0];
                            int c0 = rc[1];
                            int r1 = rc[2];
                            int c1 = rc[3];
                            int ms = 0;
                            for (int r = r0; r < r1; r++) {
                                for (int q = c0; q < c1; q++) {
                                    ms += mask[r * FW + q] ? 1 : 0;
                                }
                            }
                            double area = (double) ms / (ss * ss);
                            double minArea = isFace ? 0.5 : DETAIL_MIN;
                            if (area < minArea && !(contrast >= 40 && (L < 25 || L > 85))) {
                                continue;
                            }
                            double[] blo = new double[3];
                            double[] bhi = new double[3];
                            blo[ax] = k;
                            bhi[ax] = k + 1;
                            blo[o1] = lo[o1] + (double) r0 / ss;
                            bhi[o1] = lo[o1] + (double) r1 / ss;
                            blo[o2] = lo[o2] + (double) c0 / ss;
                            bhi[o2] = lo[o2] + (double) c1 / ss;
                            List<Object> key = List.of(ax, side, blo[0], blo[1], blo[2], bhi[0], bhi[1], bhi[2], cc);
                            if (!seen.add(key)) {
                                continue;
                            }
                            Decal d = new Decal();
                            d.lo = blo;
                            d.hi = bhi;
                            d.c = cc;
                            d.area = area;
                            d.w = area * contrast;
                            d.feature = (isFace && contrast >= RAISE_DE) || (contrast >= SHARP && area <= 3);
                            boolean textureKeep = contrast >= KEEP_DE && area >= KEEP_AREA;
                            d.keep = textureKeep || d.feature;
                            d.part = box.part;
                            d.ax = ax;
                            d.side = side;
                            d.bi = bi;
                            out.add(d);
                        }
                    }
                }
            }
        }
        if (!out.isEmpty() && DECAL_COVER < 1) {
            double[] neg = new double[out.size()];
            double[] w = new double[out.size()];
            for (int i = 0; i < w.length; i++) {
                w[i] = out.get(i).w;
                neg[i] = -w[i];
            }
            int[] order = MeshNd.argsort(neg);
            double total = NumpyRandom.sum(w);
            double[] cum = new double[w.length];
            double s = 0;
            for (int i = 0; i < w.length; i++) {
                s += w[order[i]];
                cum[i] = s / total;
            }
            int top = NumpyRandom.searchsortedLeft(cum, DECAL_COVER) + 1;
            Set<Integer> topSet = new HashSet<>();
            for (int i = 0; i < Math.min(top, order.length); i++) {
                topSet.add(order[i]);
            }
            List<Decal> kept2 = new ArrayList<>();
            for (int i = 0; i < out.size(); i++) {
                if (topSet.contains(i) || out.get(i).keep) {
                    kept2.add(out.get(i));
                }
            }
            out = kept2;
        }
        return out;
    }

    /** {@code rects2d_tol}: rectangles seeded at the first uncovered cell, grown while a side is tau-full and allowed. */
    static List<int[]> rects2dTol(boolean[] mask, boolean[] allowed, int H, int W, double tau) {
        boolean[] left = mask.clone();
        List<int[]> out = new ArrayList<>();
        while (true) {
            int first = -1;
            for (int i = 0; i < left.length; i++) {
                if (left[i]) {
                    first = i;
                    break;
                }
            }
            if (first < 0) {
                break;
            }
            int r0 = first / W;
            int c0 = first % W;
            int r1 = r0 + 1;
            int c1 = c0 + 1;
            boolean grew = true;
            while (grew) {
                grew = false;
                for (int side = 0; side < 4; side++) {
                    int cnt = 0;
                    int len;
                    boolean al = true;
                    if (side == 0 && r1 < H) {
                        len = c1 - c0;
                        for (int q = c0; q < c1; q++) {
                            cnt += mask[r1 * W + q] ? 1 : 0;
                            al &= allowed[r1 * W + q];
                        }
                    } else if (side == 1 && r0 > 0) {
                        len = c1 - c0;
                        for (int q = c0; q < c1; q++) {
                            cnt += mask[(r0 - 1) * W + q] ? 1 : 0;
                            al &= allowed[(r0 - 1) * W + q];
                        }
                    } else if (side == 2 && c1 < W) {
                        len = r1 - r0;
                        for (int r = r0; r < r1; r++) {
                            cnt += mask[r * W + c1] ? 1 : 0;
                            al &= allowed[r * W + c1];
                        }
                    } else if (side == 3 && c0 > 0) {
                        len = r1 - r0;
                        for (int r = r0; r < r1; r++) {
                            cnt += mask[r * W + c0 - 1] ? 1 : 0;
                            al &= allowed[r * W + c0 - 1];
                        }
                    } else {
                        continue;
                    }
                    if (al && (double) cnt / len >= tau) {
                        if (side == 0) {
                            r1++;
                        } else if (side == 1) {
                            r0--;
                        } else if (side == 2) {
                            c1++;
                        } else {
                            c0--;
                        }
                        grew = true;
                    }
                }
            }
            for (int r = r0; r < r1; r++) {
                for (int q = c0; q < c1; q++) {
                    left[r * W + q] = false;
                }
            }
            out.add(new int[]{r0, c0, r1, c1});
        }
        return out;
    }

    // ============================================================================================ T3: sticks

    /** A stick: from a to b (mesh px), its colour. */
    record Stick(double[] a, double[] b, int[] rgb) {
    }

    /** {@code trace_sticks}: long free thin parts traced along their skeleton into straight 1 px sticks. */
    static List<Stick> traceSticks(boolean[] th, int[] fsh, double[] fine0, Surf m, boolean[] fineAll, boolean[] maskOut,
                                   int[] sh) {
        double p = 1.0 / FINE;
        boolean[] closed = MeshNd.closing(th, fsh, true);
        boolean[] thb = new boolean[th.length];
        for (int i = 0; i < th.length; i++) {
            thb[i] = closed[i] || th[i];
        }
        int[] n = new int[1];
        int[] lab = MeshNd.label(thb, fsh, true, n);
        int[][] objs = MeshNd.findObjects(lab, fsh, n[0]);
        List<Stick> out = new ArrayList<>();
        double[][] cen = new double[m.nf()][];
        for (int fi = 0; fi < m.nf(); fi++) {
            cen[fi] = new double[]{m.centre[fi * 3], m.centre[fi * 3 + 1], m.centre[fi * 3 + 2]};
        }
        Nearest tri = new Nearest(cen);
        for (int li = 1; li <= n[0]; li++) {
            int[] ob = objs[li - 1];
            if (ob == null) {
                continue;
            }
            int[] off = {ob[0], ob[1], ob[2]};
            int[] csh = {ob[3] - ob[0], ob[4] - ob[1], ob[5] - ob[2]};
            boolean[] comp = new boolean[MeshNd.size(csh)];
            int npts = 0;
            for (int x = 0; x < csh[0]; x++) {
                for (int y = 0; y < csh[1]; y++) {
                    for (int z = 0; z < csh[2]; z++) {
                        boolean b = lab[MeshNd.idx(fsh, x + off[0], y + off[1], z + off[2])] == li;
                        comp[MeshNd.idx(csh, x, y, z)] = b;
                        npts += b ? 1 : 0;
                    }
                }
            }
            if (npts < 4) {
                continue;
            }
            boolean[] skel = MeshNd.skeletonize3d(comp, csh);
            List<int[]> sk = new ArrayList<>();
            Set<List<Integer>> S = new HashSet<>();
            for (int i = 0; i < skel.length; i++) {
                if (skel[i]) {
                    int[] c3 = {i / (csh[1] * csh[2]), (i / csh[2]) % csh[1], i % csh[2]};
                    sk.add(c3);
                    S.add(List.of(c3[0], c3[1], c3[2]));
                }
            }
            if (sk.size() < 3) {
                continue;
            }
            List<Integer> s0 = List.of(sk.get(0)[0], sk.get(0)[1], sk.get(0)[2]);
            Map<List<Integer>, List<Integer>> prev = new HashMap<>();
            List<Integer> e1 = bfs(s0, S, prev);
            prev.clear();
            List<Integer> e2 = bfs(e1, S, prev);
            List<List<Integer>> path = new ArrayList<>();
            List<Integer> u = e2;
            while (u != null) {
                path.add(u);
                u = prev.get(u);
            }
            double[][] P = new double[path.size()][3];
            for (int i = 0; i < path.size(); i++) {
                for (int a = 0; a < 3; a++) {
                    P[i][a] = fine0[a] + (path.get(i).get(a) + off[a]) * p;
                }
            }
            double[] lens = new double[P.length - 1];
            for (int i = 0; i + 1 < P.length; i++) {
                lens[i] = norm3(P[i + 1][0] - P[i][0], P[i + 1][1] - P[i][1], P[i + 1][2] - P[i][2]);
            }
            double length = NumpyRandom.sum(lens);
            if (length < STICK_MIN || (double) npts / Math.max(path.size(), 1) > (1.5 * FINE) * (1.5 * FINE)) {
                continue;
            }
            boolean[] dil = MeshNd.dilate(comp, csh, false);
            int shellN = 0;
            int shellFull = 0;
            for (int i = 0; i < comp.length; i++) {
                if (dil[i] && !comp[i]) {
                    int x = i / (csh[1] * csh[2]) + off[0];
                    int y = (i / csh[2]) % csh[1] + off[1];
                    int z = i % csh[2] + off[2];
                    if (x < fsh[0] && y < fsh[1] && z < fsh[2]) {
                        shellN++;
                        shellFull += fineAll[MeshNd.idx(fsh, x, y, z)] ? 1 : 0;
                    }
                }
            }
            if (shellN > 0 && (double) shellFull / shellN > 0.3) {
                continue;
            }
            List<double[]> segs = dp(Arrays.asList(P), 0.75);
            for (int i = 0; i + 1 < segs.size(); i++) {
                double[] a = segs.get(i);
                double[] b = segs.get(i + 1);
                if (norm3(b[0] - a[0], b[1] - a[1], b[2] - a[2]) < 0.5) {
                    continue;
                }
                int f = tri.query((a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2, null);
                out.add(new Stick(a, b, new int[]{m.rgb[f * 3], m.rgb[f * 3 + 1], m.rgb[f * 3 + 2]}));
            }
            for (int x = 0; x < csh[0]; x++) {
                for (int y = 0; y < csh[1]; y++) {
                    for (int z = 0; z < csh[2]; z++) {
                        int gx = x + off[0];
                        int gy = y + off[1];
                        int gz = z + off[2];
                        if (comp[MeshNd.idx(csh, x, y, z)] && th[MeshNd.idx(fsh, gx, gy, gz)]) {
                            int cx = gx / FINE;
                            int cy = gy / FINE;
                            int cz = gz / FINE;
                            if (cx < sh[0] && cy < sh[1] && cz < sh[2]) {
                                maskOut[MeshNd.idx(sh, cx, cy, cz)] = true;
                            }
                        }
                    }
                }
            }
        }
        return out;
    }

    static double norm3(double x, double y, double z) {
        return Math.sqrt((x * x + y * y) + z * z);
    }

    /** The BFS of {@code trace_sticks}: the last-found farthest skeleton cell (first of equals in discovery order). */
    private static List<Integer> bfs(List<Integer> src, Set<List<Integer>> S, Map<List<Integer>, List<Integer>> prev) {
        Map<List<Integer>, Integer> dist = new LinkedHashMap<>();
        dist.put(src, 0);
        prev.put(src, null);
        ArrayDeque<List<Integer>> q = new ArrayDeque<>();
        q.add(src);
        while (!q.isEmpty()) {
            List<Integer> u = q.poll();
            for (int dx = 0; dx < 3; dx++) {
                for (int dy = 0; dy < 3; dy++) {
                    for (int dz = 0; dz < 3; dz++) {
                        if (dx == 1 && dy == 1 && dz == 1) {
                            continue;
                        }
                        List<Integer> v = List.of(u.get(0) + dx - 1, u.get(1) + dy - 1, u.get(2) + dz - 1);
                        if (S.contains(v) && !dist.containsKey(v)) {
                            dist.put(v, dist.get(u) + 1);
                            prev.put(v, u);
                            q.add(v);
                        }
                    }
                }
            }
        }
        List<Integer> far = null;
        int fd = -1;
        for (var e : dist.entrySet()) {
            if (e.getValue() > fd) {
                fd = e.getValue();
                far = e.getKey();
            }
        }
        return far;
    }

    /** {@code dp}: Douglas-Peucker over an ordered polyline. */
    static List<double[]> dp(List<double[]> P, double tol) {
        if (P.size() <= 2) {
            return new ArrayList<>(List.of(P.get(0), P.get(P.size() - 1)));
        }
        double[] a = P.get(0);
        double[] b = P.get(P.size() - 1);
        double[] ab = {b[0] - a[0], b[1] - a[1], b[2] - a[2]};
        double L2 = (ab[0] * ab[0] + ab[1] * ab[1]) + ab[2] * ab[2];
        if (L2 == 0) {
            L2 = 1e-9;
        }
        int k = 0;
        double dk = -1;
        for (int i = 0; i < P.size(); i++) {
            double[] q = P.get(i);
            double t = (((q[0] - a[0]) * ab[0] + (q[1] - a[1]) * ab[1]) + (q[2] - a[2]) * ab[2]) / L2;
            t = Math.max(0, Math.min(1, t));
            double d = norm3(q[0] - (a[0] + t * ab[0]), q[1] - (a[1] + t * ab[1]), q[2] - (a[2] + t * ab[2]));
            if (d > dk) {
                dk = d;
                k = i;
            }
        }
        if (dk <= tol) {
            return new ArrayList<>(List.of(a, b));
        }
        List<double[]> left = dp(P.subList(0, k + 1), tol);
        List<double[]> right = dp(P.subList(k, P.size()), tol);
        List<double[]> out = new ArrayList<>(left.subList(0, left.size() - 1));
        out.addAll(right);
        return out;
    }

    /** {@code stick_part}: a 1 px square rod along +y, turned onto the segment (sculpt frame: x and z flipped). */
    static Map<String, Object> stickPart(double[] a0, double[] b0, int[] colour, double xshift) {
        double[] F = {-1.0, 1.0, -1.0};
        double[] a = new double[3];
        double[] b = new double[3];
        double[] sx = {xshift, 0, 0};
        for (int i = 0; i < 3; i++) {
            a[i] = (a0[i] + sx[i]) * F[i];
            b[i] = (b0[i] + sx[i]) * F[i];
        }
        double[] d = {b[0] - a[0], b[1] - a[1], b[2] - a[2]};
        double nd = norm3(d[0], d[1], d[2]);
        double L = nd + STICK_W * 0.5;
        double[] c = {(a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2};
        double den = Math.max(nd, 1e-9);
        double[][] M = alignVectors(new double[]{0, 1, 0}, new double[]{d[0] / den, d[1] / den, d[2] / den});
        double[] eul = eulerSxyz(M);
        double[] h = {STICK_W / 2, L / 2, STICK_W / 2};
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("from", rounded(new double[]{c[0] - h[0], c[1] - h[1], c[2] - h[2]}, 3));
        e.put("to", rounded(new double[]{c[0] + h[0], c[1] + h[1], c[2] + h[2]}, 3));
        e.put("pivot", rounded(c, 3));
        e.put("rotation", rounded(new double[]{Math.toDegrees(eul[0]), Math.toDegrees(eul[1]), Math.toDegrees(eul[2])}, 2));
        e.put("colour", hexc(colour));
        e.put("stick", true);
        return e;
    }

    /**
     * trimesh's {@code align_vectors(a, b)}: {@code bu . au^T}, each the full U of LAPACK's SVD of the 3x1 vector (the
     * QR path: one Householder reflector, its first column signed to the vector), the last column flipped when its
     * determinant is negative.
     */
    static double[][] alignVectors(double[] a, double[] b) {
        double[][] au = svdU(a);
        double[][] bu = svdU(b);
        double[][] m = new double[3][3];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                double s = 0;
                for (int k = 0; k < 3; k++) {
                    s += bu[i][k] * au[j][k];
                }
                m[i][j] = s;
            }
        }
        return m;
    }

    static double[][] svdU(double[] x) {
        double alpha = x[0];
        double xnorm = dnrm2(x[1], x[2]);
        double[][] u = new double[3][3];
        double beta;
        if (xnorm == 0) {
            u[0][0] = 1;
            u[1][1] = 1;
            u[2][2] = 1;
            beta = alpha;
        } else {
            double lapy = dlapy2(alpha, xnorm);
            beta = -(alpha >= 0 ? lapy : -lapy);
            double tau = (beta - alpha) / beta;
            double scal = 1.0 / (alpha - beta);
            double[] v = {1.0, x[1] * scal, x[2] * scal};
            // dorg2r: column 1 = (1 - tau, -tau v2, -tau v3); columns 2, 3 = e_j - tau v_j v (dlarf)
            u[0][0] = 1 - tau;
            u[1][0] = v[1] * -tau;
            u[2][0] = v[2] * -tau;
            for (int j = 1; j < 3; j++) {
                double wj = v[j];
                double t = -tau * wj;
                for (int i = 0; i < 3; i++) {
                    u[i][j] = (i == j ? 1.0 : 0.0) + v[i] * t;
                }
            }
        }
        double sg = beta >= 0 ? 1.0 : -1.0;          // dbdsdc: U_R = sign(d)
        for (int i = 0; i < 3; i++) {
            u[i][0] *= sg;
        }
        // det of the result: a reflector's -1, times the sign applied to column 1 (identity: just that sign)
        double det = (xnorm == 0 ? 1.0 : -1.0) * sg;
        if (det < 0) {
            for (int i = 0; i < 3; i++) {
                u[i][2] *= -1.0;
            }
        }
        return u;
    }

    private static double dnrm2(double a, double b) {
        return Math.sqrt(a * a + b * b);
    }

    private static double dlapy2(double x, double y) {
        double xa = Math.abs(x);
        double ya = Math.abs(y);
        double w = Math.max(xa, ya);
        double z = Math.min(xa, ya);
        if (z == 0.0 || w > Double.MAX_VALUE) {
            return w;
        }
        return w * Math.sqrt(1.0 + (z / w) * (z / w));
    }

    /** trimesh's {@code euler_from_matrix(M, "sxyz")}. */
    static double[] eulerSxyz(double[][] M) {
        int i = 0;
        int j = 1;
        int k = 2;
        double cy = Math.sqrt(M[i][i] * M[i][i] + M[j][i] * M[j][i]);
        double eps = Math.ulp(1.0) * 4.0;
        if (cy > eps) {
            return new double[]{Math.atan2(M[k][j], M[k][k]), Math.atan2(-M[k][i], cy), Math.atan2(M[j][i], M[i][i])};
        }
        return new double[]{Math.atan2(-M[j][k], M[j][j]), Math.atan2(-M[k][i], cy), 0.0};
    }

    static List<Double> rounded(double[] v, int nd) {
        List<Double> out = new ArrayList<>();
        for (double x : v) {
            out.add(MeshNd.round(x, nd));
        }
        return out;
    }

    // =================================================================================================== main

    /** {@code sculptfit2.py MESH OUT} (height 32, no box parts): reads the mesh and fits it. */
    public static Result fit(Path mesh) throws IOException {
        long t0 = System.nanoTime();
        Surf m = load(mesh, 32.0);
        return fit(m, (System.nanoTime() - t0) / 1e9);
    }

    static Result fit(Surf m, double tLoad) {
        m.derive();
        double[] ext = m.extents();
        double rescale = Math.min(1.0, LONG / Math.max(ext[0], Math.max(ext[1], ext[2])));
        if (rescale < 1.0) {
            for (int i = 0; i < m.v.length; i++) {
                m.v[i] *= rescale;
            }
            m.derive();
        }
        long t1 = System.nanoTime();
        double[] mp = mirrorPlane(m);
        double x0 = mp[0];
        double merr = mp[1];
        for (int i = 0; i < m.v.length; i += 3) {
            m.v[i] += -x0;
        }
        m.derive();
        double bx = planePhase(m, 0);
        bx = Math.min(bx, 1 - bx) < Math.abs(bx - 0.5) ? 0.0 : 0.5;
        double[] phase = {bx, 0.0, planePhase(m, 2)};
        Solid sol = solid2(m, phase);
        double[] fill = sol.fill;
        int[] sh = sol.shape;
        double[] origin = sol.origin;
        int n = fill.length;
        List<Stick> sticks = new ArrayList<>();
        // T2: a part thinner than a pixel
        boolean[] op = MeshNd.opening(sol.fine, sol.fshape, false);
        boolean[] th = new boolean[sol.fine.length];
        for (int i = 0; i < th.length; i++) {
            th[i] = sol.fine[i] && !op[i];
        }
        double[] tf = blockMean(th, sol.fshape, sh);
        double[] nrm = m.normals();
        int axisN = 0;
        for (int fi = 0; fi < m.nf(); fi++) {
            double mx = Math.max(Math.abs(nrm[fi * 3]), Math.max(Math.abs(nrm[fi * 3 + 1]), Math.abs(nrm[fi * 3 + 2])));
            axisN += mx > 0.985 ? 1 : 0;
        }
        double[] axisAreas = new double[axisN];
        int ai = 0;
        for (int fi = 0; fi < m.nf(); fi++) {
            double mx = Math.max(Math.abs(nrm[fi * 3]), Math.max(Math.abs(nrm[fi * 3 + 1]), Math.abs(nrm[fi * 3 + 2])));
            if (mx > 0.985) {
                axisAreas[ai++] = m.area[fi];
            }
        }
        double axisShare = NumpyRandom.sum(axisAreas) / m.totalArea();
        if (axisShare < STICK_AXIS) {
            boolean[] stickCells = new boolean[n];
            sticks = traceSticks(th, sol.fshape, sol.fine0, m, sol.fine, stickCells, sh);
            for (int i = 0; i < n; i++) {
                if (stickCells[i] && tf[i] >= 0.5 * Math.max(fill[i], 1e-9)) {
                    fill[i] = 0.0;
                }
            }
        }
        for (int i = 0; i < n; i++) {
            if (tf[i] > 0 && fill[i] >= THIN_FILL && fill[i] < 0.5) {
                fill[i] = 0.5;
            }
        }
        int[] mi = mirrorIndex(origin[0], sh[0]);
        int okN = 0;
        for (int j : mi) {
            okN += j >= 0 ? 1 : 0;
        }
        boolean symmetric = merr < SYM_MAX && (double) okN / mi.length > 0.6;
        boolean[] meant = new boolean[n];
        if (symmetric) {
            meant = symmetriseFill(fill, sh, mi);
        }
        boolean[] occ = new boolean[n];
        for (int i = 0; i < n; i++) {
            occ[i] = fill[i] >= 0.5;
        }
        boolean[] surf = new boolean[n];
        int[][][] palHolder = new int[1][][];
        int[] col = colours(m, occ, sh, origin, surf, palHolder);
        int[][] pal = palHolder[0];
        if (symmetric) {
            col = symmetriseCols(col, sh, mi, pal, meant);
        }
        double tGrid = (System.nanoTime() - t1) / 1e9;
        long t2 = System.nanoTime();
        List<int[][]> raw = growPairs(occ, sh, mi, meant, symmetric);
        List<ShapeBox> shape = new ArrayList<>();
        int relief = 0;
        for (int[][] b : raw) {
            int c = ownerColour(col, sh, b[0], b[1], surf);
            int[][] back = isRelief(occ, sh, b[0], b[1]);
            if (back != null) {
                Map<Integer, Integer> counts = new HashMap<>();
                for (int x = back[0][0]; x < back[1][0]; x++) {
                    for (int y = back[0][1]; y < back[1][1]; y++) {
                        for (int z = back[0][2]; z < back[1][2]; z++) {
                            int v = col[MeshNd.idx(sh, x, y, z)];
                            if (v >= 0) {
                                counts.merge(v, 1, Integer::sum);
                            }
                        }
                    }
                }
                if (!counts.isEmpty() && bincountArgmax(counts) != c) {
                    relief++;
                    continue;
                }
            }
            shape.add(new ShapeBox(b[0], b[1], c, "body"));
        }
        if (symmetric) {
            Map<List<Integer>, Integer> keyd = new HashMap<>();
            for (int i = 0; i < shape.size(); i++) {
                keyd.put(boxKey(shape.get(i).lo, shape.get(i).hi), i);
            }
            for (int i = 0; i < shape.size(); i++) {
                ShapeBox s = shape.get(i);
                if (mi[s.lo[0]] < 0 || mi[s.hi[0] - 1] < 0) {
                    continue;
                }
                Integer j = keyd.get(boxKey(new int[]{mi[s.hi[0] - 1], s.lo[1], s.lo[2]},
                        new int[]{mi[s.lo[0]] + 1, s.hi[1], s.hi[2]}));
                if (j != null && j > i) {
                    ShapeBox o = shape.get(j);
                    shape.set(j, new ShapeBox(o.lo, o.hi, s.c, o.part));
                }
            }
        }
        double tBoxes = (System.nanoTime() - t2) / 1e9;
        long t3 = System.nanoTime();
        View[] views = axisViews(m, pal, origin, sh);
        if (symmetric) {
            symmetriseViews(views, mi, pal, sh);
        }
        List<Decal> det = decals(occ, sh, col, shape, pal, views);
        List<int[][]> shapeBoxes = new ArrayList<>();
        for (ShapeBox s : shape) {
            shapeBoxes.add(new int[][]{s.lo, s.hi});
        }
        double[][][] refined = refine(shapeBoxes, occ, sh, sol.fine, sol.fshape, symmetric ? mi : null);
        double tDet = (System.nanoTime() - t3) / 1e9;

        List<Object> out = new ArrayList<>();
        Map<String, Integer> count = new HashMap<>();
        double[][][] faceOff = new double[shape.size()][][];
        for (int i = 0; i < shape.size(); i++) {
            ShapeBox s = shape.get(i);
            int cnt = count.merge(s.part, 1, Integer::sum);
            List<Double>[] ft = toSculpt(origin, refined[i][0], refined[i][1], x0);
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("name", s.part + (cnt - 1 == 0 ? "" : String.valueOf(cnt - 1)));
            e.put("from", ft[0]);
            e.put("to", ft[1]);
            List<Double> pivot = new ArrayList<>();
            for (int k = 0; k < 3; k++) {
                pivot.add(MeshNd.round((ft[0].get(k) + ft[1].get(k)) / 2, 2));
            }
            e.put("pivot", pivot);
            e.put("colour", hexc(pal[s.c]));
            e.put("part", s.part);
            out.add(e);
            double[] dl = new double[3];
            double[] dh = new double[3];
            for (int k = 0; k < 3; k++) {
                dl[k] = refined[i][0][k] - s.lo[k];
                dh[k] = refined[i][1][k] - s.hi[k];
            }
            faceOff[i] = new double[][]{dl, dh};
        }
        for (int k = 0; k < sticks.size(); k++) {
            Stick st = sticks.get(k);
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("name", "body_stick" + k);
            e.put("part", "body");
            e.putAll(stickPart(st.a(), st.b(), st.rgb(), x0));
            out.add(e);
        }
        int nraised = 0;
        for (int j = 0; j < det.size(); j++) {
            Decal d = det.get(j);
            double[] lo = d.lo.clone();
            double[] hi = d.hi.clone();
            int ax = d.ax;
            double[] dl = faceOff[d.bi][0];
            double[] dh = faceOff[d.bi][1];
            double off = d.side > 0 ? dh[ax] : dl[ax];
            lo[ax] += off;
            hi[ax] += off;
            boolean raise = d.feature;
            if (raise) {
                if (d.side > 0) {
                    lo[ax] = hi[ax];
                    hi[ax] = hi[ax] + RAISE;
                } else {
                    hi[ax] = lo[ax];
                    lo[ax] = lo[ax] - RAISE;
                }
                nraised++;
            }
            List<Double>[] ft = toSculpt(origin, lo, hi, x0);
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("name", d.part + "_detail" + j);
            e.put("from", ft[0]);
            e.put("to", ft[1]);
            e.put("pivot", ft[0]);
            e.put("colour", hexc(pal[d.c]));
            e.put("part", d.part);
            if (!raise) {
                e.put("inflate", 0.08);
            } else {
                e.put("raised", true);
            }
            out.add(e);
        }
        Map<String, Object> sculpt = new LinkedHashMap<>();
        sculpt.put("id", "fitted2");
        sculpt.put("parts", out);
        sculpt.put("scale", 1.0);
        sculpt.put("joints", new LinkedHashMap<String, Object>());
        sculpt.put("plan", null);
        int meantN = 0;
        for (boolean b : meant) {
            meantN += b ? 1 : 0;
        }
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("rescale", MeshNd.round(rescale, 4));
        info.put("mirror_x0", MeshNd.round(x0, 2));
        info.put("mirror_err", MeshNd.round(merr, 4));
        info.put("symmetric", symmetric);
        info.put("phase", rounded(phase, 3));
        info.put("grid", List.of(sh[0], sh[1], sh[2]));
        List<String> palHex = new ArrayList<>();
        for (int[] p : pal) {
            palHex.add(hexc(p));
        }
        info.put("palette", palHex);
        info.put("shape_boxes", shape.size());
        info.put("relief_dropped", relief);
        info.put("detail_boxes", det.size());
        info.put("raised", nraised);
        info.put("sticks", sticks.size());
        info.put("boxes", out.size());
        info.put("meant_cells", meantN);
        info.put("t_load_s", MeshNd.round(tLoad, 3));
        info.put("t_grid_s", MeshNd.round(tGrid, 3));
        info.put("t_boxes_s", MeshNd.round(tBoxes, 3));
        info.put("t_detail_s", MeshNd.round(tDet, 3));
        info.put("t_fit_s", MeshNd.round(tGrid + tBoxes + tDet, 3));
        return new Result(sculpt, info);
    }

    @SuppressWarnings("unchecked")
    private static List<Double>[] toSculpt(double[] origin, double[] lo, double[] hi, double x0) {
        double[] a = new double[3];
        double[] b = new double[3];
        double[] sx = {x0, 0, 0};
        for (int k = 0; k < 3; k++) {
            a[k] = ((origin[k] + lo[k]) - 0.5) + sx[k];
            b[k] = ((origin[k] + hi[k]) - 0.5) + sx[k];
        }
        return new List[]{rounded(new double[]{-b[0], a[1], -b[2]}, 3), rounded(new double[]{-a[0], b[1], -a[2]}, 3)};
    }

    // =================================================================================================== JSON

    /** Python's {@code json.dumps(obj, indent=1)}. */
    static String json(Object o) {
        StringBuilder s = new StringBuilder();
        write(s, o, 0);
        return s.toString();
    }

    private static void write(StringBuilder s, Object o, int depth) {
        if (o == null) {
            s.append("null");
        } else if (o instanceof Boolean b) {
            s.append(b ? "true" : "false");
        } else if (o instanceof Double d) {
            s.append(MeshNd.repr(d));
        } else if (o instanceof Integer || o instanceof Long) {
            s.append(o);
        } else if (o instanceof String str) {
            s.append(quote(str));
        } else if (o instanceof Map<?, ?> m) {
            if (m.isEmpty()) {
                s.append("{}");
                return;
            }
            s.append("{");
            boolean first = true;
            for (var e : m.entrySet()) {
                s.append(first ? "\n" : ",\n");
                first = false;
                s.append(" ".repeat(depth + 1)).append(quote(String.valueOf(e.getKey()))).append(": ");
                write(s, e.getValue(), depth + 1);
            }
            s.append("\n").append(" ".repeat(depth)).append("}");
        } else if (o instanceof List<?> l) {
            if (l.isEmpty()) {
                s.append("[]");
                return;
            }
            s.append("[");
            boolean first = true;
            for (Object x : l) {
                s.append(first ? "\n" : ",\n");
                first = false;
                s.append(" ".repeat(depth + 1));
                write(s, x, depth + 1);
            }
            s.append("\n").append(" ".repeat(depth)).append("]");
        } else {
            throw new IllegalArgumentException("json: " + o.getClass());
        }
    }

    private static String quote(String str) {
        StringBuilder s = new StringBuilder("\"");
        for (char ch : str.toCharArray()) {
            switch (ch) {
                case '"' -> s.append("\\\"");
                case '\\' -> s.append("\\\\");
                case '\n' -> s.append("\\n");
                default -> {
                    if (ch < 0x20 || ch > 0x7e) {
                        s.append(String.format("\\u%04x", (int) ch));
                    } else {
                        s.append(ch);
                    }
                }
            }
        }
        return s.append('"').toString();
    }
}
