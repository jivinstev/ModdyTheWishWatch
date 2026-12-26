package com.moddingfromamod.species.mesh;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The voxel tools the parts step stands on, each a port of the library call the prototype made, decision for
 * decision: trimesh's {@code voxelized(pitch).fill()} (its edge-bisecting subdivision, then scipy's
 * {@code binary_fill_holes}), scipy's {@code distance_transform_edt} with its feature transform (Maurer et al., as
 * {@code ni_morphology.c} computes it, ties kept where scipy keeps them), {@code label}, {@code binary_dilation},
 * {@code binary_erosion} and {@code binary_opening}, and scikit-image's 3D {@code skeletonize} (Lee 1994, as
 * {@code _skeletonize_lee_cy.pyx.in} implements it: the BSD version of Arganda-Carreras's Skeletonize3D).
 *
 * <p>A grid is a {@code boolean[]} (or {@code int[]}) in C order: index {@code (x * Y + y) * Z + z}.
 *
 * <p>Parts of this file are Java ports of scipy.ndimage, Copyright (c) 2001-2002 Enthought, Inc. 2003, SciPy Developers
 * (BSD-3-Clause), scikit-image, Copyright (c) 2009-2022 the scikit-image team (BSD-3-Clause), and trimesh, Copyright
 * (c) 2023 Michael Dawson-Haggerty (MIT). Their licence texts are in {@code third_party/mesh-volume.LICENSE.txt};
 * row in THIRD_PARTY.md.
 */
final class MeshVolume {

    private MeshVolume() {
    }

    /** A grid's shape. */
    record Shape(int x, int y, int z) {
        int size() {
            return x * y * z;
        }

        int at(int i, int j, int k) {
            return (i * y + j) * z + k;
        }

        int[] coords(int flat) {
            int k = flat % z;
            int r = flat / z;
            return new int[] {r / y, r % y, k};
        }

        boolean inside(int i, int j, int k) {
            return i >= 0 && j >= 0 && k >= 0 && i < x && j < y && k < z;
        }
    }

    /** A solid: its voxels, shape and the world position of voxel (0, 0, 0)'s centre. */
    record Solid(boolean[] occ, Shape shape, double[] origin) {
    }

    // ----------------------------------------------------------------------------------------- voxelize (trimesh)

