package com.moddingfromamod.seam;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * <b>A stand-in player for a grading boot</b>: one in the real player list, so a selector's {@code @a}/{@code @p}, an
 * advancement's {@code default_block_use} and a pressure plate all see him, which a {@code FakePlayer} is not. The
 * redstone grader ({@code redstone/WorksGrader}) ships; the stand-in ({@code testing/MockPlayerNetwork}) is harness
 * and does not, so the grader asks this. {@code testing/HarnessBoot} sets the real one; without the harness (a shipped
 * jar) there is none, and the grader says it could not try.
 *
 * <p>An internal seam: no plug-in fills it, only the public test harness.
 */
public interface StandIns {

    /** A stand-in, in survival, standing on {@code at}; null when this build has none. */
    ServerPlayer place(ServerLevel level, BlockPos at, String name);

    /** Take him out of the world and the player list. */
    void remove(ServerPlayer player);

    /** No harness: no stand-in. */
    StandIns NONE = new StandIns() {
        @Override
        public ServerPlayer place(ServerLevel level, BlockPos at, String name) {
            return null;
        }

        @Override
        public void remove(ServerPlayer player) {
        }
    };

    /** The stand-ins this build has: the harness's, or {@link #NONE}. */
    static StandIns get() {
        return Holder.current;
    }

    /** Set by the harness at boot. */
    static void set(StandIns s) {
        Holder.current = s == null ? NONE : s;
    }

    /** Where the current one is kept (an interface cannot hold mutable state itself). */
    final class Holder {
        private static volatile StandIns current = NONE;

        private Holder() {
        }
    }
}
