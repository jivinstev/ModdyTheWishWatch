package com.moddingfromamod.testing;

/**
 * <b>How much a flier's body turned, against how much its FLIGHT turned</b>. Pure; tests only.
 *
 * <p>A flier's body faces the way it has travelled, so it may turn once for each leg it flies, and once more for the
 * first (where it faced before is unknown). A leg is {@link #LEG} blocks of net way. A body that turns more than that is
 * turning while it goes nowhere, which is the fault.
 *
 * <p>The yardstick used to be a third of what its carrier's own yaw turned. That measures how much the bat fluttered,
 * between 4,800 and 14,100 degrees over the same 300 ticks: far too loose in most runs, and too tight in a calm one, where
 * the bat's yaw IS its flight path and the body rightly turns as much as it does (#541: 1026 degrees against 2600 / 3).
 */
public final class FlownTurn {

    /**
     * Blocks of net way that make a leg: a quarter of what a heading needs (RigCourse), so a curve is counted all the way
     * round. At 1 block the tightest of 30 runs was within 64 degrees of its limit.
     */
    public static final double LEG = 0.5;

    private double anchorX = Double.NaN;
    private double anchorZ;
    private double heading = Double.NaN;
    private double flown;
    private double drawn;
    private float lastYaw = Float.NaN;

    /** One measured tick: where it is, and the yaw its body is drawn at (degrees). */
    public void tick(double x, double z, float yaw) {
        if (!Float.isNaN(lastYaw)) {
            drawn += apart(yaw, lastYaw);
        }
        lastYaw = yaw;
        flew(x, z);
    }

    /**
     * One tick of its flight before the measuring starts. A body turns after its flight has (a heading looks back over a
     * second), so the first turns measured belong to a way flown before.
     */
    public void flew(double x, double z) {
        if (Double.isNaN(anchorX)) {
            anchorX = x;
            anchorZ = z;
            return;
        }
        double dx = x - anchorX;
        double dz = z - anchorZ;
        if (dx * dx + dz * dz < LEG * LEG) {
            return;
        }
        double way = Math.toDegrees(Math.atan2(dz, dx));
        if (!Double.isNaN(heading)) {
            flown += apart(way, heading);
        }
        heading = way;
        anchorX = x;
        anchorZ = z;
    }

    /** Degrees the drawn body turned in all. */
    public double drawn() {
        return drawn;
    }

    /** The most it may have turned: every change of direction it flew, and one half turn onto its first leg. */
    public double most() {
        return flown + 180.0;
    }

    public boolean turnedWithoutFlying() {
        return drawn > most();
    }

    private static double apart(double a, double b) {
        return Math.abs(Math.IEEEremainder(a - b, 360.0));
    }
}
