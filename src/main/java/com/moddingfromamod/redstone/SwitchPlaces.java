package com.moddingfromamod.redstone;

/**
 * Where a switch is, in the words a child would use to find it: "on the wall just inside the front door, on the
 * right", "on the floor in the middle of the house", "on the ground outside, 3 blocks to the left of the door". Pure:
 * the caller gives the switch's block, how it is mounted and, when there is one, the building's box and its door.
 *
 * <p>Left and right are as seen by someone standing where the switch is, facing the door: a child reading "on the
 * right" turns to face the door and looks right.
 */
public final class SwitchPlaces {

    private SwitchPlaces() {
    }

    /**
     * @param use       the switch's own block
     * @param onWall    mounted on a wall (else on the floor or the ground)
     * @param box       the building's box {minX, minY, minZ, maxX, maxY, maxZ}, or null when it is not at a building
     * @param name      what to call the building ("the house"), used when {@code box} is not null
     * @param door      the door's frame (its origin is the opening's lower-left cell), or null
     * @param doorWidth the door's width (1 or 2)
     */
    public static String describe(RsPos use, boolean onWall, int[] box, String name, Frame door, int doorWidth) {
        StringBuilder b = new StringBuilder();
        boolean inside = box != null && inBox(use, box);
        int floorY = box != null ? box[1] : use.y() - 1;
        if (onWall) {
            b.append(use.y() - floorY >= 2 ? "on the wall at hand height" : "low on the wall");
        } else {
            b.append(box != null && inside ? "on the floor" : "on the ground");
        }
        if (door != null) {
            // where it is along the door's wall (u) and which side of it (w: negative is outside)
            RsPos o = door.origin();
            int du = dot(use.x() - o.x(), use.z() - o.z(), door.along()), dw = dot(use.x() - o.x(), use.z() - o.z(),
                    door.in());
            int off = du < 0 ? -du : du >= doorWidth ? du - doorWidth + 1 : 0;   // blocks beyond the opening's edge
            String side = dw > 0 ? "inside" : "outside";
            if (Math.abs(dw) <= 2 && off <= 1) {
                b.append(off == 0 ? " right by the door, " + side : " just " + side + " the door");
            } else if (Math.abs(dw) <= 3) {
                b.append(' ').append(side).append(", ").append(off).append(off == 1 ? " block" : " blocks")
                        .append(" from the door");
            } else {
                b.append(' ').append(side).append(", ").append(Math.abs(dw)).append(" blocks ")
                        .append(dw > 0 ? "in from" : "out from").append(" the door");
            }
            if (off > 0 && du != 0) {
                // facing the door from his side: from outside he looks along +in, from inside along -in
                boolean alongIsRight = dw <= 0 ? rightOf(door.in()) == door.along() : rightOf(door.in().opposite())
                        == door.along();
                boolean onPlusSide = du >= doorWidth;
                b.append(", on the ").append(onPlusSide == alongIsRight ? "right" : "left");
            }
        } else if (box != null) {
            b.append(inside ? " inside " : " outside ").append(name);
            if (!inside) {
                int cx = (box[0] + box[3]) / 2, cz = (box[2] + box[5]) / 2;
                b.append(", on its ").append(compass(use.x() - cx, use.z() - cz)).append(" side");
            }
        }
        return b.toString();
    }

    public static boolean inBox(RsPos p, int[] b) {
        return p.x() >= b[0] && p.x() <= b[3] && p.y() >= b[1] && p.y() <= b[4] && p.z() >= b[2] && p.z() <= b[5];
    }

    static int dot(int dx, int dz, RsDir d) {
        return dx * d.dx() + dz * d.dz();
    }

    /** The direction on your right when you face {@code d}. */
    static RsDir rightOf(RsDir d) {
        return d.clockwise();
    }

    static String compass(int dx, int dz) {
        if (Math.abs(dx) >= Math.abs(dz)) {
            return dx >= 0 ? "east" : "west";
        }
        return dz >= 0 ? "south" : "north";
    }
}
