package com.moddingfromamod.species.mesh;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

/**
 * The detailed creatures' triangles: the port of the prototype's {@code trimesh24.build(path, "V9", 1000)}.
 * The model is read, coloured, welded, smoothed and its flat regions snapped ({@link MeshModel}, {@link MeshPlanes});
 * small contrasting patches (eyes, buttons) are kept whole while the rest is cut to 2,500 triangles; the result is
 * split into k-means colour regions, and each region is cut on its own to its share of the budget with its outline
 * kept. Judged against the Python by tolerance.
 */
public final class MeshTriangles {

    private MeshTriangles() {
    }

    /** Triangles (each 3 corners of x, y, z) and a colour each (0..255, truncated as the prototype's uint8). */
    public record Result(double[][][] tris, int[][] cols, MeshPlanes.PlaneInfo planes, int featureFaces) {
    }

    static double[][][] triangles(double[] v, int[] f) {
        int n = f.length / 3;
        double[][][] t = new double[n][3][];
        for (int i = 0; i < n; i++) {
            for (int k = 0; k < 3; k++) {
                int a = f[i * 3 + k] * 3;
                t[i][k] = new double[]{v[a], v[a + 1], v[a + 2]};
            }
        }
        return t;
    }

    /** {@code fast_simplification} as the prototype calls it: nothing happens at or under the target (no float rounding). */
    static MeshSimplify.Mesh decimate(double[] v, int[] f, int target, boolean border) {
        if (f.length / 3 <= target) {
            return new MeshSimplify.Mesh(v, f);
        }
        return MeshSimplify.simplify(v, f, target, border);
    }

    /** trimesh's {@code remove_unreferenced_vertices}: the referenced vertices in their order, faces renumbered. */
    static MeshSimplify.Mesh compact(double[] v, int[] f) {
        int nv = v.length / 3;
        boolean[] used = new boolean[nv];
        for (int id : f) {
            used[id] = true;
        }
        int[] map = new int[nv];
        int k = 0;
        for (int i = 0; i < nv; i++) {
            map[i] = used[i] ? k++ : -1;
        }
        double[] nv2 = new double[k * 3];
        for (int i = 0; i < nv; i++) {
            if (used[i]) {
                System.arraycopy(v, i * 3, nv2, map[i] * 3, 3);
            }
        }
        int[] nf = new int[f.length];
        for (int i = 0; i < f.length; i++) {
            nf[i] = map[f[i]];
        }
        return new MeshSimplify.Mesh(nv2, nf);
    }

    public static Result v9(Path glb, int target) throws IOException {
        MeshModel.Mesh m = MeshModel.load(glb, 32);
        double[][] cols = MeshModel.faceColours(m);
        MeshModel.Mesh g = MeshModel.joined(m);
        MeshModel.smooth(g, 0.5, 0.53, 12);
        MeshPlanes.PlaneInfo info = MeshPlanes.snapPlanes(g, cols, 15.0);
        boolean[] feat = MeshPlanes.features(g, cols);
        int nf = g.faceCount();
        int nFeat = 0;
        for (boolean b : feat) {
            nFeat += b ? 1 : 0;
        }
        int[] bodyF = new int[(nf - nFeat) * 3];
        int[] featF = new int[nFeat * 3];
        for (int i = 0, b = 0, q = 0; i < nf; i++) {
            if (feat[i]) {
                System.arraycopy(g.f, i * 3, featF, q, 3);
                q += 3;
            } else {
                System.arraycopy(g.f, i * 3, bodyF, b, 3);
                b += 3;
            }
        }
        // the pre-cut reduces only the body: feature patches keep every triangle (their outlines are locked)
        MeshSimplify.Mesh body = decimate(g.v, bodyF, 2500, true);
        int nbv = body.vertices().length / 3;
        MeshModel.Mesh g2 = new MeshModel.Mesh();
        g2.v = new double[body.vertices().length + g.v.length];
        System.arraycopy(body.vertices(), 0, g2.v, 0, body.vertices().length);
        System.arraycopy(g.v, 0, g2.v, body.vertices().length, g.v.length);
        g2.f = new int[body.faces().length + featF.length];
        System.arraycopy(body.faces(), 0, g2.f, 0, body.faces().length);
        for (int i = 0; i < featF.length; i++) {
            g2.f[body.faces().length + i] = featF[i] + nbv;
        }
        MeshModel.merge(g2, false);
        int nb = body.faces().length / 3;
        int n2 = g2.faceCount();
        double[][] c2 = MeshPlanes.nearestColour(g, cols, triangles(g2.v, g2.f));
        MeshPlanes.Regions reg = MeshPlanes.paletteRegions(g2, c2, 28);
        MeshPlanes.Faces F2 = new MeshPlanes.Faces(g2);
        double tot = NumpyRandom.sum(F2.area);
        List<double[][]> outT = new ArrayList<>();
        List<int[]> outC = new ArrayList<>();
        TreeSet<Integer> labels = new TreeSet<>();
        for (int l : reg.labels()) {
            labels.add(l);
        }
        for (int kk : labels) {
            int[] fi = java.util.stream.IntStream.range(0, n2).filter(i -> reg.labels()[i] == kk).toArray();
            int[] sf = new int[fi.length * 3];
            double[] ar = new double[fi.length];
            int featCount = 0;
            for (int j = 0; j < fi.length; j++) {
                System.arraycopy(g2.f, fi[j] * 3, sf, j * 3, 3);
                ar[j] = F2.area[fi[j]];
                featCount += fi[j] >= nb ? 1 : 0;
            }
            MeshSimplify.Mesh sub = compact(g2.v, sf);
            boolean featy = (double) featCount / fi.length > 0.5;
            int floor = featy ? 48 : 24;
            int budget = Math.max(floor, (int) (target * NumpyRandom.sum(ar) / tot));
            MeshSimplify.Mesh cut = decimate(sub.vertices(), sub.faces(), budget, true);
            double[][][] t = triangles(cut.vertices(), cut.faces());
            outT.addAll(Arrays.asList(t));
            if (featy) {
                for (double[] c : MeshPlanes.nearestColour(g, cols, t)) {
                    outC.add(new int[]{(int) c[0], (int) c[1], (int) c[2]});
                }
            } else {
                double[] p = reg.palette()[kk];
                int[] c = {(int) p[0], (int) p[1], (int) p[2]};
                for (int j = 0; j < t.length; j++) {
                    outC.add(c);
                }
            }
        }
        return new Result(outT.toArray(new double[0][][]), outC.toArray(new int[0][]), info, nFeat);
    }
}
