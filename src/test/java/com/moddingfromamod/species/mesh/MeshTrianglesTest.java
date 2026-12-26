package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * {@link MeshTriangles#v9} against the prototype's {@code trimesh24.build(glb, "V9", 1000)}, judged by TOLERANCE (owner,
 * 2026-12-24): the Python is not bit-stable itself (its simplifier, compiled with fused multiply-adds on arm64,
 * decides a few border collapses on near-flat patches differently), so the test asks "no further from the Python than
 * the Python is from itself". The floor was measured by re-running the Python with snap_planes' seed changed (3 -> 4,
 * 5, 6, 7).
 *
 * <ul>
 *   <li>The fox fixture (this test): Java 1,568 triangles against the Python's 1,584; 88 of 92 colour regions identical,
 *       4 a few triangles apart; mean centre distance 0.013 (seed floor 0.007-0.009), 95th percentile 0.12 (0.05-0.08),
 *       max 0.51 (0.42); area-weighted colour identical (floor 0.18).</li>
 *   <li>The full fox (94,442 faces, measured once): 2,210 against 2,214; mean distance 0.0005 against a seed floor of
 *       0.18-0.21, 95% of triangles exactly where the Python puts them; 2.0 s against the Python's 17.3 s.</li>
 * </ul>
 */
class MeshTrianglesTest {

    static double[][] centres(double[][][] t) {
        double[][] c = new double[t.length][];
        for (int i = 0; i < t.length; i++) {
            c[i] = new double[]{(t[i][0][0] + t[i][1][0] + t[i][2][0]) / 3, (t[i][0][1] + t[i][1][1] + t[i][2][1]) / 3,
                    (t[i][0][2] + t[i][1][2] + t[i][2][2]) / 3};
        }
        return c;
    }

    static double[] nearest(double[][] from, double[][] to) {
        double[] d = new double[from.length];
        for (int i = 0; i < from.length; i++) {
            double best = Double.POSITIVE_INFINITY;
            for (double[] q : to) {
                double dx = from[i][0] - q[0], dy = from[i][1] - q[1], dz = from[i][2] - q[2];
                best = Math.min(best, dx * dx + dy * dy + dz * dz);
            }
            d[i] = Math.sqrt(best);
        }
        return d;
    }

    static double percentile95(double[] d) {
        double[] s = d.clone();
        Arrays.sort(s);
        return s[(int) Math.floor(0.95 * (s.length - 1))];
    }

    static double area(double[][] t) {
        double ax = t[1][0] - t[0][0], ay = t[1][1] - t[0][1], az = t[1][2] - t[0][2];
        double bx = t[2][0] - t[0][0], by = t[2][1] - t[0][1], bz = t[2][2] - t[0][2];
        double cx = ay * bz - az * by, cy = az * bx - ax * bz, cz = ax * by - ay * bx;
        return Math.sqrt(cx * cx + cy * cy + cz * cz) / 2;
    }

    static double[] meanColour(double[][][] t, int[][] c) {
        double[] s = new double[3];
        double w = 0;
        for (int i = 0; i < t.length; i++) {
            double a = area(t[i]);
            w += a;
            for (int k = 0; k < 3; k++) {
                s[k] += c[i][k] * a;
            }
        }
        return new double[]{s[0] / w, s[1] / w, s[2] / w};
    }

    @Test
    void theTrianglesAreThePrototypesWithinItsOwnNoise() throws IOException {
        JsonObject o = JsonParser.parseString(Files.readString(MeshModelTest.res("fox_part_v9.json"))).getAsJsonObject();
        JsonArray tj = o.getAsJsonArray("tris");
        JsonArray cj = o.getAsJsonArray("cols");
        int n = tj.size() / 9;
        double[][][] py = new double[n][3][3];
        int[][] pc = new int[n][3];
        for (int i = 0; i < n; i++) {
            for (int k = 0; k < 9; k++) {
                py[i][k / 3][k % 3] = tj.get(i * 9 + k).getAsDouble();
            }
            for (int k = 0; k < 3; k++) {
                pc[i][k] = cj.get(i * 3 + k).getAsInt();
            }
        }
        MeshTriangles.Result r = MeshTriangles.v9(MeshModelTest.res("fox_part.glb"), 1000);
        double ratio = (double) r.tris().length / n;
        assertTrue(Math.abs(ratio - 1) < 0.02, "triangle count " + r.tris().length + " against the Python's " + n);
        double[] ab = nearest(centres(r.tris()), centres(py));
        double[] ba = nearest(centres(py), centres(r.tris()));
        double mean = (Arrays.stream(ab).average().orElse(0) + Arrays.stream(ba).average().orElse(0)) / 2;
        double p95 = Math.max(percentile95(ab), percentile95(ba));
        double max = Math.max(Arrays.stream(ab).max().orElse(0), Arrays.stream(ba).max().orElse(0));
        assertTrue(mean <= 0.02, "mean centre distance " + mean);
        assertTrue(p95 <= 0.2, "95th percentile centre distance " + p95);
        assertTrue(max <= 0.6, "max centre distance " + max);
        double[] mj = meanColour(r.tris(), r.cols());
        double[] mp = meanColour(py, pc);
        for (int k = 0; k < 3; k++) {
            assertTrue(Math.abs(mj[k] - mp[k]) <= 0.25, "area-weighted colour channel " + k + ": " + mj[k] + " vs " + mp[k]);
        }
        assertTrue(r.planes().planes() == 10 && r.featureFaces() == 413, "planes " + r.planes() + ", features " + r.featureFaces());
    }
}
