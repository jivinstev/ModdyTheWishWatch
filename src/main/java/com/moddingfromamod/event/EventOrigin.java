package com.moddingfromamod.event;

/**
 * <b>Where an event's effect begins</b>: one point, the size of what starts there, and the shape of the build-up that
 * plays there before it is let out. Pure: no Minecraft.
 *
 * <p>Every event reports one, from the same sizes its motion is built from ({@code EventBuild.origin}): a meteor where
 * it comes out of the sky, a wave on the ground under where it is born, a shower where it drops from, a tornado where
 * its foot is when it starts, a flood or a crack or a crowd at its centre on the ground, and an event with no one place
 * it begins at the feet of whoever it is for. The wish's event handoff fires its bolt THERE and plays the event's
 * build-up there ({@code wish/reveal/BuildUp}), so the reveal starts where the event does (owner, 2026-12-09), with no
 * special case for any wish; an event staged with no pillar up gets the same build-up there, without the bolt.
 *
 * @param family the build-up's shape, chosen from the event's motion ({@code EventBuild.family})
 * @param front  a moving front's own shape (the sea's wall); null for every other family
 */
public record EventOrigin(double x, double y, double z, double radius, Family family, Front front) {

    /**
     * The build-up's shape, by what kind of thing the event is (never by which event it is):
     * <ul>
     *   <li>{@link #SKY}: two flat rings close in mid-air at the point (a meteor, a shower);</li>
     *   <li>{@link #GROUND}: two flat rings close in on the ground and crumbs of the ground jump (a crack, a crater, a
     *   flood, a crowd, a transform);</li>
     *   <li>{@link #VORTEX}: the ground's rings, turning a full turn while the second climbs into a funnel;</li>
     *   <li>{@link #SEA}: a row of posts stands up across the front's width to wave height, and falls toward him at
     *   the pulse;</li>
     *   <li>{@link #EVERYWHERE}: a small ring closes in at the feet of each player near (an event with no one place).</li>
     * </ul>
     */
    public enum Family { SKY, GROUND, VORTEX, SEA, EVERYWHERE }

    /**
     * A moving front's own shape, for the sea's wall: the unit way it rolls ({@code hx}, {@code hz}, toward him), and
     * its full width and height in blocks.
     */
    public record Front(double hx, double hz, double width, double height) {
    }

    public EventOrigin {
        radius = Math.max(1, radius);
        if (family == null) {
            throw new IllegalArgumentException("an origin needs its build-up's family");
        }
    }

    /** An origin with no front (every family but the sea). */
    public EventOrigin(double x, double y, double z, double radius, Family family) {
        this(x, y, z, radius, family, null);
    }

    /** How far this origin is from (x, y, z). */
    public double distanceTo(double ox, double oy, double oz) {
        double dx = x - ox, dy = y - oy, dz = z - oz;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