    /**
     * trimesh's {@code mesh.voxelized(pitch).fill()}: every edge longer than pitch / 2 bisected (at most 10 rounds), each
     * vertex rounded to the grid, the holes filled.
     */
    static Solid voxelize(double[] v, int[] f, double pitch) {
        double maxEdge = pitch / 2.0;
        int nv = v.length / 3;
        double[] vx = Arrays.copyOf(v, v.length);
        int[] faces = Arrays.copyOf(f, f.length);
        int count = nv;
        // Only the VERTICES count (each is rounded to a voxel), so a face whose edges are all short already is retired
        // at once: an edge's length never changes, so it would never be split again. Same vertices, far less work.
        for (int it = 0; it <= 10; it++) {
            int nf = faces.length / 3;
            // unique edges (sorted vertex pairs): one midpoint per edge, shared by the faces either side
            EdgeMap edgeId = new EdgeMap(nf * 3);
            int[] faceEdge = new int[nf * 3];
            int[] edgeA = new int[nf * 3];
            int[] edgeB = new int[nf * 3];
            int ne = 0;
            for (int i = 0; i < nf; i++) {
                for (int e = 0; e < 3; e++) {
                    int a = faces[i * 3 + e];
                    int b = faces[i * 3 + (e + 1) % 3];
                    int lo = Math.min(a, b);
                    int hi = Math.max(a, b);
                    long key = ((long) lo << 32) | (hi & 0xffffffffL);
                    int id = edgeId.getOrPut(key, ne);
                    if (id == ne) {
                        edgeA[ne] = lo;
                        edgeB[ne] = hi;
                        ne++;
                    }
                    faceEdge[i * 3 + e] = id;
                }
            }
            int[] mid = new int[ne];
            Arrays.fill(mid, -1);
            int nLong = 0;
            for (int e = 0; e < ne; e++) {
                int a = edgeA[e];
                int b = edgeB[e];
                double dx = vx[a * 3] - vx[b * 3];
                double dy = vx[a * 3 + 1] - vx[b * 3 + 1];
                double dz = vx[a * 3 + 2] - vx[b * 3 + 2];
                double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (len > maxEdge) {
                    mid[e] = count + nLong;
                    nLong++;
                }
            }
            if (nLong == 0) {
                break;
            }
            if (it >= 10) {
                throw new IllegalStateException("max_iter exceeded!");
            }
            double[] nvx = Arrays.copyOf(vx, (count + nLong) * 3);
            for (int e = 0; e < ne; e++) {
                if (mid[e] < 0) {
                    continue;
                }
                int a = edgeA[e];
                int b = edgeB[e];
                for (int k = 0; k < 3; k++) {
                    nvx[mid[e] * 3 + k] = (vx[a * 3 + k] + vx[b * 3 + k]) / 2.0;
                }
            }
            vx = nvx;
            count += nLong;
            int[] out = new int[nf * 4 * 3];
            int o = 0;
            int[] fm = new int[3];
            for (int i = 0; i < nf; i++) {
                int cnt = 0;
                for (int e = 0; e < 3; e++) {
                    fm[e] = mid[faceEdge[i * 3 + e]];
                    if (fm[e] >= 0) {
                        cnt++;
                    }
                }
                int f0 = faces[i * 3];
                int f1 = faces[i * 3 + 1];
                int f2 = faces[i * 3 + 2];
                int[] fv = {f0, f1, f2};
                if (cnt == 0) {
                    continue;                                   // retired: every edge short for good
                } else if (cnt == 1) {
                    int j = fm[0] >= 0 ? 0 : fm[1] >= 0 ? 1 : 2;
                    int a = fv[j];
                    int b = fv[(j + 1) % 3];
                    int c = fv[(j + 2) % 3];
                    int p = fm[j];
                    int[] add = {a, p, c, p, b, c};
                    for (int t : add) {
                        out[o++] = t;
                    }
                } else if (cnt == 2) {
                    int unsplit = fm[0] < 0 ? 0 : fm[1] < 0 ? 1 : 2;
                    int j = (unsplit + 1) % 3;
                    int a = fv[j];
                    int b = fv[(j + 1) % 3];
                    int c = fv[(j + 2) % 3];
                    int p = fm[j];
                    int q = fm[(j + 1) % 3];
                    double aq = sq(vx, a, q);
                    double pc = sq(vx, p, c);
                    boolean useAq = aq <= pc;
                    int[] add = useAq ? new int[] {p, b, q, a, p, q, a, q, c} : new int[] {p, b, q, a, p, c, p, q, c};
                    for (int t : add) {
                        out[o++] = t;
                    }
                } else {
                    int m0 = fm[0];
                    int m1 = fm[1];
                    int m2 = fm[2];
                    int[] add = {f0, m0, m2, m0, f1, m1, m2, m1, f2, m0, m1, m2};
                    for (int t : add) {
                        out[o++] = t;
                    }
                }
            }
            faces = Arrays.copyOf(out, o);
        }
        // hit = round(v / pitch); the grid spans the hits' bounds
        int n = count;
        long[] hit = new long[n * 3];
        long[] lo = {Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE};
        long[] hi = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE};
        for (int i = 0; i < n; i++) {
            for (int k = 0; k < 3; k++) {
                long h = (long) Math.rint(vx[i * 3 + k] / pitch);
                hit[i * 3 + k] = h;
                lo[k] = Math.min(lo[k], h);
                hi[k] = Math.max(hi[k], h);
            }
        }
        Shape s = new Shape((int) (hi[0] - lo[0] + 1), (int) (hi[1] - lo[1] + 1), (int) (hi[2] - lo[2] + 1));
        boolean[] occ = new boolean[s.size()];
        for (int i = 0; i < n; i++) {
            occ[s.at((int) (hit[i * 3] - lo[0]), (int) (hit[i * 3 + 1] - lo[1]), (int) (hit[i * 3 + 2] - lo[2]))] = true;
        }
        occ = fillHoles(occ, s);
        double[] origin = {lo[0] * pitch, lo[1] * pitch, lo[2] * pitch};
        return new Solid(occ, s, origin);
    }

    /** A long -> int open-addressing map (the edge numbering; boxed maps were most of the voxelising time). */
    private static final class EdgeMap {
        private final long[] keys;
        private final int[] vals;
        private final boolean[] used;
        private final int mask;

        EdgeMap(int expected) {
            int cap = Integer.highestOneBit(Math.max(16, expected * 2) - 1) << 1;
            keys = new long[cap];
            vals = new int[cap];
            used = new boolean[cap];
            mask = cap - 1;
        }

        /** The value under key, or put {@code fresh} there and return it. */
        int getOrPut(long key, int fresh) {
            long h = key * 0x9E3779B97F4A7C15L;
            int i = (int) (h ^ (h >>> 32)) & mask;
            while (used[i]) {
                if (keys[i] == key) {
                    return vals[i];
                }
                i = (i + 1) & mask;
            }
            used[i] = true;
            keys[i] = key;
            vals[i] = fresh;
            return fresh;
        }
    }

    private static double sq(double[] v, int a, int b) {
        double dx = v[a * 3] - v[b * 3];
        double dy = v[a * 3 + 1] - v[b * 3 + 1];
        double dz = v[a * 3 + 2] - v[b * 3 + 2];
        return dx * dx + dy * dy + dz * dz;
    }

    // ------------------------------------------------------------------------------------------------ morphology

    /** The 6 face neighbours ({@code generate_binary_structure(3, 1)}), without the centre. */
    static final int[][] FACES = {{-1, 0, 0}, {0, -1, 0}, {0, 0, -1}, {0, 0, 1}, {0, 1, 0}, {1, 0, 0}};

    /** All 26 neighbours, in {@code (a, b, c) for a in (-1,0,1) for b ... for c ...} order. */
    static final int[][] ALL26;

    static {
        List<int[]> l = new ArrayList<>();
        for (int a = -1; a <= 1; a++) {
            for (int b = -1; b <= 1; b++) {
                for (int c = -1; c <= 1; c++) {
                    if (a != 0 || b != 0 || c != 0) {
                        l.add(new int[] {a, b, c});
                    }
                }
            }
        }
        ALL26 = l.toArray(new int[0][]);
    }

    /** A ball's offsets ({@code norm(mgrid[-r:r+1]^3) <= r}), centre included. */
    static int[][] ball(int r) {
        List<int[]> l = new ArrayList<>();
        for (int a = -r; a <= r; a++) {
            for (int b = -r; b <= r; b++) {
                for (int c = -r; c <= r; c++) {
                    if (Math.sqrt(a * a + b * b + c * c) <= r) {
                        l.add(new int[] {a, b, c});
                    }
                }
            }
        }
        return l.toArray(new int[0][]);
    }

    /** scipy {@code binary_fill_holes}: background not connected (face-wise) to the grid's border becomes solid. */
    static boolean[] fillHoles(boolean[] occ, Shape s) {
        boolean[] outside = new boolean[occ.length];
        ArrayDeque<Integer> q = new ArrayDeque<>();
        for (int i = 0; i < s.x(); i++) {
            for (int j = 0; j < s.y(); j++) {
                for (int k = 0; k < s.z(); k++) {
                    boolean border = i == 0 || j == 0 || k == 0 || i == s.x() - 1 || j == s.y() - 1 || k == s.z() - 1;
                    int at = s.at(i, j, k);
                    if (border && !occ[at] && !outside[at]) {
                        outside[at] = true;
                        q.add(at);
                    }
                }
            }
        }
        flood(q, outside, occ, s);
        boolean[] out = new boolean[occ.length];
        for (int i = 0; i < occ.length; i++) {
            out[i] = !outside[i];
        }
        return out;
    }

    private static void flood(ArrayDeque<Integer> q, boolean[] mark, boolean[] wall, Shape s) {
        while (!q.isEmpty()) {
            int at = q.poll();
            int[] c = s.coords(at);
            for (int[] o : FACES) {
                int i = c[0] + o[0];
                int j = c[1] + o[1];
                int k = c[2] + o[2];
                if (s.inside(i, j, k)) {
                    int b = s.at(i, j, k);
                    if (!wall[b] && !mark[b]) {
                        mark[b] = true;
                        q.add(b);
                    }
                }
            }
        }
    }

    /** scipy {@code binary_dilation(a, structure)} (one iteration; a symmetric structure, the centre included or not). */
    static boolean[] dilate(boolean[] a, Shape s, int[][] st, boolean withCentre) {
        boolean[] out = new boolean[a.length];
        for (int i = 0; i < s.x(); i++) {
            for (int j = 0; j < s.y(); j++) {
                for (int k = 0; k < s.z(); k++) {
                    int at = s.at(i, j, k);
                    if (!a[at]) {
                        continue;
                    }
                    if (withCentre) {
                        out[at] = true;
                    }
                    for (int[] o : st) {
                        int x = i + o[0];
                        int y = j + o[1];
                        int z = k + o[2];
                        if (s.inside(x, y, z)) {
                            out[s.at(x, y, z)] = true;
                        }
                    }
                }
            }
        }
        return out;
    }

    /** scipy {@code binary_erosion(a, structure)} with border_value 0: a voxel stays when every offset is solid. */
    static boolean[] erode(boolean[] a, Shape s, int[][] st) {
        boolean[] out = new boolean[a.length];
        for (int i = 0; i < s.x(); i++) {
            for (int j = 0; j < s.y(); j++) {
                for (int k = 0; k < s.z(); k++) {
                    int at = s.at(i, j, k);
                    boolean all = true;
                    for (int[] o : st) {
                        int x = i + o[0];
                        int y = j + o[1];
                        int z = k + o[2];
                        if (!s.inside(x, y, z) || !a[s.at(x, y, z)]) {
                            all = false;
                            break;
                        }
                    }
                    out[at] = all;
                }
            }
        }
        return out;
    }

    /** scipy {@code binary_opening(a, structure=ball(r))}. */
    static boolean[] open(boolean[] a, Shape s, int r) {
        int[][] b = ball(r);
        return dilate(erode(a, s, b), s, b, false);
    }

    /**
     * scipy {@code label(a, structure)}: connected components numbered 1.. in the order of their first voxel in C order
     * (what scipy's merge table yields). {@code full}: 26-connected (3x3x3 ones), else face-connected.
     */
    static int[] label(boolean[] a, Shape s, boolean full, int[] count) {
        int[][] st = full ? ALL26 : FACES;
        int[] lab = new int[a.length];
        int n = 0;
        ArrayDeque<Integer> q = new ArrayDeque<>();
        for (int at = 0; at < a.length; at++) {
            if (!a[at] || lab[at] != 0) {
                continue;
            }
            n++;
            lab[at] = n;
            q.add(at);
            while (!q.isEmpty()) {
                int p = q.poll();
                int[] c = s.coords(p);
                for (int[] o : st) {
                    int i = c[0] + o[0];
                    int j = c[1] + o[1];
                    int k = c[2] + o[2];
                    if (s.inside(i, j, k)) {
                        int b = s.at(i, j, k);
                        if (a[b] && lab[b] == 0) {
                            lab[b] = n;
                            q.add(b);
                        }
                    }
                }
            }
        }
        count[0] = n;
        return lab;
    }

    // ----------------------------------------------------------------------------------- distance transform (scipy)

    /**
     * scipy {@code distance_transform_edt(input, return_indices=True)}: for every voxel, the flat index of the nearest
     * voxel where {@code input} is false (itself when it is false). Ties fall where scipy's Voronoi pass leaves them.
     */
    static int[] featureTransform(boolean[] input, Shape s) {
        int[] dims = {s.x(), s.y(), s.z()};
        int n = input.length;
        // f[d][voxel]: the feature's coordinate on axis d; -1 marks "none yet" on axis 0
        int[][] ft = new int[3][n];
        // stage 0 initialisation along axis 0, then the Voronoi pass along axes 0, 1, 2
        for (int at = 0; at < n; at++) {
            int[] c = s.coords(at);
            if (input[at]) {
                ft[0][at] = -1;
            } else {
                ft[0][at] = c[0];
                ft[1][at] = c[1];
                ft[2][at] = c[2];
            }
        }
        int mx = Math.max(dims[0], Math.max(dims[1], dims[2]));
        int[][] f = new int[mx][3];
        int[] g = new int[mx];
        int[] line = new int[mx];
        for (int d = 0; d < 3; d++) {
            int[] coor = new int[3];
            int a1 = d == 0 ? 1 : 0;
            int a2 = d == 2 ? 1 : 2;
            for (int u = 0; u < dims[a1]; u++) {
                for (int w = 0; w < dims[a2]; w++) {
                    coor[a1] = u;
                    coor[a2] = w;
                    int len = dims[d];
                    for (int ii = 0; ii < len; ii++) {
                        coor[d] = ii;
                        line[ii] = s.at(coor[0], coor[1], coor[2]);
                    }
                    voronoi(ft, line, len, coor, d, f, g);
                }
            }
        }
        int[] out = new int[n];
        for (int at = 0; at < n; at++) {
            out[at] = ft[0][at] < 0 ? -1 : s.at(ft[0][at], ft[1][at], ft[2][at]);
        }
        return out;
    }

    private static void voronoi(int[][] ft, int[] line, int len, int[] coor, int d, int[][] f, int[] g) {
        int l = -1;
        for (int ii = 0; ii < len; ii++) {
            for (int jj = 0; jj < 3; jj++) {
                f[ii][jj] = ft[jj][line[ii]];
            }
        }
        for (int ii = 0; ii < len; ii++) {
            if (ft[0][line[ii]] >= 0) {
                double fd = f[ii][d];
                double wR = 0.0;
                for (int jj = 0; jj < 3; jj++) {
                    if (jj != d) {
                        double tw = f[ii][jj] - coor[jj];
                        wR += tw * tw;
                    }
                }
                while (l >= 1) {
                    double uR = 0.0;
                    double vR = 0.0;
                    int idx1 = g[l];
                    double f1 = f[idx1][d];
                    int idx2 = g[l - 1];
                    double a = f1 - f[idx2][d];
                    double b = fd - f1;
                    double c = a + b;
                    for (int jj = 0; jj < 3; jj++) {
                        if (jj != d) {
                            double cc = coor[jj];
                            double tu = f[idx2][jj] - cc;
                            double tv = f[idx1][jj] - cc;
                            uR += tu * tu;
                            vR += tv * tv;
                        }
                    }
                    if (c * vR - b * uR - a * wR - a * b * c <= 0.0) {
                        break;
                    }
                    --l;
                }
                ++l;
                g[l] = ii;
            }
        }
        int maxl = l;
        if (maxl >= 0) {
            l = 0;
            for (int ii = 0; ii < len; ii++) {
                double delta1 = 0.0;
                for (int jj = 0; jj < 3; jj++) {
                    double t = jj == d ? f[g[l]][jj] - ii : f[g[l]][jj] - coor[jj];
                    delta1 += t * t;
                }
                while (l < maxl) {
                    double delta2 = 0.0;
                    for (int jj = 0; jj < 3; jj++) {
                        double t = jj == d ? f[g[l + 1]][jj] - ii : f[g[l + 1]][jj] - coor[jj];
                        delta2 += t * t;
                    }
                    if (delta1 <= delta2) {
                        break;
                    }
                    delta1 = delta2;
                    ++l;
                }
                int idx1 = g[l];
                for (int jj = 0; jj < 3; jj++) {
                    ft[jj][line[ii]] = f[idx1][jj];
                }
            }
        }
    }

    /** scipy {@code distance_transform_edt(input)}: the distance from each voxel to the nearest false voxel. */
    static double[] edt(boolean[] input, Shape s) {
        int[] ft = featureTransform(input, s);
        double[] out = new double[input.length];
        for (int at = 0; at < input.length; at++) {
            if (ft[at] < 0) {
                out[at] = Double.POSITIVE_INFINITY;
                continue;
            }
            int[] c = s.coords(at);
            int[] e = s.coords(ft[at]);
            double dx = e[0] - c[0];
            double dy = e[1] - c[1];
            double dz = e[2] - c[2];
            out[at] = Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
        return out;
    }

    // -------------------------------------------------------------------------------- skeletonize (scikit-image)

    private static final int[] EULER_LUT = new int[256];

    static {
        int[] arr = {1, -1, -1, 1, -3, -1, -1, 1, -1, 1, 1, -1, 3, 1, 1, -1, -3, -1,
            3, 1, 1, -1, 3, 1, -1, 1, 1, -1, 3, 1, 1, -1, -3, 3, -1, 1, 1,
            3, -1, 1, -1, 1, 1, -1, 3, 1, 1, -1, 1, 3, 3, 1, 5, 3, 3, 1,
            -1, 1, 1, -1, 3, 1, 1, -1, -7, -1, -1, 1, -3, -1, -1, 1, -1,
            1, 1, -1, 3, 1, 1, -1, -3, -1, 3, 1, 1, -1, 3, 1, -1, 1, 1,
            -1, 3, 1, 1, -1, -3, 3, -1, 1, 1, 3, -1, 1, -1, 1, 1, -1, 3,
            1, 1, -1, 1, 3, 3, 1, 5, 3, 3, 1, -1, 1, 1, -1, 3, 1, 1, -1};
        for (int i = 0; i < 128; i++) {
            EULER_LUT[2 * i + 1] = arr[i];
        }
    }

    private static final int[][] OCTANT_IDX = {
        {2, 1, 11, 10, 5, 4, 14}, {0, 9, 3, 12, 1, 10, 4}, {8, 7, 17, 16, 5, 4, 14}, {6, 15, 7, 16, 3, 12, 4},
        {20, 23, 19, 22, 11, 14, 10}, {18, 21, 9, 12, 19, 22, 10}, {26, 23, 17, 14, 25, 22, 16},
        {24, 25, 15, 16, 21, 22, 12}};

    private static final int[][] OCT_POINTS = {
        {0, 1, 3, 4, 9, 10, 12}, {1, 4, 10, 2, 5, 11, 13}, {3, 4, 12, 6, 7, 14, 15}, {4, 5, 13, 7, 15, 8, 16},
        {9, 10, 12, 17, 18, 20, 21}, {10, 11, 13, 18, 21, 19, 22}, {12, 14, 15, 20, 21, 23, 24},
        {13, 15, 16, 21, 22, 24, 25}};

    private static final int[][][] OCT_NEXT = {
        {{}, {2}, {3}, {2, 3, 4}, {5}, {2, 5, 6}, {3, 5, 7}},
        {{1}, {1, 3, 4}, {1, 5, 6}, {}, {4}, {6}, {4, 6, 8}},
        {{1}, {1, 2, 4}, {1, 5, 7}, {}, {4}, {7}, {4, 7, 8}},
        {{1, 2, 3}, {2}, {2, 6, 8}, {3}, {3, 7, 8}, {}, {8}},
        {{1}, {1, 2, 6}, {1, 3, 7}, {}, {6}, {7}, {6, 7, 8}},
        {{1, 2, 5}, {2}, {2, 4, 8}, {5}, {5, 7, 8}, {}, {8}},
        {{1, 3, 5}, {3}, {3, 4, 8}, {5}, {5, 6, 8}, {}, {8}},
        {{2, 4, 6}, {3, 4, 7}, {4}, {5, 6, 7}, {6}, {7}, {}}};

    /** scikit-image {@code skeletonize} of a 3D solid (Lee 1994). */
    static boolean[] skeletonize(boolean[] occ, Shape s) {
        int px = s.x() + 2;
        int py = s.y() + 2;
        int pz = s.z() + 2;
        byte[] img = new byte[px * py * pz];
        for (int i = 0; i < s.x(); i++) {
            for (int j = 0; j < s.y(); j++) {
                for (int k = 0; k < s.z(); k++) {
                    if (occ[s.at(i, j, k)]) {
                        img[((i + 1) * py + j + 1) * pz + k + 1] = 1;
                    }
                }
            }
        }
        int[] borders = {4, 3, 2, 1, 5, 6};
        int numBorders = px == 3 ? 4 : 6;
        int unchanged = 0;
        byte[] nb = new byte[27];
        int[] cand = new int[1024];
        while (unchanged < numBorders) {
            unchanged = 0;
            for (int jb = 0; jb < numBorders; jb++) {
                int border = borders[jb];
                int nc = 0;
                for (int p = 1; p < px - 1; p++) {
                    for (int r = 1; r < py - 1; r++) {
                        for (int c = 1; c < pz - 1; c++) {
                            int at = (p * py + r) * pz + c;
                            if (img[at] != 1) {
                                continue;
                            }
                            boolean isBorder = border == 1 && img[at - 1] == 0
                                || border == 2 && img[at + 1] == 0
                                || border == 3 && img[at + pz] == 0
                                || border == 4 && img[at - pz] == 0
                                || border == 5 && img[at + py * pz] == 0
                                || border == 6 && img[at - py * pz] == 0;
                            if (!isBorder) {
                                continue;
                            }
                            neighbourhood(img, p, r, c, py, pz, nb);
                            if (isEndpoint(nb) || !isEulerInvariant(nb) || !isSimple(nb)) {
                                continue;
                            }
                            if (nc == cand.length) {
                                cand = Arrays.copyOf(cand, nc * 2);
                            }
                            cand[nc++] = at;
                        }
                    }
                }
                boolean noChange = true;
                for (int i = 0; i < nc; i++) {
                    int at = cand[i];
                    int c = at % pz;
                    int r = (at / pz) % py;
                    int p = at / (pz * py);
                    neighbourhood(img, p, r, c, py, pz, nb);
                    if (isSimple(nb)) {
                        img[at] = 0;
                        noChange = false;
                    }
                }
                if (noChange) {
                    unchanged++;
                }
            }
        }
        boolean[] out = new boolean[occ.length];
        for (int i = 0; i < s.x(); i++) {
            for (int j = 0; j < s.y(); j++) {
                for (int k = 0; k < s.z(); k++) {
                    out[s.at(i, j, k)] = img[((i + 1) * py + j + 1) * pz + k + 1] != 0;
                }
            }
        }
        return out;
    }

    private static void neighbourhood(byte[] img, int p, int r, int c, int py, int pz, byte[] nb) {
        // index = (dp + 1) * 9 + (dc + 1) * 3 + (dr + 1): get_neighborhood's numbering
        int n = 0;
        for (int dp = -1; dp <= 1; dp++) {
            for (int dc = -1; dc <= 1; dc++) {
                for (int dr = -1; dr <= 1; dr++) {
                    nb[n++] = img[((p + dp) * py + (r + dr)) * pz + (c + dc)];
                }
            }
        }
    }

    private static boolean isEndpoint(byte[] nb) {
        int s = 0;
        for (int j = 0; j < 27; j++) {
            s += nb[j];
        }
        return s == 2;
    }

    private static boolean isEulerInvariant(byte[] nb) {
        int euler = 0;
        for (int o = 0; o < 8; o++) {
            int n = 1;
            for (int j = 0; j < 7; j++) {
                if (nb[OCTANT_IDX[o][j]] == 1) {
                    n |= 1 << (7 - j);
                }
            }
            euler += EULER_LUT[n];
        }
        return euler == 0;
    }

    private static boolean isSimple(byte[] nb) {
        int[] cube = new int[26];
        for (int i = 0; i < 13; i++) {
            cube[i] = nb[i];
        }
        for (int i = 13; i < 26; i++) {
            cube[i] = nb[i + 1];
        }
        int label = 2;
        for (int i = 0; i < 26; i++) {
            if (cube[i] == 1) {
                int oct;
                if (i == 0 || i == 1 || i == 3 || i == 4 || i == 9 || i == 10 || i == 12) {
                    oct = 1;
                } else if (i == 2 || i == 5 || i == 11 || i == 13) {
                    oct = 2;
                } else if (i == 6 || i == 7 || i == 14 || i == 15) {
                    oct = 3;
                } else if (i == 8 || i == 16) {
                    oct = 4;
                } else if (i == 17 || i == 18 || i == 20 || i == 21) {
                    oct = 5;
                } else if (i == 19 || i == 22) {
                    oct = 6;
                } else if (i == 23 || i == 24) {
                    oct = 7;
                } else {
                    oct = 8;
                }
                octree(oct, label, cube);
                label++;
                if (label - 2 >= 2) {
                    return false;
                }
            }
        }
        return true;
    }

    private static void octree(int octant, int label, int[] cube) {
        int[] pts = OCT_POINTS[octant - 1];
        int[][] next = OCT_NEXT[octant - 1];
        for (int t = 0; t < 7; t++) {
            if (cube[pts[t]] == 1) {
                cube[pts[t]] = label;
                for (int o : next[t]) {
                    octree(o, label, cube);
                }
            }
        }
    }
}
