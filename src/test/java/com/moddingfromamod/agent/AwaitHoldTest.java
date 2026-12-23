package com.moddingfromamod.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** {@link AwaitHold}: a Muse Code worker parks for 19 minutes, everything else keeps the 110 s rule. */
class AwaitHoldTest {

    @Test
    void noHeaderKeepsTheClaudeRule() {
        assertEquals(0L, AwaitHold.declaredMs(null));
        assertEquals(0L, AwaitHold.declaredMs(""));
        assertEquals(110_000L, AwaitHold.holdMs(0L, null));
        assertEquals(30_000L, AwaitHold.holdMs(0L, 30L));
        assertEquals(115_000L, AwaitHold.holdMs(0L, 999L), "never past the backgrounding wall");
        assertEquals(1_000L, AwaitHold.holdMs(0L, 0L));
        assertEquals(115_000L, AwaitHold.holdMs(0L, Long.MAX_VALUE), "no overflow");
    }

    @Test
    void aDeclaredHoldIsTheHold() {
        long muse = AwaitHold.declaredMs(String.valueOf(AwaitHold.MUSE_HOLD_MS / 1000L));
        assertEquals(1_140_000L, muse);
        assertEquals(muse, AwaitHold.holdMs(muse, null));
        assertEquals(muse, AwaitHold.holdMs(muse, 110L), "the model's timeoutSeconds is not asked: shorter only buys turns");
    }

    @Test
    void aDeclaredHoldIsBounded() {
        assertEquals(AwaitHold.LONGEST_MS, AwaitHold.declaredMs("99999999999999"), "never past the idle reap");
        assertEquals(AwaitHold.DEFAULT_MS, AwaitHold.declaredMs("5"), "never shorter than the default");
        assertEquals(0L, AwaitHold.declaredMs("-3"));
        assertEquals(0L, AwaitHold.declaredMs("1140s"), "not a number: ignored, never guessed");
        assertEquals(0L, AwaitHold.declaredMs(" 0 "));
    }

    @Test
    void theHoldStaysUnderTheIdleReap() {
        assertTrue(AwaitHold.LONGEST_MS < com.moddingfromamod.marshal.IdlePolicy.ONLINE_IDLE_MS,
                "a worker is never held past the moment the pool would retire it");
    }
}
