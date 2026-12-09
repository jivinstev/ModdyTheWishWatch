package com.moddingfromamod.wish.reveal;

/**
 * <b>The timing and paths of a creature built from its own parts</b> ({@link RigAssembly}), pure so they are unit
 * tests rather than films.
 *
 * <p>The beat is the promo prototype's: the parts appear around the spot and orbit it for {@link #ORBIT} ticks, the
 * ring tightening as it turns; in the last ticks they lock on <b>one by one</b>, bottom first, {@link #BEAT} ticks
 * apart, each with a click; {@link #DONE_AFTER} ticks after the orbit the creature is finished: a flash, its name as a
 * title, and it comes to life. A creature with more parts than fit {@link #LOCK_WINDOW} at that pace locks them closer
 * together (down to one a tick), still one at a time; one with more parts than that window has ticks orbits longer, so
 * every part keeps its own tick. A giant (at least {@link #GIANT_FROM} blocks across or tall) circles high over its spot and each part
 * falls in from above, landing on its lock, with a dust ring when the first lands.
 */
public final class AssemblyPlan {

    private AssemblyPlan() {
    }

    /** Ticks the parts orbit, from their appearing to the end of the last lock, for a creature of a few parts. */
    public static final int ORBIT = 60;
    /** Ticks between two locks, for a creature of a few parts. */
    public static final int BEAT = 6;
    /** The ticks the locks of a creature of many parts share (the prototype's eight beats). */
    public static final int LOCK_WINDOW = 48;
    /** Ticks from the end of the orbit to the finish (flash, title, it comes to life). */
    public static final int DONE_AFTER = 6;
    /** Ticks a giant's part takes to fall from its orbit to its place. */
    public static final int FALL = 6;
    /** The first lock is never before this orbit tick: the parts are seen orbiting, and a giant's can fall. */
    public static final int FIRST_LOCK_FROM = FALL + 7;
    /** A creature at least this many blocks across or tall is a giant: its parts fall in from above. */
    public static final double GIANT_FROM = 3.0;

    /** Is a creature this big ({@code extent}: its width or height, whichever is more) a giant? */
    public static boolean giant(double extent) {
        return extent >= GIANT_FROM;
    }

    /** How far a part moves on (the client glides it), as the prototype's {@code teleport_duration}. */
    public static final int GLIDE = 2;

    /** Ticks between two locks for a creature of {@code parts} parts: the prototype's beat, or closer. */
    public static int step(int parts) {
        int n = Math.max(1, parts);
        return n * BEAT <= LOCK_WINDOW ? BEAT : Math.max(1, LOCK_WINDOW / n);
    }

    /** How long a creature of {@code parts} parts orbits: the prototype's 60 ticks, longer only for very many. */
    public static int orbitTicks(int parts) {
        int n = Math.max(1, parts);
        return Math.max(ORBIT, FIRST_LOCK_FROM + (n - 1) * step(n) + BEAT - 1);
    }

    /** The orbit tick (1 is the first) at which the part ranked {@code rank} from the bottom locks; the last at 55. */
    public static int lockTick(int rank, int parts) {
        int n = Math.max(1, parts);
        return orbitTicks(n) - BEAT + 1 - (n - 1 - rank) * step(n);
    }

    /** The finish, in orbit ticks. */
    public static int done(int parts) {
        return orbitTicks(parts) + DONE_AFTER;
    }

    /** The orbit's radius round a creature this wide (blocks): the prototype's 3.2, or wider than the creature. */
    public static double radius(double extent) {
        return Math.max(3.2, extent * 0.5 + 2.0);
    }

    /** The orbit's height over the feet for a creature this tall: the prototype's 1.0, or under half its height. */
    public static double height(double top, boolean giant) {
        return giant ? top + 4.0 : Math.max(1.0, top * 0.45);
    }

    /**
     * Where part {@code i} of {@code n} is at orbit tick {@code k} of an orbit {@code length} long, round the centre:
     * {x, y, z} offsets in blocks and the part's yaw in degrees (it turns twice as fast as it goes round, as in the
     * prototype). The ring closes to a quarter of its radius by the end, as the prototype's 3.2 to 0.8.
     */
    public static double[] orbit(int k, int i, int n, int length, double radius, double height) {
        double ang = k * 0.32 + i * 2 * Math.PI / Math.max(1, n);
        double r = radius * (1 - 0.75 * Math.min(1.0, k / (double) Math.max(1, length)));
        return new double[]{r * Math.cos(ang), height + 0.6 * Math.sin(ang * 2), r * Math.sin(ang),
                Math.toDegrees(ang) * 2 % 360};
    }

    /** The click of the part ranked {@code rank} of {@code parts}: rising from 0.9 to 2.0 over the creature. */
    public static float pitch(int rank, int parts) {
        if (parts <= 1) {
            return 0.9f;
        }
        return (float) Math.min(2.0, 0.9 + Math.min(rank * 0.15, 1.1 * rank / (parts - 1.0)));
    }

    /**
     * Where a part's display stands so its centre (offset {@code ox, oz} from the display at yaw 0) is at a point,
     * when the display is turned to {@code yaw}: the offset turns with it. {dx, dz} to subtract from the point.
     */
    public static double[] offsetAt(double ox, double oz, double yaw) {
        double a = Math.toRadians(-yaw);
        return new double[]{ox * Math.cos(a) + oz * Math.sin(a), -ox * Math.sin(a) + oz * Math.cos(a)};
    }
}
