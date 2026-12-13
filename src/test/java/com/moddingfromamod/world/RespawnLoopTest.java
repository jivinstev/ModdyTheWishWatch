package com.moddingfromamod.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/** three deaths on his own base inside two minutes is a loop, saved once per cooldown, protected for its cause. */
class RespawnLoopTest {

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();

    @Test
    void theThirdDeathInsideTheWindowIsTheOffer() {
        RespawnLoop l = new RespawnLoop();
        assertFalse(l.died(A, 0));
        assertFalse(l.died(A, 10_000));
        assertTrue(l.died(A, 20_000), "three deaths in 20 s is a loop");
    }

    @Test
    void deathsSpreadOutAreNotALoop() {
        RespawnLoop l = new RespawnLoop();
        assertFalse(l.died(A, 0));
        assertFalse(l.died(A, 70_000));
        assertFalse(l.died(A, 140_000), "the first death fell out of the window");
        assertTrue(l.died(A, 150_000));
    }

    @Test
    void theOfferIsMadeOncePerWindowNotOnEveryDeath() {
        RespawnLoop l = new RespawnLoop();
        l.died(A, 0);
        l.died(A, 1_000);
        assertTrue(l.died(A, 2_000));
        assertFalse(l.died(A, 3_000), "a fourth death a second later is not offered again");
        assertFalse(l.died(A, 60_000));
        assertFalse(l.died(A, 124_000));
        assertTrue(l.died(A, 125_000), "a struggle that goes on is offered help again after a window");
    }

    @Test
    void eachPlayerIsCountedAlone() {
        RespawnLoop l = new RespawnLoop();
        l.died(A, 0);
        l.died(A, 1_000);
        assertFalse(l.died(B, 2_000), "B's first death is not A's third");
        assertTrue(l.died(A, 3_000));
    }

    @Test
    void forgettingStartsAfresh() {
        RespawnLoop l = new RespawnLoop();
        l.died(A, 0);
        l.died(A, 1_000);
        l.forget(A);
        assertFalse(l.died(A, 2_000));
        assertFalse(l.died(null, 2_000));
    }

    @Test
    void aSaveIsNotRepeatedInsideTheCooldown() {
        RespawnLoop l = new RespawnLoop();
        l.died(A, 0, RespawnLoop.Cause.FIRE);
        l.died(A, 1_000, RespawnLoop.Cause.FIRE);
        assertTrue(l.died(A, 2_000, RespawnLoop.Cause.FIRE));
        assertFalse(l.died(A, 4_000, RespawnLoop.Cause.FIRE), "straight back into the lava: not saved again at once");
        assertFalse(l.died(A, 1_000 + RespawnLoop.SAVE_COOLDOWN_MS, RespawnLoop.Cause.FIRE), "still inside the cooldown");
        assertTrue(l.died(A, 2_000 + RespawnLoop.SAVE_COOLDOWN_MS, RespawnLoop.Cause.FIRE),
                "still dying after the cooldown: saved again");
    }

    @Test
    void theLoopIsWhatMostOfItsDeathsShare() {
        RespawnLoop l = new RespawnLoop();
        l.died(A, 0, RespawnLoop.Cause.FALL);
        l.died(A, 1_000, RespawnLoop.Cause.FIRE);
        l.died(A, 2_000, RespawnLoop.Cause.FALL);
        assertEquals(RespawnLoop.Cause.FALL, l.loopCause(A));
        l.died(B, 0, RespawnLoop.Cause.FALL);
        l.died(B, 1_000, RespawnLoop.Cause.DROWNING);
        assertEquals(RespawnLoop.Cause.DROWNING, l.loopCause(B), "a tie goes to the latest");
        assertEquals(RespawnLoop.Cause.OTHER, l.loopCause(UUID.randomUUID()));
    }

    @Test
    void eachCauseGetsItsProtection() {
        for (RespawnLoop.Cause c : RespawnLoop.Cause.values()) {
            RespawnLoop.Protection p = RespawnLoop.protectionFor(c);
            assertTrue(p.fireTicks() > 0 && p.shieldTicks() > 0, c + ": always fireproof and shielded");
            assertEquals(c == RespawnLoop.Cause.FALL, p.slowFallTicks() > 0, c + ": slow falling only after a fall");
            assertEquals(c == RespawnLoop.Cause.DROWNING, p.breathTicks() > 0, c + ": breathing only after drowning");
            assertTrue(p.shieldTicks() <= 20 * 10 && p.fireTicks() <= 20 * 10, c + ": a few seconds, not a power");
        }
    }
}
