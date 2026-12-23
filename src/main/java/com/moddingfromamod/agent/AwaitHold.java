package com.moddingfromamod.agent;

/**
 * <b>How long a parked worker's {@code await_wish} holds before it returns "no wish"</b>: pure, so the rule is
 * Gate A's.
 *
 * <p>Every empty return is one more model turn, and a turn re-reads the worker's whole context, so the hold is what a
 * parked worker costs. How long a call can be held is set by the worker's HARNESS, not by us, and the harnesses
 * differ:
 * <ul>
 *   <li><b>Claude Code</b> moves any tool call still running at about 121 s into the background, after which the
 *       worker no longer listens ({@code AwaitWishTool}'s measurement). So {@link #DEFAULT_MS}, 110 s, about 33
 *       turns an hour.</li>
 *   <li><b>Muse Code</b> ends a tool call at its server's {@code tool_timeout_sec} (300 s when unset; the
 *       {@code timeout} key Claude's config carries is ignored without a word). With {@code tool_timeout_sec} set
 *       above the hold, a call held 600 s and 1200 s was answered cleanly, each run two model calls whatever the hold
 *       (measured 2026-12-15, Muse Code 1.4.28, Ember). So {@link #MUSE_HOLD_MS}, 19 minutes, about 3 turns an
 *       hour.</li>
 * </ul>
 *
 * <p>The worker's own MCP config says which: {@link #HEADER} carries the hold in seconds, written by whatever writes
 * a Muse Code worker's {@code settings.json} (this mod's {@code MuseWorker}, or a server's own launcher), beside a
 * {@code tool_timeout_sec} of {@link #MUSE_TOOL_TIMEOUT_S}. No header means a Claude worker, or a caller that is not a
 * worker, and the 110 s rule with the call's own {@code timeoutSeconds} as before. A declared hold is the hold: the
 * model's {@code timeoutSeconds} is not asked, since a shorter wait buys nothing but turns.
 */
public final class AwaitHold {

    private AwaitHold() {
    }

    /** The request header a worker's MCP config sets to declare how long its harness holds a call, in seconds. */
    public static final String HEADER = "X-Moddy-Await-Hold";

    /** The hold for a worker that declares none (Claude Code): under its ~121 s backgrounding wall. */
    public static final long DEFAULT_MS = 110_000L;

    /** The most a caller with no declared hold may ask for: still under the backgrounding wall. */
    public static final long DEFAULT_MAX_MS = 115_000L;

    /**
     * The longest hold anything may declare: 19 minutes, under the pool's 20-minute idle reap
     * ({@code IdlePolicy.ONLINE_IDLE_MS}), so a worker is never held past the moment the pool would retire it.
     */
    public static final long LONGEST_MS = 1_140_000L;

    /** A Muse Code worker's hold. */
    public static final long MUSE_HOLD_MS = LONGEST_MS;

    /**
     * The {@code tool_timeout_sec} a Muse Code worker's server entry carries: comfortably above {@link #MUSE_HOLD_MS},
     * so the game is always the side that ends a wait.
     */
    public static final long MUSE_TOOL_TIMEOUT_S = 1_500L;

    /**
     * The hold a header declares, in ms, bounded to [{@link #DEFAULT_MS}, {@link #LONGEST_MS}]; 0 for no header or
     * one that is not a whole number of seconds.
     */
    public static long declaredMs(String header) {
        if (header == null || header.isBlank()) {
            return 0L;
        }
        long seconds;
        try {
            seconds = Long.parseLong(header.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
        if (seconds <= 0) {
            return 0L;
        }
        return Math.max(DEFAULT_MS, Math.min(LONGEST_MS / 1000L, seconds) * 1000L);
    }

    /**
     * The hold for one call.
     *
     * @param declaredMs       {@link #declaredMs} of the request's header (0 when none)
     * @param requestedSeconds the call's {@code timeoutSeconds}, or {@code null} when it passed none
     */
    public static long holdMs(long declaredMs, Long requestedSeconds) {
        if (declaredMs > 0) {
            return declaredMs;
        }
        if (requestedSeconds == null) {
            return DEFAULT_MS;
        }
        return Math.max(1_000L, Math.min(DEFAULT_MAX_MS / 1000L, requestedSeconds) * 1000L);
    }
}
