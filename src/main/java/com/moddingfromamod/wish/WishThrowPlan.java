package com.moddingfromamod.wish;

/**
 * <b>Throwing a held wish</b> (#203 step 4), the rules with no Minecraft in them: where a throw that hit something is
 * aimed, and whether a library stack gets back the use it spent at the throw. {@link WishThrow} carries them out.
 *
 * <p>A landing is a {@link WishAim.Hit}, so it goes through the same rules a look that hit that face does
 * ({@link WishAim#aim}): the air block in front of the face, settled down onto something. A wish that hits a creature
 * lands where it stands: the top of the block under its feet.
 */
public final class WishThrowPlan {

    private WishThrowPlan() {
    }

    /** It hit this face of this block (the normal points out of the face it hit). */
    public static WishAim.Hit onBlock(int x, int y, int z, int nx, int ny, int nz) {
        return new WishAim.Hit(x, y, z, nx, ny, nz);
    }

    /** It hit a creature (or anything) standing at {@code (x, y, z)}: the top face of the block under its feet. */
    public static WishAim.Hit onEntity(double x, double y, double z) {
        return new WishAim.Hit((int) Math.floor(x), (int) Math.floor(y) - 1, (int) Math.floor(z), 0, 1, 0);
    }

    /**
     * Does a stack get back the use it spent when it was thrown? Only a library stack spends one at the throw
     * ({@link WishHotbar#fromLibrary}); it gets it back when the wish was not made after all (refused, or the throw
     * was lost).
     */
    public static boolean giveBack(boolean fromLibrary, boolean wishTaken) {
        return fromLibrary && !wishTaken;
    }

    /** What he is told when a throw never lands (out of the world, or out of reach of anything loaded). */
    public static final String LOST = "🎯 Your wish flew out of reach, so nothing was made. Throw it again!";
}
