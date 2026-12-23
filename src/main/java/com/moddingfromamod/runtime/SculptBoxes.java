package com.moddingfromamod.runtime;

/**
 * <b>Oriented boxes given as their eight corners</b>: inside, nearest point, distance, how much of one lies in
 * another. Corner {@code i} takes {@code to} on axis {@code k} when bit {@code k} of {@code i} is set, as
 * {@code RigLocomotion.corners} and {@link SculptLimbAdoption#restCorners} give them, so a tilted box is the
 * oriented box it is. Shared by the load-time passes here and the rig's joints ({@code vanilla/RigJoint}). Pure.
 */
public final class SculptBoxes {

    private SculptBoxes() {
    }

    /** Is {@code p} inside the box, or within {@code tol} units of it along each of its own axes? */
    public static boolean inside(float[] p, float[][] box, float tol) {
        for (int k = 0; k < 3; k++) {
            float[] e = edge(box, k);
            float len = length(e);
            if (len < 1e-6f) {
                continue;   // a flat box: inside along this axis when on its plane
            }
            float u = dot(sub(p, box[0]), e) / len;
            if (u < -tol || u > len + tol) {
                return false;
            }
        }
        return true;
    }

    /** The nearest point of the box to {@code p}. */
    public static float[] closest(float[][] box, float[] p) {
        float[] out = box[0].clone();
        for (int k = 0; k < 3; k++) {
            float[] e = edge(box, k);
            float len2 = dot(e, e);
            if (len2 < 1e-12f) {
                continue;
            }
            float u = Math.max(0f, Math.min(1f, dot(sub(p, box[0]), e) / len2));
            for (int i = 0; i < 3; i++) {
                out[i] += u * e[i];
            }
        }
        return out;
    }

    /**
     * The distance between two boxes, 0 when they overlap or touch. Alternating projection between two convex
     * sets: each step can only bring the pair closer, and it settles on the nearest pair.
     */
    public static float distance(float[][] a, float[][] b) {
        if (a == null || b == null) {
            return Float.MAX_VALUE;
        }
        float[] p = closest(a, centre(b));
        float last = Float.MAX_VALUE;
        for (int i = 0; i < 64; i++) {
            float[] q = closest(b, p);
            p = closest(a, q);
            float d = length(sub(p, q));
            if (d < 1e-4f) {
                return 0f;
            }
            if (last - d < 1e-5f) {
                return d;
            }
            last = d;
        }
        return last;
    }

    /** The middle of the box. */
    public static float[] centre(float[][] box) {
        float[] c = new float[3];
        for (float[] v : box) {
            for (int k = 0; k < 3; k++) {
                c[k] += v[k] / 8f;
            }
        }
        return c;
    }

    /** The share (0..1) of {@code box}'s volume that lies inside {@code other}, sampled on a 6×6×6 grid. */
    public static float shareInside(float[][] box, float[][] other) {
        final int n = 6;
        int in = 0;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                for (int k = 0; k < n; k++) {
                    float[] p = at(box, (i + 0.5f) / n, (j + 0.5f) / n, (k + 0.5f) / n);
                    if (inside(p, other, 1e-3f)) {
                        in++;
                    }
                }
            }
        }
        return in / (float) (n * n * n);
    }

    /**
     * The share (0..1) of {@code box}'s volume within {@code reach} units of {@code other} (inside it counts), on a
     * 6×6×6 grid: how much of a band round an arm lies on the arm, though the band is a little wider than it.
     */
    public static float shareNear(float[][] box, float[][] other, float reach) {
        final int n = 6;
        int near = 0;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                for (int k = 0; k < n; k++) {
                    float[] p = at(box, (i + 0.5f) / n, (j + 0.5f) / n, (k + 0.5f) / n);
                    if (length(sub(p, closest(other, p))) <= reach) {
                        near++;
                    }
                }
            }
        }
        return near / (float) (n * n * n);
    }

    /** The point at fractions {@code (u, v, w)} along the box's three edges from corner 0. */
    public static float[] at(float[][] box, float u, float v, float w) {
        float[] p = box[0].clone();
        float[] t = {u, v, w};
        for (int ax = 0; ax < 3; ax++) {
            float[] e = edge(box, ax);
            for (int c = 0; c < 3; c++) {
                p[c] += t[ax] * e[c];
            }
        }
        return p;
    }

    /** The volume of the box. */
    public static float volume(float[][] box) {
        float[] a = edge(box, 0);
        float[] b = edge(box, 1);
        float[] c = edge(box, 2);
        return Math.abs(a[0] * (b[1] * c[2] - b[2] * c[1]) - a[1] * (b[0] * c[2] - b[2] * c[0])
                + a[2] * (b[0] * c[1] - b[1] * c[0]));
    }

    /** Edge {@code k} of the box: from corner 0 to the corner that differs only on axis {@code k}. */
    public static float[] edge(float[][] box, int k) {
        return sub(box[1 << k], box[0]);
    }

    static float[] sub(float[] a, float[] b) {
        return new float[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    static float dot(float[] a, float[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    public static float length(float[] a) {
        return (float) Math.sqrt(dot(a, a));
    }
}
