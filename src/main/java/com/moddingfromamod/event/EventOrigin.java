package com.moddingfromamod.event;

/**
 * <b>Where an event's effect begins, and the room it takes there</b>: its envelope. Pure: no Minecraft.
 *
 * <p>Every event reports one, from the same sizes its motion is built from ({@code EventBuild.origin}): where its foot
 * is ({@code x, y, z}), the way it travels or faces ({@code hx, hz}; zero when it has none), how wide it is across that
 * way ({@code width}) and how deep along it ({@code depth}), how tall it stands above its foot ({@code height}: 0 for a
 * flat thing, negative for one that dips below it), how wide its top is against its foot ({@code topScale}), and what it
 * is made of ({@code material}, a block id, or null). A meteor is a small round body high in the sky, a shower a flat
 * disc at its drop height, a crack or a crater or a flood a flat disc on the ground, a tornado its foot's width standing
 * as tall as its funnel and flaring to its top, a tidal wave a wall as wide and tall as itself facing the way it rolls, a
 * whirlpool a disc that dips. An event with no one place it begins plays {@code atFeet}: at the feet of whoever is near.
 *
 * <p>The wish's event handoff fires its bolt to the foot and draws ONE build-up from these numbers
 * ({@code wish/reveal/BuildUp}), the same code for every event; nothing is typed per event or per motion beyond each
 * motion reporting its own envelope.
 */
public record EventOrigin(double x, double y, double z, double hx, double hz, double width, double depth, double height,
                          double topScale, String material, boolean atFeet) {

    public EventOrigin {
        width = Math.max(1, width);
        depth = Math.max(1, depth);
        topScale = topScale > 0 ? topScale : 1;
        double len = Math.hypot(hx, hz);
        hx = len < 1e-9 ? 0 : hx / len;
        hz = len < 1e-9 ? 0 : hz / len;
    }

    /** A flat round thing {@code across} blocks wide, with no heading (a crack, a crater, a shower's drop). */
    public static EventOrigin flat(double x, double y, double z, double across, String material) {
        return new EventOrigin(x, y, z, 0, 0, across, across, 0, 1, material, false);
    }

    /** An event with no one place it begins: a small ring at the feet of whoever is near (x, y, z). */
    public static EventOrigin atFeet(double x, double y, double z) {
        return new EventOrigin(x, y, z, 0, 0, 1.4, 1.4, 0, 1, null, true);
    }

    /** Does it face or travel one way? */
    public boolean headed() {
        return hx != 0 || hz != 0;
    }

    /** Half its widest span: how far its foot reaches from (x, z). */
    public double radius() {
        return Math.max(width, depth) / 2;
    }

    /** How far this origin is from (x, y, z). */
    public double distanceTo(double ox, double oy, double oz) {
        double dx = x - ox, dy = y - oy, dz = z - oz;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
