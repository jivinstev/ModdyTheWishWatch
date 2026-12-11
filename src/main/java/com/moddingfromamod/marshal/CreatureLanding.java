package com.moddingfromamod.marshal;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Where a trip to a creature puts him down</b> (#446): the arithmetic, with no game in it.
 *
 * <p>A creature can be a rabbit or a storm a hundred blocks tall, and it can stand on grass or hang in the sky. One
 * rule covers them all, worked out from the creature's real bounds (its hitbox, and for a creature made of parts, the
 * union of every part's, because the main hitbox of a dragon or a storm can be small beside its body):
 *
 * <ul>
 *   <li><b>In front of it, facing it.</b> He lands on the side the creature faces (for a creature made of parts, the
 *   side he comes from: {@link #front}), outside its bounds, a stand-off
 *   back from their edge that grows with its size ({@link #gap}): close enough that it is plainly what he asked for,
 *   far enough that a big one is framed rather than filling the screen. Never inside it and never under it: the spot
 *   is outside the bounds on the ground plane, whatever the height.</li>
 *   <li><b>At its height.</b> His feet are wanted at the creature's feet. Ground within {@link #NEAR} blocks of that
 *   height is where he stands; with no ground that near (it flies, or the spot is over a drop), he gets a 3×3 pad at
 *   its height instead of a fall to the ground far below it.</li>
 *   <li><b>A side that works.</b> When the front is inside a hill or a wall, the next side round is tried (half-left,
 *   half-right, then wider), so he lands beside a creature in a cave rather than lifted far above it.</li>
 * </ul>
 *
 * <p>Pure, so every size is a unit test ({@code CreatureLandingTest}); {@code WishGo.creatureLanding} carries it out.
 */
public final class CreatureLanding {

    private CreatureLanding() {
    }

    /** Half his width: the stand-off is measured to his edge, not his middle. */
    static final double HALF_PLAYER = 0.3;

    /** The least room between him and the creature's edge: a rabbit still has room to be seen. */
    public static final double MIN_GAP = 2.5;

    /** The most: past this a huge creature fills the view anyway, and further reads as somewhere else. */
    public static final double MAX_GAP = 16.0;

    /** "A few blocks": ground this near the creature's height is where he stands; none, and he gets a pad. */
    public static final int NEAR = 3;

    /** How far up or down he looks at it, at most, so a creature far above or below never leaves him staring at the sky. */
    public static final float MAX_PITCH = 60f;

    /** A creature's bounds: the box (or union of boxes) it fills. */
    public record Box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {

        public Box {
            if (maxX < minX || maxY < minY || maxZ < minZ) {
                throw new IllegalArgumentException("an inside-out box");
            }
        }

        public double width() {
            return maxX - minX;
        }

        public double depth() {
            return maxZ - minZ;
        }

        public double height() {
            return maxY - minY;
        }

        public double centreX() {
            return (minX + maxX) / 2;
        }

        public double centreY() {
            return (minY + maxY) / 2;
        }

        public double centreZ() {
            return (minZ + maxZ) / 2;
        }

        /** The smallest box holding both. */
        public Box union(Box o) {
            return o == null ? this : new Box(Math.min(minX, o.minX), Math.min(minY, o.minY), Math.min(minZ, o.minZ),
                    Math.max(maxX, o.maxX), Math.max(maxY, o.maxY), Math.max(maxZ, o.maxZ));
        }

        /** Is the point inside, on the ground plane (so a spot above or below it counts too)? */
        public boolean overOrUnder(double x, double z) {
            return x > minX && x < maxX && z > minZ && z < maxZ;
        }
    }

    /** One place he could stand: his feet's x and z, the height his feet are wanted at, and his yaw (facing it). */
    public record Stand(double x, double z, int wantY, float yaw) {
    }

    /** What the world says about one column of blocks at a stand spot. */
    public interface Column {
        /** Could his feet be at {@code y}: two free blocks, something solid under them, not lava? */
        boolean standable(int y);

        /** Are the two blocks at {@code y} free (air he could stand in on a pad)? */
        boolean open(int y);

        /** Is there anything solid within {@code n} blocks under {@code y}? */
        boolean floorWithin(int y, int n);
    }

    /** Where his feet go in a column, and whether he needs the pad. */
    public record Feet(int y, boolean pad) {
    }

    /** The landing chosen: the side, his feet, and {@code carve} when no side was free and the spot must be cleared. */
    public record Choice(Stand stand, Feet feet, boolean carve) {
    }

    /** The room between the creature's edge and his: half its biggest side, plus a little, within the bounds. */
    public static double gap(Box b) {
        double size = Math.max(b.height(), Math.max(b.width(), b.depth()));
        return Math.max(MIN_GAP, Math.min(MAX_GAP, 1.5 + 0.5 * size));
    }

    /** From its middle to its edge along the unit direction (ux, uz), on the ground plane. */
    static double edge(Box b, double ux, double uz) {
        double hx = b.width() / 2;
        double hz = b.depth() / 2;
        double tx = Math.abs(ux) < 1e-9 ? Double.POSITIVE_INFINITY : hx / Math.abs(ux);
        double tz = Math.abs(uz) < 1e-9 ? Double.POSITIVE_INFINITY : hz / Math.abs(uz);
        return Math.min(tx, tz);
    }

    /**
     * <b>Which way counts as its front</b>: the way it faces, except for a creature made of parts (a dragon, a storm).
     * Their facing is not where their head is (the dragon's points backwards), so their "front" is the side he is
     * coming from, the yaw from the creature's middle toward him: he lands between where he was and it, it always in
     * view ahead of him (owner's call, 2026-12-10). When he is in another world, or right at its middle, the facing.
     */
    public static float front(Box b, float facingYaw, boolean parts, boolean sameWorld, double fromX, double fromZ) {
        if (!parts || !sameWorld) {
            return facingYaw;
        }
        double dx = fromX - b.centreX();
        double dz = fromZ - b.centreZ();
        if (dx * dx + dz * dz < 1e-6) {
            return facingYaw;
        }
        return Landing.yawTowards(b.centreX(), b.centreZ(), fromX, fromZ);
    }

    /** The turns from its front tried in order: the front, then half-left and half-right, and on round. */
    static final int[] TURNS = {0, 45, -45, 90, -90, 135, -135, 180};

    /**
     * Every place he could stand, best first: in front of the creature (the way it faces, Minecraft's yaw), then the
     * sides round from there. Each is outside its bounds by the stand-off, facing its middle, his feet wanted at its feet.
     */
    public static List<Stand> stands(Box b, float facingYaw) {
        List<Stand> out = new ArrayList<>();
        double cx = b.centreX();
        double cz = b.centreZ();
        int wantY = (int) Math.floor(b.minY() + 1e-6);
        for (int turn : TURNS) {
            double yaw = Math.toRadians(facingYaw + turn);
            // Minecraft's yaw: 0 looks south (+z), 90 west (-x)
            double ux = -Math.sin(yaw);
            double uz = Math.cos(yaw);
            double d = edge(b, ux, uz) + HALF_PLAYER + gap(b);
            double x = cx + ux * d;
            double z = cz + uz * d;
            out.add(new Stand(x, z, wantY, Landing.yawTowards(x, z, cx, cz)));
        }
        return out;
    }

    /**
     * His feet in one column: ground at the creature's height, or nearest it within {@link #NEAR} (level first, then
     * a step up before a step down); with no ground that near and the spot open, a pad at its height. Null when the
     * spot is shut in (a hill, a wall): another side should be tried.
     */
    public static Feet feet(int wantY, Column c) {
        for (int k = 0; k <= NEAR; k++) {
            if (c.standable(wantY + k)) {
                return new Feet(wantY + k, false);
            }
            if (k > 0 && c.standable(wantY - k)) {
                return new Feet(wantY - k, false);
            }
        }
        if (c.open(wantY) && !c.floorWithin(wantY, NEAR)) {
            return new Feet(wantY, true);
        }
        return null;
    }

    /** The first side where his feet can go; none, the front, cleared, on a pad if it needs one. */
    public static Choice choose(List<Stand> stands, java.util.function.Function<Stand, Column> columns) {
        for (Stand s : stands) {
            Feet f = feet(s.wantY(), columns.apply(s));
            if (f != null) {
                return new Choice(s, f, false);
            }
        }
        Stand front = stands.get(0);
        return new Choice(front, new Feet(front.wantY(), false), true);
    }

    /** The pitch that looks from his eyes at the creature's middle, within {@link #MAX_PITCH}. Down is positive. */
    public static float pitchTowards(double x, double eyeY, double z, Box b) {
        double dist = Math.hypot(b.centreX() - x, b.centreZ() - z);
        double up = b.centreY() - eyeY;
        float p = (float) -Math.toDegrees(Math.atan2(up, Math.max(dist, 0.001)));
        return Math.max(-MAX_PITCH, Math.min(MAX_PITCH, p));
    }

    /** How far his feet are from the creature's middle on the ground plane: what a report says. */
    public static double distance(double x, double z, Box b) {
        return Math.hypot(x - b.centreX(), z - b.centreZ());
    }
}
