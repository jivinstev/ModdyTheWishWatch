package com.moddingfromamod.testing;

import net.minecraft.gametest.framework.GameTestHelper;

/**
 * <b>Where a mob a test puts beside a creature may stand.</b>
 *
 * <p>A plot is walled and roofed with barrier just outside its structure, and the creature has wandered since it was
 * made: "3 blocks east of it" is inside the wall about as often as the creature stands near it. A mob in the wall can be
 * seen and never reached, so the test waits its whole time and says the creature did nothing.
 */
public final class PlotFit {

    private PlotFit() {
    }

    /** Does a mob {@code halfWidth} wide either side of ({@code x}, {@code z}) stand clear of this plot's walls? */
    public static boolean inside(GameTestHelper helper, double x, double z, double halfWidth) {
        var b = helper.getBounds();
        return fits(x, halfWidth, b.minX, b.maxX) && fits(z, halfWidth, b.minZ, b.maxZ);
    }

    static boolean fits(double v, double halfWidth, double min, double max) {
        return v - halfWidth >= min && v + halfWidth <= max;
    }

    /**
     * {@code away} blocks off the middle of the block {@code v} is in, or as far the other way when that is in the wall
     * ({@code min} to {@code max} is the plot on this axis). Pure.
     */
    public static double beside(double v, double away, double halfWidth, double min, double max) {
        double middle = Math.floor(v) + 0.5;
        return fits(middle + away, halfWidth, min, max) ? middle + away : middle - away;
    }
}
