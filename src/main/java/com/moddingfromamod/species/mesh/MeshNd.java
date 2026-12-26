package com.moddingfromamod.species.mesh;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayDeque;
import java.util.Arrays;

/**
 * The array library the fit step stands on, each piece a port of the numpy, scipy or scikit-image routine the
 * prototype's {@code clean24}/{@code sculptfit2} calls, decision for decision: scipy.ndimage's binary morphology,
 * {@code label}, {@code find_objects}, {@code binary_fill_holes}, the exact Euclidean feature transform behind
 * {@code distance_transform_edt(..., return_indices=True)} and {@code uniform_filter} (mode reflect); scikit-image's
 * 3D {@code skeletonize} (Lee 1994); numpy's argsort (introsort); Python's {@code round} and float repr. Grids are flat
 * C-order arrays with a shape.
 *
 * <p>Ported (row in THIRD_PARTY.md): {@link #skeletonize3d} from scikit-image 0.26.0's
 * {@code _skeletonize_lee_cy.pyx.in} (Ignacio Arganda-Carreras's BSD-licensed version for scikit-image, after Hanno
 * Homann's ITK filter), Copyright (c) 2009-2022 the scikit-image team; {@link #featureTransform} and
 * {@link #uniformFilter} from scipy 1.18.1's {@code ni_morphology.c} ({@code _VoronoiFT}, after Maurer, Qi and
 * Raghavan 2003) and {@code ni_filters.c} ({@code NI_UniformFilter1D}), Copyright (c) 2001-2002 Enthought, Inc. 2003,
 * SciPy Developers; and {@link #argsort} from numpy 2.5.5's {@code aquicksort_}
 * ({@code quicksort.hpp}), Copyright (c) 2005-2025, NumPy Developers. All three under the BSD
 * 3-Clause licence:
 *
 * <p>Redistribution and use in source and binary forms, with or without modification, are permitted provided that the
 * following conditions are met: 1. Redistributions of source code must retain the above copyright notice, this list of
 * conditions and the following disclaimer. 2. Redistributions in binary form must reproduce the above copyright notice,
 * this list of conditions and the following disclaimer in the documentation and/or other materials provided with the
 * distribution. 3. Neither the name of the copyright holder nor the names of its contributors may be used to endorse
 * or promote products derived from this software without specific prior written permission.
 *
 * <p>THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY EXPRESS OR IMPLIED
 * WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR
 * PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT,
 * INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE
 * GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF
 * LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT
 * OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
public final class MeshNd {

    private MeshNd() {
    }

    // ------------------------------------------------------------------------------------------------ shapes

    static int size(int[] sh) {
        int n = 1;
        for (int s : sh) {
            n *= s;
        }
        return n;
    }

    static int idx(int[] sh, int x, int y, int z) {
        return (x * sh[1] + y) * sh[2] + z;
    }

    /** The structuring element's offsets: {@code full} the 3^rank cube (26 / 8 neighbours), else the cross. */
    static int[][] offsets(int rank, boolean full) {
        java.util.List<int[]> out = new java.util.ArrayList<>();
        int n = (int) Math.pow(3, rank);
        for (int k = 0; k < n; k++) {
            int[] d = new int[rank];
            int r = k;
            int nz = 0;
            for (int a = rank - 1; a >= 0; a--) {
                d[a] = r % 3 - 1;
                r /= 3;
                nz += d[a] != 0 ? 1 : 0;
            }
            if (nz == 0 || (!full && nz > 1)) {
                continue;
            }
            out.add(d);
        }
        return out.toArray(new int[0][]);
    }

    private static int[] coords(int[] sh, int i) {
        int[] c = new int[sh.length];
        for (int a = sh.length - 1; a >= 0; a--) {
            c[a] = i % sh[a];
            i /= sh[a];
        }
        return c;
    }

    /** The flat index of {@code c + d}, or -1 outside the grid. */
    private static int shifted(int[] sh, int[] c, int[] d) {
        int i = 0;
        for (int a = 0; a < sh.length; a++) {
            int v = c[a] + d[a];
            if (v < 0 || v >= sh[a]) {
                return -1;
            }
            i = i * sh[a] + v;
        }
        return i;
    }

    // ---------------------------------------------------------------------------------------- binary morphology

    /** {@code binary_erosion} (border value 0: a cell at the edge with a neighbour off the grid is eroded). */
    public static boolean[] erode(boolean[] a, int[] sh, boolean full) {
        int[][] off = offsets(sh.length, full);
        boolean[] out = new boolean[a.length];
        for (int i = 0; i < a.length; i++) {
            if (!a[i]) {
                continue;
            }
            int[] c = coords(sh, i);
            boolean ok = true;
            for (int[] d : off) {
                int j = shifted(sh, c, d);
                if (j < 0 || !a[j]) {
                    ok = false;
                    break;
                }
            }
            out[i] = ok;
        }
        return out;
    }

    /** {@code binary_dilation} (border value 0). */
    public static boolean[] dilate(boolean[] a, int[] sh, boolean full) {
        int[][] off = offsets(sh.length, full);
        boolean[] out = a.clone();
        for (int i = 0; i < a.length; i++) {
            if (!a[i]) {
                continue;
            }
            int[] c = coords(sh, i);
            for (int[] d : off) {
                int j = shifted(sh, c, d);
                if (j >= 0) {
                    out[j] = true;
                }
            }
        }
        return out;
    }

    public static boolean[] opening(boolean[] a, int[] sh, boolean full) {
        return dilate(erode(a, sh, full), sh, full);
    }

    public static boolean[] closing(boolean[] a, int[] sh, boolean full) {
        return erode(dilate(a, sh, full), sh, full);
    }

    /** {@code binary_fill_holes}: background not 6-connected to the outside becomes foreground. */
    public static boolean[] fillHoles(boolean[] a, int[] sh) {
        int[][] off = offsets(sh.length, false);
        boolean[] outside = new boolean[a.length];
        ArrayDeque<Integer> q = new ArrayDeque<>();
        for (int i = 0; i < a.length; i++) {
            if (a[i]) {
                continue;
            }
            int[] c = coords(sh, i);
            boolean edge = false;
            for (int k = 0; k < sh.length; k++) {
                edge |= c[k] == 0 || c[k] == sh[k] - 1;
            }
            if (edge) {
                outside[i] = true;
                q.add(i);
            }
        }
        while (!q.isEmpty()) {
            int i = q.poll();
            int[] c = coords(sh, i);
            for (int[] d : off) {
                int j = shifted(sh, c, d);
                if (j >= 0 && !a[j] && !outside[j]) {
                    outside[j] = true;
                    q.add(j);
                }
            }
        }
        boolean[] out = new boolean[a.length];
        for (int i = 0; i < a.length; i++) {
            out[i] = !outside[i];
        }
        return out;
    }

    /**
     * {@code ndimage.label}: components numbered 1.. in the order their first cell comes in a C-order scan (as scipy
     * numbers them). {@code full}: the 3^rank structure, else the cross. Returns the labels and, in [0][0], the count.
     */
    public static int[] label(boolean[] a, int[] sh, boolean full, int[] count) {
        int[][] off = offsets(sh.length, full);
        int[] lab = new int[a.length];
        int n = 0;
        ArrayDeque<Integer> q = new ArrayDeque<>();
        for (int i = 0; i < a.length; i++) {
            if (!a[i] || lab[i] != 0) {
                continue;
            }
            lab[i] = ++n;
            q.add(i);
            while (!q.isEmpty()) {
                int u = q.poll();
                int[] c = coords(sh, u);
                for (int[] d : off) {
                    int j = shifted(sh, c, d);
                    if (j >= 0 && a[j] && lab[j] == 0) {
                        lab[j] = n;
                        q.add(j);
                    }
                }
            }
        }
        if (count != null) {
            count[0] = n;
        }
        return lab;
    }

    /** {@code find_objects} for 3D labels 1..n: per label {lo0, lo1, lo2, hi0, hi1, hi2} (hi exclusive), or null. */
    public static int[][] findObjects(int[] lab, int[] sh, int n) {
        int[][] out = new int[n][];
        for (int i = 0; i < lab.length; i++) {
            int l = lab[i];
            if (l <= 0) {
                continue;
            }
            int[] c = coords(sh, i);
            int[] b = out[l - 1];
            if (b == null) {
                out[l - 1] = new int[]{c[0], c[1], c[2], c[0] + 1, c[1] + 1, c[2] + 1};
            } else {
                for (int k = 0; k < 3; k++) {
                    b[k] = Math.min(b[k], c[k]);
                    b[3 + k] = Math.max(b[3 + k], c[k] + 1);
                }
            }
        }
        return out;
    }

    // ----------------------------------------------------------------------------------- the feature transform

    /**
     * {@code distance_transform_edt(input, return_indices=True)}'s indices: for every cell, the coordinates of the
     * nearest cell where {@code input} is false ([axis][cell]), ties broken as scipy's {@code _VoronoiFT} breaks them.
     */
    public static int[][] featureTransform(boolean[] input, int[] sh) {
        int rank = sh.length;
        int n = input.length;
        int[][] f = new int[rank][n];
        for (int i = 0; i < n; i++) {
            if (input[i]) {
                f[0][i] = -1;
            } else {
                int[] c = coords(sh, i);
                for (int k = 0; k < rank; k++) {
                    f[k][i] = c[k];
                }
            }
        }
        int mx = 0;
        for (int s : sh) {
            mx = Math.max(mx, s);
        }
        long[][] ff = new long[mx][rank];
        int[] g = new int[mx];
        int[] line = new int[mx];
        for (int d = 0; d < rank; d++) {
            // every line along axis d
            int stride = 1;
            for (int a = rank - 1; a > d; a--) {
                stride *= sh[a];
            }
            for (int i = 0; i < n; i++) {
                int[] c = coords(sh, i);
                if (c[d] != 0) {
                    continue;
                }
                for (int t = 0; t < sh[d]; t++) {
                    line[t] = i + t * stride;
                }
                voronoi(f, line, sh[d], c, rank, d, ff, g);
            }
        }
        return f;
    }

    private static void voronoi(int[][] f, int[] line, int len, int[] coor, int rank, int d, long[][] ff, int[] g) {
        int l = -1;
        for (int ii = 0; ii < len; ii++) {
            for (int jj = 0; jj < rank; jj++) {
                ff[ii][jj] = f[jj][line[ii]];
            }
        }
        for (int ii = 0; ii < len; ii++) {
            if (f[0][line[ii]] >= 0) {
                double fd = ff[ii][d];
                double wR = 0.0;
                for (int jj = 0; jj < rank; jj++) {
                    if (jj != d) {
                        double tw = ff[ii][jj] - coor[jj];
                        wR += tw * tw;
                    }
                }
                while (l >= 1) {
                    double uR = 0.0;
                    double vR = 0.0;
                    int idx1 = g[l];
                    double f1 = ff[idx1][d];
                    int idx2 = g[l - 1];
                    double a = f1 - ff[idx2][d];
                    double b = fd - f1;
                    double cc = a + b;
                    for (int jj = 0; jj < rank; jj++) {
                        if (jj != d) {
                            double co = coor[jj];
                            double tu = ff[idx2][jj] - co;
                            double tv = ff[idx1][jj] - co;
                            uR += tu * tu;
                            vR += tv * tv;
                        }
                    }
                    if (cc * vR - b * uR - a * wR - a * b * cc <= 0.0) {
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
                for (int jj = 0; jj < rank; jj++) {
                    double t = jj == d ? ff[g[l]][jj] - ii : ff[g[l]][jj] - coor[jj];
                    delta1 += t * t;
                }
                while (l < maxl) {
                    double delta2 = 0.0;
                    for (int jj = 0; jj < rank; jj++) {
                        double t = jj == d ? ff[g[l + 1]][jj] - ii : ff[g[l + 1]][jj] - coor[jj];
                        delta2 += t * t;
                    }
                    if (delta1 <= delta2) {
                        break;
                    }
                    delta1 = delta2;
                    ++l;
                }
                int idx1 = g[l];
                for (int jj = 0; jj < rank; jj++) {
                    f[jj][line[ii]] = (int) ff[idx1][jj];
                }
            }
        }
    }

    /** The distances {@code distance_transform_edt} returns with those indices. */
    public static double[] distances(int[][] ft, int[] sh) {
        int n = size(sh);
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            int[] c = coords(sh, i);
            double s = 0;
            for (int k = 0; k < sh.length; k++) {
                double t = ft[k][i] - c[k];
                s += t * t;
            }
            out[i] = Math.sqrt(s);
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------ uniform filter

    /** {@code uniform_filter(a, size)} (mode reflect), axis by axis as scipy runs it. */
    public static double[] uniformFilter(double[] a, int[] sh, int size) {
        double[] cur = a.clone();
        int size1 = size / 2;
        int size2 = size - size1 - 1;
        for (int d = 0; d < sh.length; d++) {
            int len = sh[d];
            int stride = 1;
            for (int k = sh.length - 1; k > d; k--) {
                stride *= sh[k];
            }
            double[] next = new double[cur.length];
            double[] buf = new double[len + size - 1];
            for (int i = 0; i < cur.length; i++) {
                int[] c = coords(sh, i);
                if (c[d] != 0) {
                    continue;
                }
                for (int t = -size1; t < len + size2; t++) {
                    buf[t + size1] = cur[i + reflect(t, len) * stride];
                }
                double tmp = 0.0;
                for (int ll = 0; ll < size; ++ll) {
                    tmp += buf[ll];
                }
                next[i] = tmp / size;
                for (int ll = 1; ll < len; ++ll) {
                    tmp += buf[ll - 1 + size] - buf[ll - 1];
                    next[i + ll * stride] = tmp / size;
                }
            }
            cur = next;
        }
        return cur;
    }

    /** scipy's 'reflect' extension (d c b a | a b c d | d c b a). */
    static int reflect(int t, int len) {
        if (len == 1) {
            return 0;
        }
        int p = 2 * len;
        t = Math.floorMod(t, p);
        return t < len ? t : p - 1 - t;
    }

    // ------------------------------------------------------------------------------------ skeletonize (Lee 94)

    private static final int[] EULER_ARR = {1, -1, -1, 1, -3, -1, -1, 1, -1, 1, 1, -1, 3, 1, 1, -1, -3, -1,
            3, 1, 1, -1, 3, 1, -1, 1, 1, -1, 3, 1, 1, -1, -3, 3, -1, 1, 1,
            3, -1, 1, -1, 1, 1, -1, 3, 1, 1, -1, 1, 3, 3, 1, 5, 3, 3, 1,
            -1, 1, 1, -1, 3, 1, 1, -1, -7, -1, -1, 1, -3, -1, -1, 1, -1,
            1, 1, -1, 3, 1, 1, -1, -3, -1, 3, 1, 1, -1, 3, 1, -1, 1, 1,
            -1, 3, 1, 1, -1, -3, 3, -1, 1, 1, 3, -1, 1, -1, 1, 1, -1, 3,
            1, 1, -1, 1, 3, 3, 1, 5, 3, 3, 1, -1, 1, 1, -1, 3, 1, 1, -1};
    private static final int[] EULER_LUT = new int[256];

    static {
        for (int i = 0; i < 128; i++) {
            EULER_LUT[2 * i + 1] = EULER_ARR[i];
        }
    }

    private static final int[][] NEIGHB_IDX = {
            {2, 1, 11, 10, 5, 4, 14}, {0, 9, 3, 12, 1, 10, 4}, {8, 7, 17, 16, 5, 4, 14}, {6, 15, 7, 16, 3, 12, 4},
            {20, 23, 19, 22, 11, 14, 10}, {18, 21, 9, 12, 19, 22, 10}, {26, 23, 17, 14, 25, 22, 16},
            {24, 25, 15, 16, 21, 22, 12}};

    private static final int[][] OCT_IDX = {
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

    /** scikit-image's {@code skeletonize} of a 3D image (method Lee): padded by one, thinned, cropped back. */
    public static boolean[] skeletonize3d(boolean[] a, int[] sh) {
        int P = sh[0] + 2;
        int R = sh[1] + 2;
        int C = sh[2] + 2;
        byte[] img = new byte[P * R * C];
        for (int i = 0; i < a.length; i++) {
            if (a[i]) {
                int[] c = coords(sh, i);
                img[((c[0] + 1) * R + c[1] + 1) * C + c[2] + 1] = 1;
            }
        }
        int[] borders = {4, 3, 2, 1, 5, 6};
        int numBorders = P == 3 ? 4 : 6;
        int unchanged = 0;
        byte[] nb = new byte[27];
        int[] cand = new int[img.length];
        while (unchanged < numBorders) {
            unchanged = 0;
            for (int j = 0; j < numBorders; j++) {
                int cur = borders[j];
                int nc = 0;
                for (int p = 1; p < P - 1; p++) {
                    for (int r = 1; r < R - 1; r++) {
                        for (int c = 1; c < C - 1; c++) {
                            int at = (p * R + r) * C + c;
                            if (img[at] != 1) {
                                continue;
                            }
                            boolean border = cur == 1 && img[at - 1] == 0
                                    || cur == 2 && img[at + 1] == 0
                                    || cur == 3 && img[at + C] == 0
                                    || cur == 4 && img[at - C] == 0
                                    || cur == 5 && img[at + R * C] == 0
                                    || cur == 6 && img[at - R * C] == 0;
                            if (!border) {
                                continue;
                            }
                            neighbourhood(img, R, C, p, r, c, nb);
                            if (isEndpoint(nb) || !isEulerInvariant(nb) || !isSimple(nb)) {
                                continue;
                            }
                            cand[nc++] = at;
                        }
                    }
                }
                boolean noChange = true;
                for (int i = 0; i < nc; i++) {
                    int at = cand[i];
                    int p = at / (R * C);
                    int r = (at / C) % R;
                    int c = at % C;
                    neighbourhood(img, R, C, p, r, c, nb);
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
        boolean[] out = new boolean[a.length];
        for (int i = 0; i < a.length; i++) {
            int[] c = coords(sh, i);
            out[i] = img[((c[0] + 1) * R + c[1] + 1) * C + c[2] + 1] != 0;
        }
        return out;
    }

    private static void neighbourhood(byte[] img, int R, int C, int p, int r, int c, byte[] nb) {
        // index = 9 * (dp + 1) + 3 * (dc + 1) + (dr + 1)
        for (int dp = -1; dp <= 1; dp++) {
            for (int dc = -1; dc <= 1; dc++) {
                for (int dr = -1; dr <= 1; dr++) {
                    nb[9 * (dp + 1) + 3 * (dc + 1) + (dr + 1)] = img[((p + dp) * R + r + dr) * C + c + dc];
                }
            }
        }
    }

    private static boolean isEndpoint(byte[] nb) {
        int s = 0;
        for (byte b : nb) {
            s += b;
        }
        return s == 2;
    }

    private static boolean isEulerInvariant(byte[] nb) {
        int e = 0;
        for (int[] oct : NEIGHB_IDX) {
            int n = 1;
            for (int j = 0; j < 7; j++) {
                if (nb[oct[j]] == 1) {
                    n |= 1 << (7 - j);
                }
            }
            e += EULER_LUT[n];
        }
        return e == 0;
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
        int[] ids = OCT_IDX[octant - 1];
        int[][] next = OCT_NEXT[octant - 1];
        for (int k = 0; k < 7; k++) {
            if (cube[ids[k]] == 1) {
                cube[ids[k]] = label;
                for (int o : next[k]) {
                    octree(o, label, cube);
                }
            }
        }
    }

    // --------------------------------------------------------------------------------------------- numpy bits

    /** numpy's default {@code argsort} of a float64 array on arm64 (introsort: median of three, SMALL_QUICKSORT 15). */
    public static int[] argsort(double[] v) {
        int num = v.length;
        int[] t = new int[num];
        for (int i = 0; i < num; i++) {
            t[i] = i;
        }
        if (num < 2) {
            return t;
        }
        int[] stack = new int[256];
        int[] depth = new int[128];
        int sp = 0;
        int dp = 0;
        int pl = 0;
        int pr = num - 1;
        int cdepth = (31 - Integer.numberOfLeadingZeros(num)) * 2;
        while (true) {
            if (cdepth < 0) {
                aheapsort(v, t, pl, pr - pl + 1);
            } else {
                while (pr - pl > 15) {                 // SMALL_QUICKSORT
                    int pm = pl + ((pr - pl) >> 1);
                    if (less(v[t[pm]], v[t[pl]])) {
                        swap(t, pm, pl);
                    }
                    if (less(v[t[pr]], v[t[pm]])) {
                        swap(t, pr, pm);
                    }
                    if (less(v[t[pm]], v[t[pl]])) {
                        swap(t, pm, pl);
                    }
                    double vp = v[t[pm]];
                    int pi = pl;
                    int pj = pr - 1;
                    swap(t, pm, pj);
                    for (;;) {
                        do {
                            ++pi;
                        } while (less(v[t[pi]], vp));
                        do {
                            --pj;
                        } while (less(vp, v[t[pj]]));
                        if (pi >= pj) {
                            break;
                        }
                        swap(t, pi, pj);
                    }
                    int pk = pr - 1;
                    swap(t, pi, pk);
                    if (pi - pl < pr - pi) {
                        stack[sp++] = pi + 1;
                        stack[sp++] = pr;
                        pr = pi - 1;
                    } else {
                        stack[sp++] = pl;
                        stack[sp++] = pi - 1;
                        pl = pi + 1;
                    }
                    depth[dp++] = --cdepth;
                }
                for (int pi = pl + 1; pi <= pr; ++pi) {
                    int vi = t[pi];
                    double vp = v[vi];
                    int pj = pi;
                    int pk = pi - 1;
                    while (pj > pl && less(vp, v[t[pk]])) {
                        t[pj--] = t[pk--];
                    }
                    t[pj] = vi;
                }
            }
            if (sp == 0) {
                break;
            }
            pr = stack[--sp];
            pl = stack[--sp];
            cdepth = depth[--dp];
        }
        return t;
    }

    private static boolean less(double a, double b) {
        return a < b || (b != b && a == a);
    }

    private static void swap(int[] t, int i, int j) {
        int x = t[i];
        t[i] = t[j];
        t[j] = x;
    }

    private static void aheapsort(double[] v, int[] t, int off, int n) {
        // one-based a[k] = t[off + k - 1]
        int i;
        int j;
        int tmp;
        for (int l = n >> 1; l > 0; --l) {
            tmp = t[off + l - 1];
            for (i = l, j = l << 1; j <= n; ) {
                if (j < n && less(v[t[off + j - 1]], v[t[off + j]])) {
                    j += 1;
                }
                if (less(v[tmp], v[t[off + j - 1]])) {
                    t[off + i - 1] = t[off + j - 1];
                    i = j;
                    j += j;
                } else {
                    break;
                }
            }
            t[off + i - 1] = tmp;
        }
        for (; n > 1; ) {
            tmp = t[off + n - 1];
            t[off + n - 1] = t[off];
            n -= 1;
            for (i = 1, j = 2; j <= n; ) {
                if (j < n && less(v[t[off + j - 1]], v[t[off + j]])) {
                    j++;
                }
                if (less(v[tmp], v[t[off + j - 1]])) {
                    t[off + i - 1] = t[off + j - 1];
                    i = j;
                    j += j;
                } else {
                    break;
                }
            }
            t[off + i - 1] = tmp;
        }
    }

    /** numpy's {@code median} of a 1-D array: the middle value, or the mean of the two middle values. */
    public static double median(double[] a) {
        double[] s = a.clone();
        Arrays.sort(s);
        int n = s.length;
        if (n % 2 == 1) {
            return s[n / 2];
        }
        return (s[n / 2 - 1] + s[n / 2]) / 2.0;
    }

    // ------------------------------------------------------------------------------------------- Python floats

    /** Python's {@code round(x, nd)}: correctly rounded, half to even on the exact binary value, keeping -0.0. */
    public static double round(double x, int nd) {
        if (Double.isNaN(x) || Double.isInfinite(x)) {
            return x;
        }
        double r = new BigDecimal(x).setScale(nd, RoundingMode.HALF_EVEN).doubleValue();
        if (r == 0.0 && (x < 0 || (x == 0 && 1 / x < 0))) {
            return -0.0;
        }
        return r;
    }

    /** Python's {@code repr(float)} (what {@code json.dump} writes). */
    public static String repr(double d) {
        if (d == 0) {
            return 1 / d < 0 ? "-0.0" : "0.0";
        }
        if (Double.isNaN(d)) {
            return "NaN";
        }
        if (Double.isInfinite(d)) {
            return d > 0 ? "Infinity" : "-Infinity";
        }
        BigDecimal b = new BigDecimal(Double.toString(Math.abs(d))).stripTrailingZeros();
        String digits = b.unscaledValue().toString();
        int decpt = digits.length() - b.scale();       // the decimal point sits after this many digits
        String sign = d < 0 ? "-" : "";
        if (decpt <= -4 || decpt > 16) {
            String mant = digits.length() == 1 ? digits : digits.charAt(0) + "." + digits.substring(1);
            int e = decpt - 1;
            return sign + mant + "e" + (e < 0 ? "-" : "+") + (Math.abs(e) < 10 ? "0" : "") + Math.abs(e);
        }
        if (decpt <= 0) {
            return sign + "0." + "0".repeat(-decpt) + digits;
        }
        if (decpt >= digits.length()) {
            return sign + digits + "0".repeat(decpt - digits.length()) + ".0";
        }
        return sign + digits.substring(0, decpt) + "." + digits.substring(decpt);
    }
}
