package com.moddingfromamod.mob;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>"Two cows" are two cows to look at, not one.</b> Pure: no Minecraft import.
 *
 * <p>A wish for several game mobs is one {@code summon ~ ~ ~} each, so they all arrive on exactly the same point. The
 * game pushes apart creatures that overlap, but not two on the very same point (its push needs a direction, and under a
 * hundredth of a block apart there is none), so friendly cows that stand still stayed one inside the other for good and
 * he saw one. A few hundredths of a block is enough: the game's own push does the rest. A creature Moddy builds is
 * already set beside its fellows ({@code runtime.SpawnSpot}).
 */
public final class SameSpot {

    /** Closer than this the game does not push two creatures apart ({@code Entity.push}). */
    static final double NO_PUSH = 0.01;
    /** The furthest one is moved: still on the block it was summoned on. */
    public static final double MOST = 0.3;
    private static final double STEP = 0.06;
    /** The golden angle, so any number of them lean in different directions. */
    private static final double TURN = Math.PI * (3 - Math.sqrt(5));

    private SameSpot() {
    }

    /**
     * How far to move each of {@code at} ({@code {x, y, z}}), as {@code {dx, dz}}: nothing for the first on a point and
     * for any that stands alone, a little and each its own way for the rest.
     */
    public static List<double[]> apart(List<double[]> at) {
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < at.size(); i++) {
            int sharing = 0;   // how many before it are on its point
            for (int j = 0; j < i; j++) {
                sharing += same(at.get(i), at.get(j)) ? 1 : 0;
            }
            double r = sharing == 0 ? 0 : Math.min(MOST, STEP * Math.sqrt(sharing));
            out.add(new double[] {r * Math.cos(sharing * TURN), r * Math.sin(sharing * TURN)});
        }
        return out;
    }

    private static boolean same(double[] a, double[] b) {
        return Math.abs(a[0] - b[0]) < NO_PUSH && Math.abs(a[1] - b[1]) < NO_PUSH && Math.abs(a[2] - b[2]) < NO_PUSH;
    }
}
