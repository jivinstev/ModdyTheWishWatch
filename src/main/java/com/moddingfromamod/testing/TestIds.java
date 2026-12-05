package com.moddingfromamod.testing;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Names for the things a GameTest creates: a fixed prefix and a counter, never a clock.
 *
 * <p>An id built from {@code getGameTime()} or {@code nanoTime()} differs on every run, can collide
 * between tests that share a batch, and cannot be searched for in a log. {@code SourceRuleSweepTest}
 * ("a GameTest never builds an id or name from a clock") refuses the clock form.
 */
public final class TestIds {
    private static final AtomicInteger COUNTER = new AtomicInteger();

    private TestIds() {
    }

    /** {@code prefix} followed by the next number of this run: {@code gt_pal_7}. */
    public static String id(String prefix) {
        return prefix + COUNTER.incrementAndGet();
    }
}
