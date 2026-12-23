package com.moddingfromamod.vanilla;

import java.util.ArrayList;
import java.util.List;

import com.moddingfromamod.runtime.SculptBoxes;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Where a limb meets what it hangs from, and a hinge that stays there.</b>
 *
 * <p>A limb turns about a hinge: a leg about its hip, a wing about its shoulder, a tail segment about the joint
 * before it, a head about its neck, an arm about its shoulder. The rig works each one out from the boxes
 * ({@link RigAnatomy}). Two boxes turned about a point that lies inside BOTH of them can never come apart: the
 * point stays where it was, and it is in each of them whatever the angle. A hinge outside the region where the
 * two boxes overlap has no such promise, and the joint opens with the angle: a leg read as sprawled because its
 * shoe sticks out sideways, hinged half way down, swung its top 3.7 px out of the body as it sat down; a head
 * pivoted at its nose lifted 1.9 px off its body as it nodded off ({@code RigMotionSculptsTest}).
 *
 * <p>So a hinge that turning would open is moved into the CONTACT region, the part of the limb's box that lies
 * inside what it hangs from, to the point of that region nearest where the rig put it (an interior point when
 * the region has one, so it is inside both boxes by more than a hair). A hinge already in that region, or one
 * whose turn keeps the joint closed, is left exactly where it is, so a creature that moved whole before moves
 * exactly as before.
 *
 * <p>Boxes are the eight corners {@link RigLocomotion#corners} gives (corner {@code i} takes {@code to} on axis
 * {@code k} when bit {@code k} of {@code i} is set), so a tilted box is handled as the oriented box it is. Pure.
 */
public final class RigJoint {

    private RigJoint() {
    }

    /** How far (units) two boxes may be apart and still count as touching: the sculpt check's own hairline. */
    public static final float TOUCH = 1f;

    /** Inside a box by this much counts as inside: a hinge on the shared face of two flush boxes is in both. */
    static final float ON_FACE = 0.3f;

    /** The grid step (units) the contact region is sampled at. */
    static final float STEP = 0.5f;

    /** At most this many samples along one edge of a limb's box. */
    static final int MAX_SAMPLES = 32;

    /** Is {@code p} inside the box, or within {@code tol} units of it along each of its own axes? */
    public static boolean inside(float[] p, float[][] box, float tol) {
        return SculptBoxes.inside(p, box, tol);
    }

    /** The distance between two boxes, 0 when they overlap or touch ({@link SculptBoxes#distance}). */
    public static float distance(float[][] a, float[][] b) {
        return SculptBoxes.distance(a, b);
    }

    /**
     * The points of {@code limb} (sampled every {@link #STEP} units along its own axes) that lie inside
     * {@code anchor}: where the two meet. Empty when they only touch at a distance or do not meet.
     */
    public static List<float[]> contact(float[][] limb, float[][] anchor) {
        return grid(limb, anchor).kept;
    }

    /**
     * <b>{@code hinge}, moved into where {@code limb} meets {@code anchor} if it lies outside it</b>: the point of the
     * contact region nearest to it, an interior one when the region has any. The same array when the hinge is
     * already in both boxes, or when the boxes do not overlap (there is nowhere inside both to move it to).
     */
    public static float[] intoContact(float[] hinge, float[][] limb, float[][] anchor) {
        if (hinge == null || limb == null || anchor == null) {
            return hinge;
        }
        if (inside(hinge, limb, ON_FACE) && inside(hinge, anchor, ON_FACE)) {
            return hinge;
        }
        Grid g = grid(limb, anchor);
        if (g.kept.isEmpty()) {
            return between(hinge, limb, anchor);
        }
        List<float[]> from = g.interior.isEmpty() ? g.kept : g.interior;
        float[] best = null;
        float bestD = Float.MAX_VALUE;
        for (float[] s : from) {
            float d = length(sub(s, hinge));
            if (d < bestD) {
                bestD = d;
                best = s;
            }
        }
        return best.clone();
    }

    /**
     * For two boxes that touch without overlapping (up to {@link #TOUCH} apart): the middle of the nearest pair of
     * points, found from the hinge's side. Turned about it, neither box's nearest point moves, so the gap never grows
     * past what it was plus nothing. The same array when they are further apart.
     */
    static float[] between(float[] hinge, float[][] limb, float[][] anchor) {
        float[] a = SculptBoxes.closest(anchor, hinge);
        float[] l = SculptBoxes.closest(limb, a);
        for (int i = 0; i < 32; i++) {
            a = SculptBoxes.closest(anchor, l);
            l = SculptBoxes.closest(limb, a);
        }
        if (length(sub(a, l)) > TOUCH + 1e-3f) {
            return hinge;
        }
        return new float[]{(a[0] + l[0]) / 2f, (a[1] + l[1]) / 2f, (a[2] + l[2]) / 2f};
    }

