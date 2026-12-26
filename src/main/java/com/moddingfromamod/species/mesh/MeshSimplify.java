package com.moddingfromamod.species.mesh;

import java.util.Arrays;

/**
 * Quadric edge-collapse mesh simplification: a Java port of Sven Forstmann's Fast-Quadric-Mesh-Simplification
 * ({@code Simplify.h}, MIT; as wrapped by the {@code fast_simplification} Python package the prototype job uses), for
 * the detailed creatures' triangles step. Only {@code simplify_mesh} (no UVs, no lossless mode, aggressiveness
 * 7). The arithmetic follows the C++ expression for expression so the result matches it up to the C++ compiler's
 * floating-point contraction.
 *
 * <p>Ported from Simplify.h, Copyright (c) 2014 Sven Forstmann (https://github.com/sp4cerat/Fast-Quadric-Mesh-Simplification),
 * under the MIT licence (row in THIRD_PARTY.md):
 *
 * <p>Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated
 * documentation files (the "Software"), to deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit
 * persons to whom the Software is furnished to do so, subject to the following conditions:
 *
 * <p>The above copyright notice and this permission notice shall be included in all copies or substantial portions of
 * the Software.
 *
 * <p>THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE
 * WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR
 * OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
public final class MeshSimplify {

    // triangles (structure of arrays): vertex ids, edge errors (err[3] = their minimum), flags, unit normal
    private int[] tv;
    private double[] terr;
    private boolean[] tdel;
    private boolean[] tdirty;
    private double[] tn;
    private int nt;
    // vertices: position, refs window, quadric (10), border flag
    private double[] vp;
    private int[] vtstart;
    private int[] vtcount;
    private double[] vq;
    private boolean[] vborder;
    private int nv;
    // refs: (triangle, corner)
    private int[] rtid = new int[16];
    private int[] rtv = new int[16];
    private int nr;

    /** The result: positions (x, y, z per vertex) and triangles (3 vertex ids each). */
    public record Mesh(double[] vertices, int[] faces) {
        public int faceCount() {
            return faces.length / 3;
        }
    }

    private MeshSimplify(double[] verts, int[] faces) {
        nv = verts.length / 3;
        vp = verts.clone();
        vtstart = new int[nv];
        vtcount = new int[nv];
        vq = new double[nv * 10];
        vborder = new boolean[nv];
        nt = faces.length / 3;
        tv = faces.clone();
        terr = new double[nt * 4];
        tdel = new boolean[nt];
        tdirty = new boolean[nt];
        tn = new double[nt * 3];
    }

    /**
     * Simplify to at most {@code target} triangles (as {@code fast_simplification.simplify(v.astype(float32), f,
     * target_count=target, preserve_border=border)}: the positions are first rounded to float, as the prototype passes
     * them).
     */
    public static Mesh simplify(double[] verts, int[] faces, int target, boolean preserveBorder) {
        double[] v = verts.clone();
        for (int i = 0; i < v.length; i++) {
            v[i] = (float) v[i];
        }
        MeshSimplify s = new MeshSimplify(v, faces);
        s.run(target, 7.0, preserveBorder);
        return s.result();
    }

    private Mesh result() {
        return new Mesh(Arrays.copyOf(vp, nv * 3), Arrays.copyOf(tv, nt * 3));
    }

    private void pushRef(int tid, int tvertex) {
        if (nr == rtid.length) {
            rtid = Arrays.copyOf(rtid, nr * 2);
            rtv = Arrays.copyOf(rtv, nr * 2);
        }
        rtid[nr] = tid;
        rtv[nr] = tvertex;
        nr++;
    }

    private void run(int targetCount, double agg, boolean preserveBorder) {
        Arrays.fill(tdel, false);
        int deletedTriangles = 0;
        int[] deleted0 = new int[0];
        int[] deleted1 = new int[0];
        int triangleCount = nt;
        double[] p = new double[3];
        for (int iteration = 0; iteration < 100; iteration++) {
            if (triangleCount - deletedTriangles <= targetCount) {
                break;
            }
            if (iteration % 5 == 0) {
                updateMesh(iteration);
            }
            Arrays.fill(tdirty, 0, nt, false);
            double threshold = 0.000000001 * Math.pow((double) (iteration + 3), agg);
            for (int i = 0; i < nt; i++) {
                if (terr[i * 4 + 3] > threshold || tdel[i] || tdirty[i]) {
                    continue;
                }
                for (int j = 0; j < 3; j++) {
                    if (!(terr[i * 4 + j] < threshold)) {
                        continue;
                    }
                    int i0 = tv[i * 3 + j];
                    int i1 = tv[i * 3 + (j + 1) % 3];
                    if (preserveBorder) {
                        if (vborder[i0] || vborder[i1]) {
                            continue;
                        }
                    } else if (vborder[i0] != vborder[i1]) {
                        continue;
                    }
                    calculateError(i0, i1, p);
                    deleted0 = resize(deleted0, vtcount[i0]);
                    deleted1 = resize(deleted1, vtcount[i1]);
                    if (flipped(p, i0, i1, deleted0)) {
                        continue;
                    }
                    if (flipped(p, i1, i0, deleted1)) {
                        continue;
                    }
                    vp[i0 * 3] = p[0];
                    vp[i0 * 3 + 1] = p[1];
                    vp[i0 * 3 + 2] = p[2];
                    for (int k = 0; k < 10; k++) {
                        vq[i0 * 10 + k] = vq[i1 * 10 + k] + vq[i0 * 10 + k];
                    }
                    int tstart = nr;
                    deletedTriangles = updateTriangles(i0, i0, deleted0, deletedTriangles);
                    deletedTriangles = updateTriangles(i0, i1, deleted1, deletedTriangles);
                    int tcount = nr - tstart;
                    if (tcount <= vtcount[i0]) {
                        if (tcount > 0) {
                            System.arraycopy(rtid, tstart, rtid, vtstart[i0], tcount);
                            System.arraycopy(rtv, tstart, rtv, vtstart[i0], tcount);
                        }
                    } else {
                        vtstart[i0] = tstart;
                    }
                    vtcount[i0] = tcount;
                    break;
                }
                if (triangleCount - deletedTriangles <= targetCount) {
                    break;
                }
            }
        }
        compactMesh();
    }

    /** std::vector::resize: keeps what was there, zero-fills new slots. */
    private static int[] resize(int[] a, int n) {
        return a.length == n ? a : Arrays.copyOf(a, n);
    }

    private static void normalize(double[] v) {
        double square = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        v[0] /= square;
        v[1] /= square;
        v[2] /= square;
    }

    private boolean flipped(double[] p, int i0, int i1, int[] deleted) {
        for (int k = 0; k < vtcount[i0]; k++) {
            int t = rtid[vtstart[i0] + k];
            if (tdel[t]) {
                continue;
            }
            int s = rtv[vtstart[i0] + k];
            int id1 = tv[t * 3 + (s + 1) % 3];
            int id2 = tv[t * 3 + (s + 2) % 3];
            if (id1 == i1 || id2 == i1) {
                deleted[k] = 1;
                continue;
            }
            double[] d1 = {vp[id1 * 3] - p[0], vp[id1 * 3 + 1] - p[1], vp[id1 * 3 + 2] - p[2]};
            normalize(d1);
            double[] d2 = {vp[id2 * 3] - p[0], vp[id2 * 3 + 1] - p[1], vp[id2 * 3 + 2] - p[2]};
            normalize(d2);
            if (Math.abs(d2[0] * d1[0] + d2[1] * d1[1] + d2[2] * d1[2]) > 0.999) {
                return true;
            }
            double[] n = {d1[1] * d2[2] - d1[2] * d2[1], d1[2] * d2[0] - d1[0] * d2[2], d1[0] * d2[1] - d1[1] * d2[0]};
            normalize(n);
            deleted[k] = 0;
            if (tn[t * 3] * n[0] + tn[t * 3 + 1] * n[1] + tn[t * 3 + 2] * n[2] < 0.2) {
                return true;
            }
        }
        return false;
    }

    private int updateTriangles(int i0, int v, int[] deleted, int deletedTriangles) {
        double[] p = new double[3];
        for (int k = 0; k < vtcount[v]; k++) {
            int rid = vtstart[v] + k;
            int t = rtid[rid];
            int corner = rtv[rid];
            if (tdel[t]) {
                continue;
            }
            if (deleted[k] != 0) {
                tdel[t] = true;
                deletedTriangles++;
                continue;
            }
            tv[t * 3 + corner] = i0;
            tdirty[t] = true;
            terr[t * 4] = calculateError(tv[t * 3], tv[t * 3 + 1], p);
            terr[t * 4 + 1] = calculateError(tv[t * 3 + 1], tv[t * 3 + 2], p);
            terr[t * 4 + 2] = calculateError(tv[t * 3 + 2], tv[t * 3], p);
            terr[t * 4 + 3] = Math.min(terr[t * 4], Math.min(terr[t * 4 + 1], terr[t * 4 + 2]));
            pushRef(t, corner);
        }
        return deletedTriangles;
    }

    private void updateMesh(int iteration) {
        if (iteration > 0) {                                    // compact the triangles
            int dst = 0;
            for (int i = 0; i < nt; i++) {
                if (!tdel[i]) {
                    copyTriangle(i, dst++);
                }
            }
            nt = dst;
        }
        if (iteration == 0) {
            Arrays.fill(vq, 0.0);
            Arrays.fill(vborder, false);
            for (int i = 0; i < nt; i++) {
                int a = tv[i * 3];
                int b = tv[i * 3 + 1];
                int c = tv[i * 3 + 2];
                double[] e1 = {vp[b * 3] - vp[a * 3], vp[b * 3 + 1] - vp[a * 3 + 1], vp[b * 3 + 2] - vp[a * 3 + 2]};
                double[] e2 = {vp[c * 3] - vp[a * 3], vp[c * 3 + 1] - vp[a * 3 + 1], vp[c * 3 + 2] - vp[a * 3 + 2]};
                double[] n = {e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0]};
                normalize(n);
                tn[i * 3] = n[0];
                tn[i * 3 + 1] = n[1];
                tn[i * 3 + 2] = n[2];
                double d = -(vp[a * 3] * n[0] + vp[a * 3 + 1] * n[1] + vp[a * 3 + 2] * n[2]);
                double[] plane = {n[0] * n[0], n[0] * n[1], n[0] * n[2], n[0] * d, n[1] * n[1], n[1] * n[2], n[1] * d,
                        n[2] * n[2], n[2] * d, d * d};
                for (int j = 0; j < 3; j++) {
                    int v = tv[i * 3 + j];
                    for (int k = 0; k < 10; k++) {
                        vq[v * 10 + k] = vq[v * 10 + k] + plane[k];
                    }
                }
            }
            double[] p = new double[3];
            for (int i = 0; i < nt; i++) {
                for (int j = 0; j < 3; j++) {
                    terr[i * 4 + j] = calculateError(tv[i * 3 + j], tv[i * 3 + (j + 1) % 3], p);
                }
                terr[i * 4 + 3] = Math.min(terr[i * 4], Math.min(terr[i * 4 + 1], terr[i * 4 + 2]));
            }
        }
        Arrays.fill(vtstart, 0, nv, 0);
        Arrays.fill(vtcount, 0, nv, 0);
        for (int i = 0; i < nt; i++) {
            for (int j = 0; j < 3; j++) {
                vtcount[tv[i * 3 + j]]++;
            }
        }
        int tstart = 0;
        for (int i = 0; i < nv; i++) {
            vtstart[i] = tstart;
            tstart += vtcount[i];
            vtcount[i] = 0;
        }
        int need = nt * 3;
        if (rtid.length < need) {
            rtid = Arrays.copyOf(rtid, need);
            rtv = Arrays.copyOf(rtv, need);
        }
        if (need > nr) {                                         // std::vector::resize zero-fills new slots
            Arrays.fill(rtid, nr, need, 0);
            Arrays.fill(rtv, nr, need, 0);
        }
        nr = need;
        for (int i = 0; i < nt; i++) {
            for (int j = 0; j < 3; j++) {
                int v = tv[i * 3 + j];
                rtid[vtstart[v] + vtcount[v]] = i;
                rtv[vtstart[v] + vtcount[v]] = j;
                vtcount[v]++;
            }
        }
        if (iteration == 0) {
            Arrays.fill(vborder, false);
            int[] vcount = new int[16];
            int[] vids = new int[16];
            for (int i = 0; i < nv; i++) {
                int n = 0;
                for (int j = 0; j < vtcount[i]; j++) {
                    int t = rtid[vtstart[i] + j];
                    for (int k = 0; k < 3; k++) {
                        int id = tv[t * 3 + k];
                        int ofs = 0;
                        while (ofs < n && vids[ofs] != id) {
                            ofs++;
                        }
                        if (ofs == n) {
                            if (n == vids.length) {
                                vids = Arrays.copyOf(vids, n * 2);
                                vcount = Arrays.copyOf(vcount, n * 2);
                            }
                            vcount[n] = 1;
                            vids[n] = id;
                            n++;
                        } else {
                            vcount[ofs]++;
                        }
                    }
                }
                for (int j = 0; j < n; j++) {
                    if (vcount[j] == 1) {
                        vborder[vids[j]] = true;
                    }
                }
            }
        }
    }

    private void copyTriangle(int from, int to) {
        if (from == to) {
            return;
        }
        System.arraycopy(tv, from * 3, tv, to * 3, 3);
        System.arraycopy(terr, from * 4, terr, to * 4, 4);
        System.arraycopy(tn, from * 3, tn, to * 3, 3);
        tdel[to] = tdel[from];
        tdirty[to] = tdirty[from];
    }

    private void compactMesh() {
        Arrays.fill(vtcount, 0, nv, 0);
        int dst = 0;
        for (int i = 0; i < nt; i++) {
            if (!tdel[i]) {
                copyTriangle(i, dst++);
                for (int j = 0; j < 3; j++) {
                    vtcount[tv[(dst - 1) * 3 + j]] = 1;
                }
            }
        }
        nt = dst;
        dst = 0;
        for (int i = 0; i < nv; i++) {
            if (vtcount[i] != 0) {
                vtstart[i] = dst;
                vp[dst * 3] = vp[i * 3];
                vp[dst * 3 + 1] = vp[i * 3 + 1];
                vp[dst * 3 + 2] = vp[i * 3 + 2];
                dst++;
            }
        }
        for (int i = 0; i < nt * 3; i++) {
            tv[i] = vtstart[tv[i]];
        }
        nv = dst;
    }

    private static double det(double[] m, int a11, int a12, int a13, int a21, int a22, int a23, int a31, int a32, int a33) {
        return m[a11] * m[a22] * m[a33] + m[a13] * m[a21] * m[a32] + m[a12] * m[a23] * m[a31]
                - m[a13] * m[a22] * m[a31] - m[a11] * m[a23] * m[a32] - m[a12] * m[a21] * m[a33];
    }

    private final double[] qsum = new double[10];

    private double calculateError(int v1, int v2, double[] p) {
        for (int k = 0; k < 10; k++) {
            qsum[k] = vq[v1 * 10 + k] + vq[v2 * 10 + k];
        }
        double[] q = qsum;
        boolean border = vborder[v1] & vborder[v2];
        double error;
        double det = det(q, 0, 1, 2, 1, 4, 5, 2, 5, 7);
        if (det != 0 && !border) {
            p[0] = -1 / det * (det(q, 1, 2, 3, 4, 5, 6, 5, 7, 8));
            p[1] = 1 / det * (det(q, 0, 2, 3, 1, 5, 6, 2, 7, 8));
            p[2] = -1 / det * (det(q, 0, 1, 3, 1, 4, 6, 2, 5, 8));
            error = qError(q, p[0], p[1], p[2]);
        } else {
            double p1x = vp[v1 * 3], p1y = vp[v1 * 3 + 1], p1z = vp[v1 * 3 + 2];
            double p2x = vp[v2 * 3], p2y = vp[v2 * 3 + 1], p2z = vp[v2 * 3 + 2];
            double p3x = (p1x + p2x) / 2, p3y = (p1y + p2y) / 2, p3z = (p1z + p2z) / 2;
            double e1 = qError(q, p1x, p1y, p1z);
            double e2 = qError(q, p2x, p2y, p2z);
            double e3 = qError(q, p3x, p3y, p3z);
            error = Math.min(e1, Math.min(e2, e3));
            if (e1 == error) {
                p[0] = p1x;
                p[1] = p1y;
                p[2] = p1z;
            }
            if (e2 == error) {
                p[0] = p2x;
                p[1] = p2y;
                p[2] = p2z;
            }
            if (e3 == error) {
                p[0] = p3x;
                p[1] = p3y;
                p[2] = p3z;
            }
        }
        return error;
    }

    private static double qError(double[] q, double x, double y, double z) {
        return q[0] * x * x + 2 * q[1] * x * y + 2 * q[2] * x * z + 2 * q[3] * x + q[4] * y * y
                + 2 * q[5] * y * z + 2 * q[6] * y + q[7] * z * z + 2 * q[8] * z + q[9];
    }
}
