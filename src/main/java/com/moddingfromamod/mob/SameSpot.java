package com.moddingfromamod.mob;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * <b>"Two cows" are two cows to look at, not one.</b> The points one call has summoned on so far, and how far the next one
 * leans when it is not the first on its point. Pure: no Minecraft import; {@link StandApart} moves the mob.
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
    static final double MOST = 0.3;
    private static final double STEP = 0.06;
    /** The golden angle, so any number of them lean in different directions. */
    private static final double TURN = Math.PI * (3 - Math.sqrt(5));
    private static final Pattern SUMMON = Pattern.compile("^\\s*/?(execute\\b.*\\brun\\s+)?summon\\b.*", Pattern.DOTALL);

    /** {x, y, z} as summoned, before any lean. */
    private final List<double[]> summoned = new ArrayList<>();

    /** Is {@code command} a summon, by itself or at the end of an execute? */
    static boolean isSummon(String command) {
        return command != null && SUMMON.matcher(command).matches();
    }

    /** One more was summoned at this point: how far it leans, {@code {dx, dz}}; nothing for the first there. */
    public double[] next(double x, double y, double z) {
        int sharing = 0;
        for (double[] p : summoned) {
            if (Math.abs(p[0] - x) < NO_PUSH && Math.abs(p[1] - y) < NO_PUSH && Math.abs(p[2] - z) < NO_PUSH) {
                sharing++;
            }
        }
        summoned.add(new double[] {x, y, z});
        double r = sharing == 0 ? 0 : Math.min(MOST, STEP * Math.sqrt(sharing));
        return new double[] {r * Math.cos(sharing * TURN), r * Math.sin(sharing * TURN)};
    }
}