    /**
     * Does turning {@code limb} about {@code hinge}, by up to {@code degrees[k]} about axis {@code k} (X, Y, Z: the
     * axes the rig really turns that limb about), take it more than {@link #TOUCH} from {@code anchor} and half a
     * unit further than it was? A hinge that keeps the joint closed through the whole range is left where it is.
     */
    public static boolean opens(float[] hinge, float[][] limb, float[][] anchor, float[] degrees) {
        float rest = distance(limb, anchor);
        for (int axis = 0; axis < 3; axis++) {
            float deg = degrees[axis];
            if (deg == 0f) {
                continue;
            }
            for (float d : new float[]{deg, -deg, deg / 2f, -deg / 2f}) {
                float[] e = new float[3];
                e[axis] = d;
                Quaternionf r = RigTransform.rotation(e);
                float[][] turned = new float[8][];
                for (int i = 0; i < 8; i++) {
                    Vector3f v = new Vector3f(limb[i][0], limb[i][1], limb[i][2])
                            .sub(hinge[0], hinge[1], hinge[2]).rotate(r).add(hinge[0], hinge[1], hinge[2]);
                    turned[i] = new float[]{v.x, v.y, v.z};
                }
                float gap = distance(turned, anchor);
                if (gap > TOUCH && gap - rest >= 0.5f) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The hinge a limb should turn about: {@code hinge} itself unless turning about it through {@code degrees}
     * (per axis, {@link #opens}) opens the joint, then the nearest point of where the two meet ({@link #intoContact}).
     */
    public static float[] keepClosed(float[] hinge, float[][] limb, float[][] anchor, float[] degrees) {
        if (hinge == null || limb == null || anchor == null || distance(limb, anchor) > TOUCH) {
            return hinge;
        }
        if (inside(hinge, limb, ON_FACE) && inside(hinge, anchor, ON_FACE)) {
            return hinge;
        }
        if (!opens(hinge, limb, anchor, degrees)) {
            return hinge;
        }
        return intoContact(hinge, limb, anchor);
    }

    // ===================== sampling =====================

    private record Grid(List<float[]> kept, List<float[]> interior) {
    }

    private static Grid grid(float[][] limb, float[][] anchor) {
        int[] n = new int[3];
        float[][] e = new float[3][];
        for (int k = 0; k < 3; k++) {
            e[k] = edge(limb, k);
            n[k] = Math.max(1, Math.min(MAX_SAMPLES, (int) Math.ceil(length(e[k]) / STEP)));
        }
        boolean[][][] in = new boolean[n[0] + 1][n[1] + 1][n[2] + 1];
        float[][][][] at = new float[n[0] + 1][n[1] + 1][n[2] + 1][];
        List<float[]> kept = new ArrayList<>();
        for (int i = 0; i <= n[0]; i++) {
            for (int j = 0; j <= n[1]; j++) {
                for (int k = 0; k <= n[2]; k++) {
                    float[] p = limb[0].clone();
                    float[] t = {i / (float) n[0], j / (float) n[1], k / (float) n[2]};
                    for (int ax = 0; ax < 3; ax++) {
                        for (int c = 0; c < 3; c++) {
                            p[c] += t[ax] * e[ax][c];
                        }
                    }
                    at[i][j][k] = p;
                    if (inside(p, anchor, 1e-3f)) {
                        in[i][j][k] = true;
                        kept.add(p);
                    }
                }
            }
        }
        List<float[]> interior = new ArrayList<>();
        for (int i = 1; i < n[0]; i++) {
            for (int j = 1; j < n[1]; j++) {
                for (int k = 1; k < n[2]; k++) {
                    if (in[i][j][k] && in[i - 1][j][k] && in[i + 1][j][k] && in[i][j - 1][k] && in[i][j + 1][k]
                            && in[i][j][k - 1] && in[i][j][k + 1]) {
                        interior.add(at[i][j][k]);
                    }
                }
            }
        }
        return new Grid(kept, interior);
    }

    private static float[] edge(float[][] box, int k) {
        return SculptBoxes.edge(box, k);
    }

    private static float[] sub(float[] a, float[] b) {
        return new float[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    private static float length(float[] a) {
        return SculptBoxes.length(a);
    }
}
