package com.moddingfromamod.event;

/**
 * <b>Where an event's effect begins</b>: one point and the size of what starts there. Pure: no Minecraft.
 *
 * <p>Every event reports one, from the same sizes its motion is built from ({@code EventBuild.origin}): a meteor where
 * it comes out of the sky, a wave where it is born, a shower where it drops from, a flood or a crack or a crowd at its
 * centre on the ground. The wish's event handoff fires its bolt THERE and plays the sky ripple there, so the reveal
 * starts where the event does (owner, 2026-12-09), with no special case for any wish. A motion that has no single
 * place it begins reports none, and the handoff stays over the pillar.
 */
public record EventOrigin(double x, double y, double z, double radius) {

    public EventOrigin {
        radius = Math.max(1, radius);
    }

    /** How far this origin is from (x, y, z). */
    public double distanceTo(double ox, double oy, double oz) {
        double dx = x - ox, dy = y - oy, dz = z - oz;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
