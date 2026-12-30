package com.moddingfromamod.species.mesh;

import java.io.IOException;
import java.nio.file.Path;

/**
 * The detailed creatures' triangles. The model is read, coloured, welded, smoothed and its flat regions snapped
 * ({@link MeshModel}, {@link MeshPlanes}); small contrasting patches (eyes, buttons) are kept whole, the body is cut
 * once to {@link #BODY} triangles with its outline kept, and every triangle is coloured from the nearest original
 * surface. It began as a port of the Python prototype's V9 and no longer matches it: the prototype split the body into
 * colour regions and cut each one on its own.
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

    /** The body's share of triangles: feature patches (eyes, buttons, quills) are kept whole ON TOP of it. Below about
     *  2,000 a thin limb is cut to a sliver; see docs/MESH_CREATURES.md, "How the triangles are cut". */
    static final int BODY = 2200;

    /**
     * Shape first, colour after: the whole body is cut once to {@link #BODY} triangles with its outline kept (so the
     * mesh stays closed against the kept-whole feature patches), the features are put back, and every triangle takes
     * the colour of the nearest original surface. (Until 2026-12 the body was split into k-means colour regions, each
     * cut on its own to a share by surface area with its outline locked: a small rounded patch such as a hair tuft got
     * the 24-triangle floor and came out a cone, and a speckled hide spent its budget tracing colour outlines.)
     * {@code target} is unused and kept for callers; the count is BODY plus the feature faces.
     */
    public static Result v9(Path glb, int target) throws IOException {
        return cut(glb, BODY);
    }

    /** {@link #v9} with the body's share given: the seam a test uses to cut a fixture smaller than {@link #BODY}. */
    static Result cut(Path glb, int bodyShare) throws IOException {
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
        // the one cut: only the body; feature patches keep every triangle and the body's outline against them is kept
        MeshSimplify.Mesh body = decimate(g.v, bodyF, bodyShare, true);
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
        double[][][] t = triangles(g2.v, g2.f);
        double[][] c = MeshPlanes.nearestColour(g, cols, t);
        int[][] out = new int[t.length][];
        for (int i = 0; i < t.length; i++) {
            out[i] = new int[]{(int) c[i][0], (int) c[i][1], (int) c[i][2]};
        }
        return new Result(t, out, info, nFeat);
    }
}
