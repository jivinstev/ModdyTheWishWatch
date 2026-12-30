package com.moddingfromamod.species.mesh;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * The box maths the prototype's game steps share, ported from {@code trimesh.transformations}
 * ({@code euler_matrix}/{@code euler_from_matrix} 'sxyz', {@code rotation_matrix}) and {@code armrest22}
 * ({@code local}, {@code worlds}, {@code corners}). A box turns about its pivot by its rotation (degrees, applied x,
 * then y, then z) and is carried by its parents' turns; its coordinates are absolute. Products are summed left to
 * right where numpy's small products are, and in the BLAS's own order where numpy hands them to it (see {@link #mul}).
 * The trig is {@code StrictMath}'s (the same bits on every JVM).
 *
 * <p>{@link #euler}, {@link #eulerFrom} and {@link #rotation} are ported from {@code transformations.py} as bundled in
 * trimesh (github.com/mikedh/trimesh), under the BSD 3-clause licence (row in THIRD_PARTY.md):
 *
 * <p>Copyright (c) 2006-2017, Christoph Gohlke. Copyright (c) 2006-2017, The Regents of the University of California.
 * Produced at the Laboratory for Fluorescence Dynamics. All rights reserved. (licence-scan: allow the BSD-3-Clause notice of the ported transformations.py)
 *
 * <p>Redistribution and use in source and binary forms, with or without modification, are permitted provided that the
 * following conditions are met: (1) Redistributions of source code must retain the above copyright notice, this list
 * of conditions and the following disclaimer. (2) Redistributions in binary form must reproduce the above copyright
 * notice, this list of conditions and the following disclaimer in the documentation and/or other materials provided
 * with the distribution. (3) Neither the name of the copyright holders nor the names of any contributors may be used to
 * endorse or promote products derived from this software without specific prior written permission.
 *
 * <p>THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES,
 * INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
 * SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
 * SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY,
 * WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
 * OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
final class MeshBoxMath {

    private MeshBoxMath() {
    }

    static double[][] eye() {
        double[][] m = new double[4][4];
        for (int i = 0; i < 4; i++) {
            m[i][i] = 1.0;
        }
        return m;
    }

    static double[][] translation(double x, double y, double z) {
        double[][] m = eye();
        m[0][3] = x;
        m[1][3] = y;
        m[2][3] = z;
        return m;
    }

    /**
     * {@code A @ B}. A 4-term product is summed as the BLAS numpy calls sums it (Apple's Accelerate, where the
     * prototype's reference files were made): {@code fma(a2, b2, a0*b0) + fma(a3, b3, a1*b1)} for a matrix product.
     */
    static double[][] mul(double[][] a, double[][] b) {
        int n = a.length;
        int p = b[0].length;
        int q = b.length;
        double[][] c = new double[n][p];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < p; j++) {
                if (q == 4) {
                    c[i][j] = Math.fma(a[i][2], b[2][j], a[i][0] * b[0][j]) + Math.fma(a[i][3], b[3][j], a[i][1] * b[1][j]);
                } else {
                    double s = 0.0;
                    for (int k = 0; k < q; k++) {
                        s += a[i][k] * b[k][j];
                    }
                    c[i][j] = s;
                }
            }
        }
        return c;
    }

    /** {@code M @ v} for a 4x4 matrix and a 4-vector (a matrix-vector product: {@code (t0 + t2) + (t1 + t3)}). */
    static double[] apply(double[][] m, double[] v) {
        double[] out = new double[4];
        for (int i = 0; i < 4; i++) {
            out[i] = (m[i][0] * v[0] + m[i][2] * v[2]) + (m[i][1] * v[1] + m[i][3] * v[3]);
        }
        return out;
    }

    /** {@code R.T @ v} for the upper-left 3x3 (a transposed matrix-vector product: fused, left to right). */
    static double[] turnT(double[][] r, double[] v) {
        double[] out = new double[3];
        for (int i = 0; i < 3; i++) {
            out[i] = Math.fma(r[2][i], v[2], Math.fma(r[1][i], v[1], r[0][i] * v[0]));
        }
        return out;
    }

    /** {@code (M @ [x, y, z, 1])[:3]}. */
    static double[] point(double[][] m, double[] p) {
        double[] r = apply(m, new double[]{p[0], p[1], p[2], 1.0});
        return new double[]{r[0], r[1], r[2]};
    }

    /** The upper-left 3x3 times v. */
    static double[] turn(double[][] m, double[] v) {
        double[] out = new double[3];
        for (int i = 0; i < 3; i++) {
            double s = 0.0;
            for (int k = 0; k < 3; k++) {
                s += m[i][k] * v[k];
            }
            out[i] = s;
        }
        return out;
    }

    static double dot(double[] a, double[] b) {
        double s = 0.0;
        for (int i = 0; i < a.length; i++) {
            s += a[i] * b[i];
        }
        return s;
    }

    static double norm(double[] a) {
        return Math.sqrt(dot(a, a));
    }

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    /** {@code trimesh.transformations.euler_matrix(ai, aj, ak, "sxyz")}. */
    static double[][] euler(double ai, double aj, double ak) {
        double si = StrictMath.sin(ai);
        double sj = StrictMath.sin(aj);
        double sk = StrictMath.sin(ak);
        double ci = StrictMath.cos(ai);
        double cj = StrictMath.cos(aj);
        double ck = StrictMath.cos(ak);
        double cc = ci * ck;
        double cs = ci * sk;
        double sc = si * ck;
        double ss = si * sk;
        double[][] m = eye();
        m[0][0] = cj * ck;
        m[0][1] = sj * sc - cs;
        m[0][2] = sj * cc + ss;
        m[1][0] = cj * sk;
        m[1][1] = sj * ss + cc;
        m[1][2] = sj * cs - sc;
        m[2][0] = -sj;
        m[2][1] = cj * si;
        m[2][2] = cj * ci;
        return m;
    }

    private static final double EPS = Math.ulp(1.0) * 4.0;

    /** {@code trimesh.transformations.euler_from_matrix(m, "sxyz")}. */
    static double[] eulerFrom(double[][] m) {
        double cy = Math.sqrt(m[0][0] * m[0][0] + m[1][0] * m[1][0]);
        if (cy > EPS) {
            return new double[]{StrictMath.atan2(m[2][1], m[2][2]), StrictMath.atan2(-m[2][0], cy), StrictMath.atan2(m[1][0], m[0][0])};
        }
        return new double[]{StrictMath.atan2(-m[1][2], m[1][1]), StrictMath.atan2(-m[2][0], cy), 0.0};
    }

    /** {@code trimesh.transformations.rotation_matrix(angle, direction)} about the origin. */
    static double[][] rotation(double angle, double[] direction) {
        double sina = StrictMath.sin(angle);
        double cosa = StrictMath.cos(angle);
        double len = Math.sqrt(dot(direction, direction));
        double[] d = {direction[0] / len, direction[1] / len, direction[2] / len};
        double[][] m = eye();
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                m[i][j] = (i == j ? cosa : 0.0) + d[i] * d[j] * (1.0 - cosa);
            }
        }
        double[] s = {d[0] * sina, d[1] * sina, d[2] * sina};
        m[0][1] += -s[2];
        m[0][2] += s[1];
        m[1][0] += s[2];
        m[1][2] += -s[0];
        m[2][0] += -s[1];
        m[2][1] += s[0];
        m[0][0] += 0.0;
        m[1][1] += 0.0;
        m[2][2] += 0.0;
        return m;
    }

    /** {@code np.linalg.inv} of a 4x4: LU with partial pivoting (LAPACK's getrf), then solve for the identity. */
    static double[][] inv(double[][] a) {
        int n = 4;
        double[][] lu = new double[n][n];
        for (int i = 0; i < n; i++) {
            lu[i] = a[i].clone();
        }
        int[] piv = new int[n];
        for (int i = 0; i < n; i++) {
            piv[i] = i;
        }
        for (int k = 0; k < n; k++) {
            int p = k;
            for (int i = k + 1; i < n; i++) {
                if (Math.abs(lu[i][k]) > Math.abs(lu[p][k])) {
                    p = i;
                }
            }
            if (lu[p][k] == 0) {
                throw new ArithmeticException("Singular matrix");
            }
            if (p != k) {
                double[] t = lu[p];
                lu[p] = lu[k];
                lu[k] = t;
                int ti = piv[p];
                piv[p] = piv[k];
                piv[k] = ti;
            }
            for (int i = k + 1; i < n; i++) {
                lu[i][k] /= lu[k][k];
                for (int j = k + 1; j < n; j++) {
                    lu[i][j] -= lu[i][k] * lu[k][j];
                }
            }
        }
        double[][] x = new double[n][n];
        for (int col = 0; col < n; col++) {
            double[] b = new double[n];
            for (int i = 0; i < n; i++) {
                b[i] = piv[i] == col ? 1.0 : 0.0;
            }
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < i; j++) {
                    b[i] -= lu[i][j] * b[j];
                }
            }
            for (int i = n - 1; i >= 0; i--) {
                for (int j = i + 1; j < n; j++) {
                    b[i] -= lu[i][j] * b[j];
                }
                b[i] /= lu[i][i];
            }
            for (int i = 0; i < n; i++) {
                x[i][col] = b[i];
            }
        }
        return x;
    }

    // ------------------------------------------------------------------ sculpt boxes (armrest22's convention)

    static double[] vec(JsonElement e) {
        JsonArray a = e.getAsJsonArray();
        double[] v = new double[a.size()];
        for (int i = 0; i < v.length; i++) {
            v[i] = a.get(i).getAsDouble();
        }
        return v;
    }

    /** {@code p.get(key) or [0, 0, 0]}: a missing, null or empty list is zeros. */
    static double[] vecOrZero(JsonObject p, String key) {
        JsonElement e = p.get(key);
        if (e == null || e.isJsonNull() || (e.isJsonArray() && e.getAsJsonArray().isEmpty())) {
            return new double[3];
        }
        return vec(e);
    }

    static String name(JsonObject p) {
        return p.get("name").getAsString();
    }

    /** {@code p.get("parent")}, or null. */
    static String parent(JsonObject p) {
        JsonElement e = p.get("parent");
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }

    /** {@code armrest22.local}: T(pivot) . euler(rotation, sxyz) . T(-pivot). */
    static double[][] local(JsonObject p) {
        double[] piv = vecOrZero(p, "pivot");
        double[] r = vecOrZero(p, "rotation");
        double[][] m = mul(translation(piv[0], piv[1], piv[2]),
                euler(Math.toRadians(r[0]), Math.toRadians(r[1]), Math.toRadians(r[2])));
        return mul(m, translation(-piv[0], -piv[1], -piv[2]));
    }

    /** {@code armrest22.worlds}: each box's world matrix, its parent chain followed at most 64 deep (as the Python's recursion). */
    static Map<String, double[][]> worlds(JsonArray parts) {
        Map<String, JsonObject> by = new LinkedHashMap<>();
        for (JsonElement e : parts) {
            JsonObject p = e.getAsJsonObject();
            by.put(name(p), p);
        }
        Map<String, double[][]> memo = new HashMap<>();
        Map<String, double[][]> out = new LinkedHashMap<>();
        for (String n : by.keySet()) {
            out.put(n, world(by, memo, n, 0));
        }
        return out;
    }

    private static double[][] world(Map<String, JsonObject> by, Map<String, double[][]> memo, String n, int depth) {
        double[][] m = memo.get(n);
        if (m == null) {
            JsonObject p = by.get(n);
            String par = parent(p);
            double[][] up = (par != null && by.containsKey(par) && depth < 64) ? world(by, memo, par, depth + 1) : eye();
            m = mul(up, local(p));
            memo.put(n, m);
        }
        return m;
    }

    /** {@code armrest22.corners}: the 8 corners, x outermost, then y, then z. */
    static double[][] corners(JsonObject p) {
        double[] a = vec(p.get("from"));
        double[] b = vec(p.get("to"));
        double[][] c = new double[8][];
        int k = 0;
        for (double x : new double[]{a[0], b[0]}) {
            for (double y : new double[]{a[1], b[1]}) {
                for (double z : new double[]{a[2], b[2]}) {
                    c[k++] = new double[]{x, y, z, 1.0};
                }
            }
        }
        return c;
    }

    /** {@code (M @ corners(p).T).T[:, :3]} (a matrix product). */
    static double[][] placed(double[][] m, JsonObject p) {
        double[][] c = corners(p);
        double[][] out = new double[8][];
        for (int i = 0; i < 8; i++) {
            double[] r = new double[3];
            for (int k = 0; k < 3; k++) {
                r[k] = Math.fma(m[k][2], c[i][2], m[k][0] * c[i][0]) + Math.fma(m[k][3], c[i][3], m[k][1] * c[i][1]);
            }
            out[i] = r;
        }
        return out;
    }

    /** min and max over rows: {lo[3], hi[3]}. */
    static double[][] extent(double[][] pts) {
        double[] lo = pts[0].clone();
        double[] hi = pts[0].clone();
        for (double[] q : pts) {
            for (int k = 0; k < 3; k++) {
                lo[k] = npMin(lo[k], q[k]);
                hi[k] = npMax(hi[k], q[k]);
            }
        }
        return new double[][]{lo, hi};
    }

    /** {@code np.minimum}/{@code .min()} order: the first of two equals is kept (so -0.0 and 0.0 keep their order). */
    static double npMin(double a, double b) {
        return b < a ? b : a;
    }

    static double npMax(double a, double b) {
        return b > a ? b : a;
    }
}
