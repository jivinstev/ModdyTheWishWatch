package com.moddingfromamod.testing;

import java.util.function.BooleanSupplier;

/**
 * Evidence a test must SEE happen, looked for on EVERY server tick and remembered, not only when a poller looks.
 *
 * <p>A GameTest server ticks as fast as it can, so a short-lived effect (a bolt lives a few ticks, the fire it
 * starts 160) can be over in a fraction of a second, while a wall-clock poller on a thread a loaded box may not
 * schedule for a while looks every 100 ms or worse. A Lightning Bow that had struck read "nothing struck or burned
 * it" for exactly that reason. Call {@link #watch} to start, drive {@link #tick} from the test's {@code onEachTick}
 * (server thread), and ask {@link #seen} when the poller does look.
 */
public final class Witness {
    private volatile BooleanSupplier watch;
    private volatile boolean seen;

    /** From now on, look for {@code happened} every tick (server thread). */
    public void watch(BooleanSupplier happened) {
        seen = false;
        watch = happened;
    }

    public void stop() {
        watch = null;
        seen = false;
    }

    /** Did what it watches for hold on any tick since {@link #watch}? */
    public boolean seen() {
        return seen;
    }

    public void tick() {
        var w = watch;
        if (w != null && !seen && w.getAsBoolean()) {
            seen = true;
        }
    }
}
