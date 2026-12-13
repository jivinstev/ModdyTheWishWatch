package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.moddingfromamod.wish.reveal.FanfareTiming;
import com.moddingfromamod.wish.reveal.PillarLook;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * A no-rise request is per player. It was one process-wide number: two overlapping GameTests restored each other's 0,
 * the rise stayed off for the rest of the run, no pillar stood, no reveal played, and every later reveal test waited out
 * its timeout.
 */
class BuilderMakeNoRiseTest {

    @Test
    void aNoRiseRequestSkipsOnlyThatPlayersRise() {
        UUID asked = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        long pillar = FanfareTiming.makeRiseMillis(PillarLook.evolved());
        assertTrue(pillar > 0, "the pillar has a rise");
        try {
            BuilderMake.noRiseForTest(asked);
            assertEquals(0, BuilderMake.riseMillisFor(asked), "the player who asked skips the rise");
            assertEquals(pillar, BuilderMake.riseMillisFor(other), "everyone else keeps the pillar's rise");
        } finally {
            BuilderMake.riseAgainForTest(asked);
        }
        assertEquals(pillar, BuilderMake.riseMillisFor(asked), "and he has it again once he is taken out");
    }
}
